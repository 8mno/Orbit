use mdns_sd::{ServiceDaemon, ServiceInfo};
use std::sync::Arc;

use orbit_core::paths;
use orbit_net::{tls, Identity, TrustStore};
use orbitd::control::handle_control;
use orbitd::{handle_peer, BoxError, State, DEFAULT_PORT};
use tokio::net::{TcpListener, UnixListener};
use tokio::signal::unix::{signal, SignalKind};
use tokio_rustls::TlsAcceptor;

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

    let state = Arc::new(State::new(identity, device_name(), port, trust));
    let mdns = start_mdns(&state);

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
    if let Some(mdns) = mdns {
        let _ = mdns.shutdown();
    }
    Ok(())
}

/// Discovery is best-effort: a missing LAN interface or mDNS failure must not prevent
/// manually configured connections from working.
fn start_mdns(state: &State) -> Option<ServiceDaemon> {
    let mdns = match ServiceDaemon::new() {
        Ok(mdns) => mdns,
        Err(error) => {
            eprintln!("orbitd: mDNS unavailable: {error}");
            return None;
        }
    };
    let local_ip = match local_ip_address::local_ip() {
        Ok(address) => address,
        Err(error) => {
            eprintln!("orbitd: cannot determine a LAN address for mDNS: {error}");
            let _ = mdns.shutdown();
            return None;
        }
    };
    let instance = state.device_name.clone();
    let host = format!("orbit-{}.local.", &state.identity.device_id()[..8]);
    let service = match ServiceInfo::new(
        "_orbit._tcp.local.",
        &instance,
        &host,
        local_ip,
        state.port,
        &[("protocol", "1")][..],
    ) {
        Ok(service) => service,
        Err(error) => {
            eprintln!("orbitd: cannot create mDNS service record: {error}");
            let _ = mdns.shutdown();
            return None;
        }
    };
    if let Err(error) = mdns.register(service) {
        eprintln!("orbitd: cannot register mDNS service: {error}");
        let _ = mdns.shutdown();
        return None;
    }
    Some(mdns)
}
