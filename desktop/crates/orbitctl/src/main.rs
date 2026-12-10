use std::io::{Read, Write};
use std::process::ExitCode;

use orbit_core::ipc::{self, Endpoint};
use orbit_core::StatusReply;

const USAGE: &str =
    "usage: orbitctl status | doctor | accept | reject | unpair <device id> | send-file <device id> <path> | send-clipboard <device id> | send-text <device id> <text> | notify <device-id> <title> <message> | remote-enable | remote-disable | remote <device-id> back|home|tap <x> <y>|swipe <x1> <y1> <x2> <y2> [duration]|text <text>";

fn main() -> ExitCode {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let result = match args
        .iter()
        .map(String::as_str)
        .collect::<Vec<_>>()
        .as_slice()
    {
        ["status"] => status(),
        ["doctor"] => doctor(),
        ["accept"] => command(
            "accept",
            "Pairing accepted on this device. Confirm on the phone too.",
        ),
        ["reject"] => command("reject", "Pairing rejected."),
        ["unpair", id] => command(&format!("unpair {id}"), "Device unpaired."),
        // The daemon has its own working directory, so it needs an absolute path.
        ["send-file", id, path] => match std::fs::canonicalize(path) {
            Ok(full) => command(
                &format!("send-file {id} {}", full.display()),
                "File transfer completed.",
            ),
            Err(error) => Err(format!("cannot read {path}: {error}")),
        },
        ["send-clipboard", id] => command(
            &format!("send-clipboard {id}"),
            "Clipboard queued for the paired device.",
        ),
        ["send-text", id, text @ ..] if !text.is_empty() => {
            let payload = serde_json::Value::String(text.join(" ")).to_string();
            command(
                &format!("send-text {id} {payload}"),
                "Text sent to the paired device.",
            )
        }
        ["notify", id, title, text @ ..] => {
            let title = title.replace(['\n', '\r', '\t'], " ");
            let message = text.join(" ").replace(['\n', '\r', '\t'], " ");
            command(
                &format!("notify {id}\t{title}\t{message}"),
                "Notification queued for the paired device.",
            )
        }
        ["remote-enable"] => command(
            "remote-enable",
            "Remote input enabled until the daemon restarts.",
        ),
        ["remote-disable"] => command("remote-disable", "Remote input disabled."),
        ["remote", id, action] if *action == "back" || *action == "home" => {
            command(&format!("remote {id} {action}"), "Remote command queued.")
        }
        ["remote", id, "tap", x, y] => {
            command(&format!("remote {id} tap {x} {y}"), "Remote tap queued.")
        }
        ["remote", id, "swipe", x1, y1, x2, y2] => command(
            &format!("remote {id} swipe {x1} {y1} {x2} {y2}"),
            "Remote swipe queued.",
        ),
        ["remote", id, "swipe", x1, y1, x2, y2, duration] => command(
            &format!("remote {id} swipe {x1} {y1} {x2} {y2} {duration}"),
            "Remote swipe queued.",
        ),
        ["remote", id, "text", text @ ..] => {
            let message = text.join(" ").replace(['\n', '\r'], " ");
            command(
                &format!("remote {id} text {message}"),
                "Remote text queued.",
            )
        }
        _ => {
            eprintln!("{USAGE}");
            return ExitCode::from(2);
        }
    };
    match result {
        Ok(()) => ExitCode::SUCCESS,
        Err(e) => {
            eprintln!("orbitctl: {e}");
            ExitCode::FAILURE
        }
    }
}

#[cfg(not(unix))]
fn doctor() -> Result<(), String> {
    Err("doctor is not available on Windows yet".to_string())
}

#[cfg(unix)]
fn doctor() -> Result<(), String> {
    use std::os::unix::process::CommandExt;
    let error = std::process::Command::new("orbit-doctor").exec();
    Err(format!(
        "cannot run orbit-doctor ({error}); it is installed with the Orbit package"
    ))
}

fn request(command: &str) -> Result<String, String> {
    let mut stream = ipc::connect(Endpoint::Control).map_err(|e| {
        format!(
            "cannot reach orbitd at {} ({e}); is it running?",
            ipc::describe(Endpoint::Control)
        )
    })?;
    stream
        .write_all(format!("{command}\n").as_bytes())
        .map_err(|e| e.to_string())?;
    let mut reply = String::new();
    stream
        .read_to_string(&mut reply)
        .map_err(|e| e.to_string())?;
    Ok(reply.trim().to_string())
}

fn command(command: &str, success: &str) -> Result<(), String> {
    let reply = request(command)?;
    let value: serde_json::Value =
        serde_json::from_str(&reply).map_err(|e| format!("unexpected reply from orbitd: {e}"))?;
    if let Some(message) = value["error"].as_str() {
        return Err(message.to_string());
    }
    println!("{success}");
    Ok(())
}

fn status() -> Result<(), String> {
    let reply = request("status")?;
    let status: StatusReply =
        serde_json::from_str(&reply).map_err(|e| format!("unexpected reply from orbitd: {e}"))?;

    println!(
        "Device:       {} ({})",
        status.device_name, status.device_id
    );
    println!("Fingerprint:  {}", status.fingerprint);
    println!("Port:         {}", status.port);
    println!("Protocol:     {}", status.protocol_version);
    println!(
        "Remote input: {}",
        if status.remote_control_enabled {
            "enabled"
        } else {
            "disabled"
        }
    );
    for device in &status.device_status {
        println!(
            "Status:       {} · {} · {}",
            device.device_name, device.platform, device.os_version
        );
        if let Some(battery) = device.battery_percent {
            println!("Battery:      {battery}%");
        }
        if let (Some(total), Some(free)) = (device.storage_total_bytes, device.storage_free_bytes) {
            println!("Storage:      {} / {} bytes free", free, total);
        }
    }
    if status.paired.is_empty() {
        println!("Paired:       none");
    } else {
        println!("Paired:");
        for device in &status.paired {
            let state = if status.connected.contains(&device.device_id) {
                "connected"
            } else {
                "offline"
            };
            println!("  {} ({}) - {state}", device.name, device.device_id);
        }
    }
    if let Some(pending) = &status.pending {
        println!();
        println!(
            "Pairing request from {} ({})",
            pending.device_name, pending.device_id
        );
        println!("Verification code: {}", pending.code);
        println!("Compare it with the code on the phone, then run `orbitctl accept` or `orbitctl reject`.");
    }
    Ok(())
}
