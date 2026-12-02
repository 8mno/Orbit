use std::error::Error;
use std::sync::Arc;
use std::time::Duration;

use orbit_core::{Packet, PacketReader, PairedDevice, PROTOCOL_VERSION};
use orbit_net::tls;
use serde_json::json;
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::time::timeout;
use tokio_rustls::TlsAcceptor;

use crate::state::State;

pub type BoxError = Box<dyn Error + Send + Sync>;

const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(10);
const UNPAIRED_IDLE_TIMEOUT: Duration = Duration::from_secs(30);
const PAIRING_TIMEOUT: Duration = Duration::from_secs(60);

/// Serves one incoming connection: TLS handshake, identity exchange, pairing, then paired traffic.
pub async fn handle_peer(
    state: Arc<State>,
    acceptor: TlsAcceptor,
    tcp: TcpStream,
) -> Result<(), BoxError> {
    let mut stream = timeout(HANDSHAKE_TIMEOUT, acceptor.accept(tcp)).await??;
    let fingerprint = tls::peer_fingerprint(stream.get_ref().1.peer_certificates())
        .ok_or("peer sent no certificate")?;
    let result = serve(&state, &mut stream, &fingerprint).await;
    let _ = stream.shutdown().await;
    result
}

async fn serve<S>(state: &Arc<State>, stream: &mut S, fingerprint: &str) -> Result<(), BoxError>
where
    S: AsyncRead + AsyncWrite + Unpin,
{
    let mut trusted = state.is_trusted(fingerprint);
    let identity = Packet::new(
        "orbit.identity",
        json!({
            "deviceId": state.identity.device_id(),
            "deviceName": state.device_name,
            "protocolVersion": PROTOCOL_VERSION,
            "paired": trusted,
        }),
    );
    send(stream, &identity).await?;

    let mut reader = PacketReader::new();
    let mut buf = [0u8; 4096];
    loop {
        let n = if trusted {
            stream.read(&mut buf).await?
        } else {
            timeout(UNPAIRED_IDLE_TIMEOUT, stream.read(&mut buf)).await??
        };
        if n == 0 {
            return Ok(());
        }
        reader.push(&buf[..n]);
        while let Some(packet) = reader.next_packet()? {
            match packet.kind.as_str() {
                "orbit.pair" if packet.body["action"] == "request" => {
                    let name = sanitize_name(packet.body["deviceName"].as_str().unwrap_or(""));
                    if run_pairing(state, stream, &mut reader, fingerprint, &name).await? {
                        trusted = true;
                    } else {
                        return Ok(());
                    }
                }
                "orbit.ping" if trusted => {
                    send(stream, &Packet::new("orbit.ping", packet.body)).await?;
                }
                _ => {}
            }
        }
    }
}

struct PendingGuard(Arc<State>);

impl Drop for PendingGuard {
    fn drop(&mut self) {
        self.0.end_pairing();
    }
}

/// Runs the pairing exchange after a `request`. Both the user on this device and the peer must
/// accept. Returns whether the peer is now trusted. Packets that arrive after the peer's answer
/// stay in `reader` for the caller.
async fn run_pairing<S>(
    state: &Arc<State>,
    stream: &mut S,
    reader: &mut PacketReader,
    fingerprint: &str,
    name: &str,
) -> Result<bool, BoxError>
where
    S: AsyncRead + AsyncWrite + Unpin,
{
    let Ok((code, mut decision_rx)) = state.begin_pairing(fingerprint, name) else {
        send(stream, &pair_packet("reject")).await?;
        return Ok(false);
    };
    let _guard = PendingGuard(state.clone());
    eprintln!("orbitd: pairing requested by {name}, code {code}; run `orbitctl accept` or `orbitctl reject`");

    let deadline = tokio::time::sleep(PAIRING_TIMEOUT);
    tokio::pin!(deadline);
    let mut desktop: Option<bool> = None;
    let mut phone: Option<bool> = None;
    let mut buf = [0u8; 4096];

    loop {
        match (desktop, phone) {
            (Some(false), _) | (_, Some(false)) => {
                eprintln!("orbitd: pairing with {name} was rejected");
                return Ok(false);
            }
            (Some(true), Some(true)) => {
                state.add_trusted(PairedDevice {
                    device_id: fingerprint[..32].to_string(),
                    name: name.to_string(),
                    fingerprint: fingerprint.to_string(),
                })?;
                eprintln!("orbitd: paired with {name}");
                return Ok(true);
            }
            _ => {}
        }

        tokio::select! {
            decision = &mut decision_rx, if desktop.is_none() => {
                let accept = decision.unwrap_or(false);
                desktop = Some(accept);
                send(stream, &pair_packet(if accept { "accept" } else { "reject" })).await?;
            }
            read = stream.read(&mut buf) => {
                let n = read?;
                if n == 0 {
                    return Ok(false);
                }
                reader.push(&buf[..n]);
                while let Some(packet) = reader.next_packet()? {
                    if packet.kind != "orbit.pair" {
                        continue;
                    }
                    match packet.body["action"].as_str() {
                        Some("accept") => {
                            phone = Some(true);
                            break;
                        }
                        Some("reject") => {
                            phone = Some(false);
                            break;
                        }
                        _ => {}
                    }
                }
            }
            _ = &mut deadline => {
                eprintln!("orbitd: pairing with {name} timed out");
                return Ok(false);
            }
        }
    }
}

fn pair_packet(action: &str) -> Packet {
    Packet::new("orbit.pair", json!({ "action": action }))
}

async fn send<S>(stream: &mut S, packet: &Packet) -> Result<(), BoxError>
where
    S: AsyncWrite + Unpin,
{
    stream.write_all(&packet.encode()?).await?;
    stream.flush().await?;
    Ok(())
}

fn sanitize_name(raw: &str) -> String {
    let cleaned: String = raw.chars().filter(|c| !c.is_control()).take(64).collect();
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        "unknown device".to_string()
    } else {
        trimmed.to_string()
    }
}
