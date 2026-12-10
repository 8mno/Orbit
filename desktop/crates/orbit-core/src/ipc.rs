//! How `orbitctl` and the desktop window reach the running daemon.
//!
//! On Unix that is a socket file. Windows has no usable equivalent for a per-user socket, so the
//! daemon listens on a loopback TCP port and writes the port and a random secret to a "ticket"
//! file in the user's own settings folder; a client must send the secret first.

use std::io;
use std::path::PathBuf;

use crate::paths;

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Endpoint {
    /// One command line in, one JSON line out.
    Control,
    /// The phone's raw H.264 stream while mirroring.
    Mirror,
}

/// Where to connect and what to say first.
#[derive(Debug, PartialEq, Eq)]
pub struct Ticket {
    pub port: u16,
    pub secret: String,
}

impl Ticket {
    pub fn encode(&self) -> String {
        format!("port={}\nsecret={}\n", self.port, self.secret)
    }

    pub fn parse(text: &str) -> Option<Ticket> {
        let mut port = None;
        let mut secret = None;
        for line in text.lines() {
            match line.split_once('=') {
                Some(("port", value)) => port = value.trim().parse().ok(),
                Some(("secret", value)) => secret = Some(value.trim().to_string()),
                _ => {}
            }
        }
        let secret =
            secret.filter(|s| s.len() >= 32 && s.bytes().all(|b| b.is_ascii_hexdigit()))?;
        Some(Ticket {
            port: port.filter(|p| *p != 0)?,
            secret,
        })
    }
}

/// The ticket file of an endpoint (used on Windows).
pub fn ticket_path(endpoint: Endpoint) -> PathBuf {
    paths::config_dir().join(match endpoint {
        Endpoint::Control => "control.ticket",
        Endpoint::Mirror => "mirror.ticket",
    })
}

/// The socket file of an endpoint (used on Unix).
pub fn socket_path(endpoint: Endpoint) -> PathBuf {
    match endpoint {
        Endpoint::Control => paths::control_socket_path(),
        Endpoint::Mirror => paths::mirror_socket_path(),
    }
}

#[cfg(unix)]
pub type ClientStream = std::os::unix::net::UnixStream;
#[cfg(not(unix))]
pub type ClientStream = std::net::TcpStream;

/// Connects to the running daemon, ready for the first command or byte.
#[cfg(unix)]
pub fn connect(endpoint: Endpoint) -> io::Result<ClientStream> {
    std::os::unix::net::UnixStream::connect(socket_path(endpoint))
}

#[cfg(not(unix))]
pub fn connect(endpoint: Endpoint) -> io::Result<ClientStream> {
    use std::io::Write;
    let text = std::fs::read_to_string(ticket_path(endpoint))?;
    let ticket = Ticket::parse(&text)
        .ok_or_else(|| io::Error::new(io::ErrorKind::InvalidData, "unreadable ticket file"))?;
    let mut stream = std::net::TcpStream::connect(("127.0.0.1", ticket.port))?;
    stream.write_all(format!("{}\n", ticket.secret).as_bytes())?;
    Ok(stream)
}

/// A human-readable place to mention in "is it running?" errors.
pub fn describe(endpoint: Endpoint) -> String {
    if cfg!(unix) {
        socket_path(endpoint).display().to_string()
    } else {
        ticket_path(endpoint).display().to_string()
    }
}

#[cfg(test)]
mod tests {
    use super::Ticket;

    const SECRET: &str = "0123456789abcdef0123456789abcdef";

    #[test]
    fn a_ticket_survives_a_round_trip() {
        let ticket = Ticket {
            port: 51234,
            secret: SECRET.to_string(),
        };
        assert_eq!(Ticket::parse(&ticket.encode()), Some(ticket));
    }

    #[test]
    fn damaged_tickets_are_rejected() {
        assert_eq!(Ticket::parse(""), None);
        assert_eq!(
            Ticket::parse("port=0\nsecret=0123456789abcdef0123456789abcdef"),
            None
        );
        assert_eq!(Ticket::parse("port=80\nsecret=short"), None);
        assert_eq!(
            Ticket::parse("port=80\nsecret=zzzzzzzzzzzzzzzzzzzzzzzzzzzzzzzz"),
            None
        );
        assert_eq!(Ticket::parse(&format!("secret={SECRET}")), None);
    }
}
