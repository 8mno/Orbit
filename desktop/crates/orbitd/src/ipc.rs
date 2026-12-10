//! The daemon's side of the control and mirror channels (see `orbit_core::ipc`).

use std::io;

use orbit_core::ipc::Endpoint;

#[cfg(unix)]
pub type Stream = tokio::net::UnixStream;
#[cfg(not(unix))]
pub type Stream = tokio::net::TcpStream;

pub struct Listener {
    endpoint: Endpoint,
    #[cfg(unix)]
    inner: tokio::net::UnixListener,
    #[cfg(not(unix))]
    inner: tokio::net::TcpListener,
    #[cfg(not(unix))]
    secret: String,
}

#[cfg(unix)]
impl Listener {
    pub async fn bind(endpoint: Endpoint) -> io::Result<Self> {
        use std::os::unix::fs::PermissionsExt;
        let path = orbit_core::ipc::socket_path(endpoint);
        let _ = std::fs::remove_file(&path);
        let inner = tokio::net::UnixListener::bind(&path)?;
        if endpoint == Endpoint::Mirror {
            let _ = std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600));
        }
        Ok(Listener { endpoint, inner })
    }

    pub async fn accept(&self) -> io::Result<Stream> {
        Ok(self.inner.accept().await?.0)
    }
}

#[cfg(not(unix))]
impl Listener {
    pub async fn bind(endpoint: Endpoint) -> io::Result<Self> {
        let inner = tokio::net::TcpListener::bind(("127.0.0.1", 0)).await?;
        let secret = random_secret()?;
        let ticket = orbit_core::ipc::Ticket {
            port: inner.local_addr()?.port(),
            secret: secret.clone(),
        };
        let path = orbit_core::ipc::ticket_path(endpoint);
        if let Some(parent) = path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        std::fs::write(&path, ticket.encode())?;
        Ok(Listener {
            endpoint,
            inner,
            secret,
        })
    }

    /// Waits for a local program that knows the secret; others are dropped.
    pub async fn accept(&self) -> io::Result<Stream> {
        use tokio::io::AsyncReadExt;
        loop {
            let (mut stream, _) = self.inner.accept().await?;
            let wanted = self.secret.as_bytes();
            let mut line = Vec::with_capacity(wanted.len());
            let read = tokio::time::timeout(std::time::Duration::from_secs(2), async {
                while line.len() <= wanted.len() {
                    match stream.read_u8().await {
                        Ok(b'\n') => return true,
                        Ok(byte) => line.push(byte),
                        Err(_) => return false,
                    }
                }
                false
            })
            .await;
            if read == Ok(true) && line == wanted {
                return Ok(stream);
            }
        }
    }
}

impl Listener {
    /// Removes the socket or ticket file; call when the daemon stops.
    pub fn cleanup(&self) {
        let path = if cfg!(unix) {
            orbit_core::ipc::socket_path(self.endpoint)
        } else {
            orbit_core::ipc::ticket_path(self.endpoint)
        };
        let _ = std::fs::remove_file(path);
    }
}

#[cfg(not(unix))]
#[allow(deprecated)] // the same provider the TLS code uses; only its random source is needed
fn random_secret() -> io::Result<String> {
    let mut bytes = [0u8; 16];
    rustls::crypto::ring::default_provider()
        .secure_random
        .fill(&mut bytes)
        .map_err(|_| io::Error::other("no random source"))?;
    Ok(bytes.iter().map(|b| format!("{b:02x}")).collect())
}
