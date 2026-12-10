//! Environment for helper programs (`xclip`, `xdotool`, `notify-send`).
//!
//! `orbitd` runs as a systemd user service that can start before the graphical session has
//! exported `DISPLAY`, so the helpers would fail with "cannot open display". Fall back to the
//! default X11 display of a single-seat desktop when the variables are missing.

use std::path::PathBuf;

use tokio::process::Command;

pub fn prepare(command: &mut Command) {
    command.kill_on_drop(true);
    #[cfg(windows)]
    {
        // No console window flashing up for every helper program.
        command.creation_flags(0x0800_0000);
    }
    if std::env::var_os("DISPLAY").is_none_or(|value| value.is_empty()) {
        command.env("DISPLAY", ":0");
    }
    if std::env::var_os("XAUTHORITY").is_none_or(|value| value.is_empty()) {
        if let Some(home) = std::env::var_os("HOME") {
            let path = PathBuf::from(home).join(".Xauthority");
            if path.exists() {
                command.env("XAUTHORITY", path);
            }
        }
    }
}
