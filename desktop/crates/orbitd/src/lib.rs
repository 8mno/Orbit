//! Orbit daemon: accepts TLS connections from devices, pairs them, and serves paired devices.

pub mod clipboard;
pub mod clipboard_sync;
pub mod control;
pub mod device_info;
pub mod features;
pub mod ipc;
pub mod mirror;
pub mod notification;
pub mod peer;
pub mod phone;
pub mod photo;
pub mod powershell;
pub mod remote_input;
pub mod screen;
pub mod session;
pub mod share;
pub mod state;
pub mod sync;
pub mod transfer;

pub use peer::{handle_peer, BoxError};
pub use state::State;

pub const DEFAULT_PORT: u16 = 17160;
