use std::fs;
use std::path::{Path, PathBuf};

use orbit_core::PairedDevice;

use crate::error::Result;

/// Paired devices, persisted as JSON.
#[derive(Debug)]
pub struct TrustStore {
    path: PathBuf,
    devices: Vec<PairedDevice>,
}

impl TrustStore {
    /// Loads the store at `path`; a missing file is an empty store.
    pub fn load(path: impl Into<PathBuf>) -> Result<Self> {
        let path = path.into();
        let devices = if path.exists() {
            serde_json::from_slice(&fs::read(&path)?)?
        } else {
            Vec::new()
        };
        Ok(TrustStore { path, devices })
    }

    pub fn path(&self) -> &Path {
        &self.path
    }

    pub fn devices(&self) -> &[PairedDevice] {
        &self.devices
    }

    pub fn is_trusted(&self, fingerprint: &str) -> bool {
        self.devices.iter().any(|d| d.fingerprint == fingerprint)
    }

    /// Adds a device, replacing any existing entry with the same device id.
    pub fn add(&mut self, device: PairedDevice) {
        self.devices.retain(|d| d.device_id != device.device_id);
        self.devices.push(device);
    }

    /// Removes the device with the given id; returns whether one was removed.
    pub fn remove(&mut self, device_id: &str) -> bool {
        let before = self.devices.len();
        self.devices.retain(|d| d.device_id != device_id);
        self.devices.len() != before
    }

    pub fn save(&self) -> Result<()> {
        if let Some(parent) = self.path.parent() {
            fs::create_dir_all(parent)?;
        }
        let tmp = self.path.with_extension("json.tmp");
        fs::write(&tmp, serde_json::to_vec_pretty(&self.devices)?)?;
        fs::rename(&tmp, &self.path)?;
        Ok(())
    }
}
