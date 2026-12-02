use std::fmt::Write as _;
use std::fs;
use std::path::Path;

use rcgen::{CertificateParams, DistinguishedName, DnType, KeyPair, PKCS_ECDSA_P256_SHA256};
use rustls::pki_types::{CertificateDer, PrivatePkcs8KeyDer};
use sha2::{Digest, Sha256};

use crate::error::Result;

const CERT_FILE: &str = "identity-cert.der";
const KEY_FILE: &str = "identity-key.der";

/// This device's long-term self-signed certificate (EC P-256) and private key.
#[derive(Clone)]
pub struct Identity {
    cert: CertificateDer<'static>,
    key: Vec<u8>,
}

impl Identity {
    pub fn generate() -> Result<Self> {
        let key_pair = KeyPair::generate_for(&PKCS_ECDSA_P256_SHA256)?;
        let mut params = CertificateParams::new(Vec::<String>::new())?;
        let mut name = DistinguishedName::new();
        name.push(DnType::CommonName, "orbit");
        params.distinguished_name = name;
        let cert = params.self_signed(&key_pair)?;
        Ok(Identity {
            cert: cert.der().clone(),
            key: key_pair.serialize_der(),
        })
    }

    /// Loads the identity stored in `dir`, creating and saving a new one if absent.
    pub fn load_or_create(dir: &Path) -> Result<Self> {
        let cert_path = dir.join(CERT_FILE);
        let key_path = dir.join(KEY_FILE);
        if cert_path.exists() && key_path.exists() {
            return Ok(Identity {
                cert: CertificateDer::from(fs::read(&cert_path)?),
                key: fs::read(&key_path)?,
            });
        }
        fs::create_dir_all(dir)?;
        let identity = Self::generate()?;
        fs::write(&cert_path, identity.cert.as_ref())?;
        write_private(&key_path, &identity.key)?;
        Ok(identity)
    }

    pub fn cert(&self) -> &CertificateDer<'static> {
        &self.cert
    }

    pub fn key(&self) -> PrivatePkcs8KeyDer<'static> {
        PrivatePkcs8KeyDer::from(self.key.clone())
    }

    pub fn fingerprint(&self) -> String {
        fingerprint(&self.cert)
    }

    /// Stable identifier derived from the certificate: the first 32 hex digits of its fingerprint.
    pub fn device_id(&self) -> String {
        self.fingerprint()[..32].to_string()
    }
}

/// SHA-256 of the DER-encoded certificate, as 64 lowercase hex digits.
pub fn fingerprint(cert: &CertificateDer<'_>) -> String {
    let digest = Sha256::digest(cert.as_ref());
    let mut out = String::with_capacity(64);
    for byte in digest.iter() {
        let _ = write!(out, "{byte:02x}");
    }
    out
}

#[cfg(unix)]
fn write_private(path: &Path, data: &[u8]) -> Result<()> {
    use std::io::Write;
    use std::os::unix::fs::OpenOptionsExt;

    let mut file = fs::OpenOptions::new()
        .write(true)
        .create(true)
        .truncate(true)
        .mode(0o600)
        .open(path)?;
    file.write_all(data)?;
    Ok(())
}

#[cfg(not(unix))]
fn write_private(path: &Path, data: &[u8]) -> Result<()> {
    fs::write(path, data)?;
    Ok(())
}
