//! Device identity, trust store and TLS configuration for Orbit Link.
//!
//! Peers present self-signed certificates. TLS only proves that the peer holds the
//! key of the certificate it presents; whether that certificate is trusted is decided
//! by the application by comparing its SHA-256 fingerprint against the trust store.

mod error;
mod identity;
mod trust;

pub mod pairing;

pub mod tls;

pub use error::{Error, Result};
pub use identity::{fingerprint, Identity};
pub use trust::TrustStore;
