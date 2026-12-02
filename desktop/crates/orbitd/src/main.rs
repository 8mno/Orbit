use std::error::Error;
use std::sync::{Arc, Mutex};
use std::time::Duration;

use orbit_core::{paths, Packet, PacketReader, StatusReply, PROTOCOL_VERSION};
use orbit_net::{tls, Identity, TrustStore};
use serde_json::json;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream, UnixListener, UnixStream};
use tokio::signal::unix::{signal, SignalKind};
use tokio_rustls::TlsAcceptor;

const DEFAULT_PORT: u16 = 17160;
const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(10);

type BoxError = Box<dyn Error + Send + Sync>;

struct State {
    identity: Identity,
    device_name: String,
    port: u16,
    trust: Mutex<TrustStore>,
}

#[tokio::main(flavor = "current_thread")]
async fn main() {
    if let Err(e) = run().await {
        eprintln!("orbitd: {e}");
        std::process::exit(1);
    }
}

fn parse_port() -> Result<u16, BoxError> {
    let mut args = std::env::args().skip(1);
    let mut port = DEFAULT_PORT;
    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--port" => {
                let value = args.next().ok_or("--port needs a value")?;
                port = value
                    .parse()
                    .map_err(|_| format!("invalid port: {value}"))?;
            }
            other => return Err(format!("unknown argument: {other}").into()),
        }
    }
    Ok(port)
}

fn device_name() -> String {
    std::fs::read_to_string("/etc/hostname")
        .ok()
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| "linux".to_string())
}

async fn run() -> Result<(), BoxError> {
    let port = parse_port()?;
    let dir = paths::config_dir();
    let identity = Identity::load_or_create(&dir)?;
    let trust = TrustStore::load(dir.join("trusted.json"))?;
    let acceptor = TlsAcceptor::from(tls::server_config(&identity)?);

    let state = Arc::new(State {
        identity,
        device_name: device_name(),
        port,
        trust: Mutex::new(trust),
    });

    let listener = TcpListener::bind(("0.0.0.0", port)).await?;
    let socket_path = paths::control_socket_path();
    let _ = std::fs::remove_file(&socket_path);
    let control = UnixListener::bind(&socket_path)?;
    let mut sigterm = signal(SignalKind::terminate())?;

    eprintln!(
        "orbitd: device {} ({}) listening on port {port}",
        state.device_name,
        state.identity.device_id()
    );

    loop {
        tokio::select! {
            accepted = listener.accept() => {
                match accepted {
                    Ok((tcp, addr)) => {
                        let state = state.clone();
                        let acceptor = acceptor.clone();
                        tokio::spawn(async move {
                            if let Err(e) = handle_peer(state, acceptor, tcp).await {
                                eprintln!("orbitd: connection from {addr} ended: {e}");
                            }
                        });
                    }
                    Err(e) => eprintln!("orbitd: accept failed: {e}"),
                }
            }
            accepted = control.accept() => {
                match accepted {
                    Ok((stream, _)) => {
                        let state = state.clone();
                        tokio::spawn(async move {
                            if let Err(e) = handle_control(state, stream).await {
                                eprintln!("orbitd: control request failed: {e}");
                            }
                        });
                    }
                    Err(e) => eprintln!("orbitd: control accept failed: {e}"),
                }
            }
            _ = tokio::signal::ctrl_c() => break,
            _ = sigterm.recv() => break,
        }
    }

    let _ = std::fs::remove_file(&socket_path);
    Ok(())
}

async fn handle_peer(
    state: Arc<State>,
    acceptor: TlsAcceptor,
    tcp: TcpStream,
) -> Result<(), BoxError> {
    let mut stream = tokio::time::timeout(HANDSHAKE_TIMEOUT, acceptor.accept(tcp)).await??;
    let fingerprint = tls::peer_fingerprint(stream.get_ref().1.peer_certificates())
        .ok_or("peer sent no certificate")?;
    let trusted = state.trust.lock().unwrap().is_trusted(&fingerprint);

    let identity = Packet::new(
        "orbit.identity",
        json!({
            "deviceId": state.identity.device_id(),
            "deviceName": state.device_name,
            "protocolVersion": PROTOCOL_VERSION,
        }),
    );
    stream.write_all(&identity.encode()?).await?;

    if !trusted {
        eprintln!("orbitd: unpaired peer {fingerprint} connected; pairing is not implemented yet");
        stream.shutdown().await?;
        return Ok(());
    }

    let mut reader = PacketReader::new();
    let mut buf = [0u8; 4096];
    loop {
        let n = stream.read(&mut buf).await?;
        if n == 0 {
            return Ok(());
        }
        reader.push(&buf[..n]);
        while let Some(packet) = reader.next_packet()? {
            if packet.kind == "orbit.ping" {
                let reply = Packet::new("orbit.ping", packet.body);
                stream.write_all(&reply.encode()?).await?;
            }
        }
    }
}

async fn handle_control(state: Arc<State>, mut stream: UnixStream) -> Result<(), BoxError> {
    let mut buf = [0u8; 256];
    let n = stream.read(&mut buf).await?;
    let command = String::from_utf8_lossy(&buf[..n]);

    let reply = if command.trim() == "status" {
        let status = StatusReply {
            device_id: state.identity.device_id(),
            device_name: state.device_name.clone(),
            fingerprint: state.identity.fingerprint(),
            protocol_version: PROTOCOL_VERSION,
            port: state.port,
            paired: state.trust.lock().unwrap().devices().to_vec(),
        };
        serde_json::to_string(&status)?
    } else {
        json!({ "error": "unknown command" }).to_string()
    };

    stream.write_all(reply.as_bytes()).await?;
    stream.write_all(b"\n").await?;
    stream.shutdown().await?;
    Ok(())
}
