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
    if cfg!(windows) {
        if let Some(dir) = windows_config_dir(env::var_os("APPDATA").as_deref()) {
            return dir;
        }
    }
    match env::var_os("HOME") {
        Some(home) => PathBuf::from(home).join(".config").join("orbit"),
        None => PathBuf::from(".orbit"),
    }
}

/// `%APPDATA%\Orbit` on Windows; `None` when `APPDATA` is missing or empty.
pub fn windows_config_dir(appdata: Option<&std::ffi::OsStr>) -> Option<PathBuf> {
    appdata
        .filter(|value| !value.is_empty())
        .map(|value| PathBuf::from(value).join("Orbit"))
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

#[cfg(test)]
mod tests {
    use super::windows_config_dir;
    use std::ffi::OsStr;
    use std::path::PathBuf;

    #[test]
    fn windows_config_lives_under_appdata() {
        assert_eq!(
            windows_config_dir(Some(OsStr::new("appdata"))),
            Some(PathBuf::from("appdata").join("Orbit"))
        );
    }

    #[test]
    fn missing_or_empty_appdata_gives_nothing() {
        assert_eq!(windows_config_dir(None), None);
        assert_eq!(windows_config_dir(Some(OsStr::new(""))), None);
    }
}
