use std::env;
use std::path::PathBuf;

/// Directory holding Orbit's identity and trust store.
/// `ORBIT_CONFIG_DIR` overrides the default `$XDG_CONFIG_HOME/orbit` or `~/.config/orbit`.
pub fn config_dir() -> PathBuf {
    if let Some(dir) = env::var_os("ORBIT_CONFIG_DIR") {
        return PathBuf::from(dir);
    }
    if let Some(xdg) = env::var_os("XDG_CONFIG_HOME") {
        if !xdg.is_empty() {
            return PathBuf::from(xdg).join("orbit");
        }
    }
    match env::var_os("HOME") {
        Some(home) => PathBuf::from(home).join(".config").join("orbit"),
        None => PathBuf::from(".orbit"),
    }
}

/// Unix socket used by `orbitctl` to talk to the running daemon.
pub fn control_socket_path() -> PathBuf {
    if let Some(runtime) = env::var_os("XDG_RUNTIME_DIR") {
        if !runtime.is_empty() {
            return PathBuf::from(runtime).join("orbit.sock");
        }
    }
    config_dir().join("orbit.sock")
}

/// Unix socket on which the window reads the phone's raw H.264 stream while mirroring.
pub fn mirror_socket_path() -> PathBuf {
    if let Some(runtime) = env::var_os("XDG_RUNTIME_DIR") {
        if !runtime.is_empty() {
            return PathBuf::from(runtime).join("orbit-mirror.sock");
        }
    }
    config_dir().join("orbit-mirror.sock")
}
