use mdns_sd::{ServiceDaemon, ServiceInfo};
use std::net::IpAddr;
use std::sync::Arc;
use std::time::Duration;

use orbit_core::ipc::Endpoint;
use orbit_core::paths;
use orbit_net::{tls, Identity, TrustStore};
use orbitd::control::handle_control;
use orbitd::ipc::Listener;
use orbitd::{handle_peer, BoxError, State, DEFAULT_PORT};
use tokio::net::TcpListener;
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

/// The name chosen in the window (`device-name` in the config folder), else the hostname.
fn device_name() -> String {
    let custom = std::fs::read_to_string(paths::config_dir().join("device-name")).ok();
    let hostname = std::fs::read_to_string("/etc/hostname").ok();
    pick_name(custom.as_deref(), hostname.as_deref())
}

fn pick_name(custom: Option<&str>, hostname: Option<&str>) -> String {
    let clean = |value: Option<&str>| {
        value
            .map(|text| {
                text.trim()
                    .chars()
                    .filter(|c| !c.is_control())
                    .collect::<String>()
            })
            .map(|text| text.chars().take(64).collect::<String>())
            .filter(|text| !text.is_empty())
    };
    clean(custom)
        .or_else(|| clean(hostname))
        .unwrap_or_else(|| "linux".to_string())
}

#[cfg(test)]
mod name_tests {
    use super::pick_name;

    #[test]
    fn custom_name_wins_and_is_cleaned() {
        assert_eq!(pick_name(Some("  My PC\n"), Some("host")), "My PC");
        assert_eq!(pick_name(Some("   "), Some("host\n")), "host");
        assert_eq!(pick_name(None, None), "linux");
        assert_eq!(pick_name(Some(&"x".repeat(100)), None).len(), 64);
    }
}

async fn run() -> Result<(), BoxError> {
    let port = parse_port()?;
    let dir = paths::config_dir();
    let identity = Identity::load_or_create(&dir)?;
    let trust = TrustStore::load(dir.join("trusted.json"))?;
    let acceptor = TlsAcceptor::from(tls::server_config(&identity)?);

    let state = Arc::new(State::new(identity, device_name(), port, trust));
    tokio::spawn(orbitd::features::keep_timezone_fresh(state.clone()));
    tokio::spawn(orbitd::clipboard_sync::run(state.clone()));
    let mut mdns = Mdns::default();
    let mut mdns_tick = tokio::time::interval(Duration::from_secs(3));

    let listener = TcpListener::bind(("0.0.0.0", port)).await?;
    let control = Listener::bind(Endpoint::Control).await?;
    let mirror_listener = Listener::bind(Endpoint::Mirror).await?;
    let shutdown = shutdown_signal();
    tokio::pin!(shutdown);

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
                    Ok(stream) => {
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
            accepted = mirror_listener.accept() => {
                if let Ok(stream) = accepted {
                    let state = state.clone();
                    tokio::spawn(orbitd::mirror::serve_viewer(state, stream));
                }
            }
            _ = mdns_tick.tick() => mdns.refresh(&state),
            _ = &mut shutdown => break,
        }
    }

    control.cleanup();
    mirror_listener.cleanup();
    mdns.stop();
    Ok(())
}

/// Resolves when the user presses Ctrl+C or, on Unix, when the service manager asks to stop.
#[cfg(unix)]
async fn shutdown_signal() {
    use tokio::signal::unix::{signal, SignalKind};
    let Ok(mut terminate) = signal(SignalKind::terminate()) else {
        let _ = tokio::signal::ctrl_c().await;
        return;
    };
    tokio::select! {
        _ = tokio::signal::ctrl_c() => {}
        _ = terminate.recv() => {}
    }
}

#[cfg(not(unix))]
async fn shutdown_signal() {
    let _ = tokio::signal::ctrl_c().await;
}

/// LAN discovery. Best-effort: a missing interface or mDNS failure must not prevent manually
/// configured connections from working. The service is registered once the machine has a LAN
/// address (the daemon can start at login before the network is up) and registered again when
/// that address changes.
#[derive(Default)]
struct Mdns {
    daemon: Option<ServiceDaemon>,
    address: Option<IpAddr>,
    /// Whether the advertisement says "ready to pair".
    inviting: bool,
    failure_reported: bool,
}

impl Mdns {
    fn refresh(&mut self, state: &State) {
        let Ok(address) = local_ip_address::local_ip() else {
            return;
        };
        let inviting = state.invite_active();
        if self.address == Some(address) && self.inviting == inviting {
            return;
        }
        self.stop();
        match register_service(state, address) {
            Ok(daemon) => {
                eprintln!("orbitd: advertising on {address}");
                self.daemon = Some(daemon);
                self.address = Some(address);
                self.inviting = inviting;
                self.failure_reported = false;
            }
            Err(error) => {
                if !self.failure_reported {
                    eprintln!("orbitd: mDNS unavailable: {error}");
                    self.failure_reported = true;
                }
            }
        }
    }

    fn stop(&mut self) {
        if let Some(daemon) = self.daemon.take() {
            let _ = daemon.shutdown();
        }
        self.address = None;
    }
}

fn register_service(state: &State, address: IpAddr) -> Result<ServiceDaemon, String> {
    let daemon = ServiceDaemon::new().map_err(|e| e.to_string())?;
    let device_id = state.identity.device_id();
    let host = format!("orbit-{}.local.", &device_id[..8]);
    let mut properties = vec![("protocol", "1"), ("id", device_id.as_str())];
    if state.invite_active() {
        // Phones on the network offer to pair while the user has the pairing window open.
        properties.push(("pair", "1"));
    }
    // The id lets a paired phone find this desktop again after its IP address changes.
    let service = ServiceInfo::new(
        "_orbit._tcp.local.",
        &state.device_name,
        &host,
        address,
        state.port,
        &properties[..],
    )
    .map_err(|e| e.to_string());
    let result = service.and_then(|service| daemon.register(service).map_err(|e| e.to_string()));
    match result {
        Ok(()) => Ok(daemon),
        Err(error) => {
            let _ = daemon.shutdown();
            Err(error)
        }
    }
}
