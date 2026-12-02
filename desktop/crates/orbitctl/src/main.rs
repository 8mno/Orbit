use std::io::{Read, Write};
use std::os::unix::net::UnixStream;
use std::process::ExitCode;

use orbit_core::{paths, StatusReply};

fn main() -> ExitCode {
    let mut args = std::env::args().skip(1);
    match args.next().as_deref() {
        Some("status") => match status() {
            Ok(()) => ExitCode::SUCCESS,
            Err(e) => {
                eprintln!("orbitctl: {e}");
                ExitCode::FAILURE
            }
        },
        _ => {
            eprintln!("usage: orbitctl status");
            ExitCode::from(2)
        }
    }
}

fn status() -> Result<(), String> {
    let path = paths::control_socket_path();
    let mut stream = UnixStream::connect(&path).map_err(|e| {
        format!(
            "cannot reach orbitd at {} ({e}); is it running?",
            path.display()
        )
    })?;
    stream.write_all(b"status\n").map_err(|e| e.to_string())?;

    let mut reply = String::new();
    stream
        .read_to_string(&mut reply)
        .map_err(|e| e.to_string())?;
    let status: StatusReply = serde_json::from_str(reply.trim())
        .map_err(|e| format!("unexpected reply from orbitd: {e}"))?;

    println!(
        "Device:       {} ({})",
        status.device_name, status.device_id
    );
    println!("Fingerprint:  {}", status.fingerprint);
    println!("Port:         {}", status.port);
    println!("Protocol:     {}", status.protocol_version);
    if status.paired.is_empty() {
        println!("Paired:       none");
    } else {
        println!("Paired:");
        for device in &status.paired {
            println!("  {} ({})", device.name, device.device_id);
        }
    }
    Ok(())
}
