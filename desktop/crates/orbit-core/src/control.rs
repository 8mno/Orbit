use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PairedDevice {
    pub device_id: String,
    pub name: String,
    pub fingerprint: String,
}

/// Reply of the daemon's control socket to the `status` command.
#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct StatusReply {
    pub device_id: String,
    pub device_name: String,
    pub fingerprint: String,
    pub protocol_version: u32,
    pub port: u16,
    pub paired: Vec<PairedDevice>,
}
