use std::sync::Arc;

use crate::clipboard::read_text;
use crate::transfer::send_file;
use orbit_core::Packet;
use serde_json::json;
use std::path::Path;
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};

use crate::peer::BoxError;
use crate::state::State;

/// Serves one request on the control socket: a single command line, a single JSON reply line.
pub async fn handle_control<S>(state: Arc<State>, mut stream: S) -> Result<(), BoxError>
where
    S: AsyncRead + AsyncWrite + Unpin,
{
    let mut buf = [0u8; 4096];
    let n = stream.read(&mut buf).await?;
    let command = String::from_utf8_lossy(&buf[..n]).trim().to_string();

    let reply = if let Some(arguments) = command.strip_prefix("send-file ") {
        let mut parts = arguments.splitn(2, ' ');
        match (parts.next(), parts.next()) {
            (Some(device_id), Some(path)) if !device_id.is_empty() && !path.is_empty() => {
                match send_file(&state, device_id, Path::new(path)).await {
                    Ok(()) => {
                        let name = Path::new(path)
                            .file_name()
                            .and_then(|v| v.to_str())
                            .unwrap_or("file")
                            .to_string();
                        state.log_activity("sent", format!("Sent {name}"));
                        if state.features.popup_allowed("popupFiles") {
                            tokio::spawn(crate::notification::notify_local(
                                "File sent".to_string(),
                                format!("{name} reached your phone"),
                            ));
                        }
                        ok()
                    }
                    Err(message) => {
                        state.log_activity("failure", format!("Could not send a file: {message}"));
                        error(&message)
                    }
                }
            }
            _ => error("usage: send-file <device id> <path>"),
        }
    } else if let Some(arguments) = command.strip_prefix("send-text ") {
        // `send-text <device id> <JSON string>`: the JSON string keeps newlines on one line.
        let (device_id, payload) = arguments.split_once(' ').unwrap_or(("", ""));
        match serde_json::from_str::<String>(payload) {
            Ok(text) if !text.is_empty() && text.len() <= crate::clipboard::MAX_CLIPBOARD_BYTES => {
                match state
                    .send_to_device(
                        device_id,
                        Packet::new("orbit.share.text", json!({ "text": text })),
                    )
                    .await
                {
                    Ok(()) => {
                        let kind = if crate::share::is_link(&text) {
                            "a link"
                        } else {
                            "text"
                        };
                        state.log_activity("sent", format!("Sent {kind}"));
                        ok()
                    }
                    Err(message) => error(&message),
                }
            }
            _ => error("usage: send-text <device id> <JSON string up to 128 KiB>"),
        }
    } else if let Some(device_id) = command.strip_prefix("send-clipboard ") {
        match read_text().await {
            Ok(text) => {
                let large = text.len() > crate::clipboard::MAX_CLIPBOARD_BYTES;
                let packet = if large {
                    let mut packet =
                        Packet::new(orbit_core::CLIPBOARD_TEXT, json!({ "size": text.len() }));
                    packet.payload = text.as_bytes().to_vec();
                    packet
                } else {
                    Packet::new("orbit.clipboard.update", json!({ "text": text }))
                };
                match state.send_to_device(device_id, packet).await {
                    Ok(()) => {
                        let label = if large {
                            format!("Long text ({} KB)", text.len().div_ceil(1024))
                        } else {
                            text.clone()
                        };
                        state.record_clipboard("sent", &label);
                        ok()
                    }
                    Err(message) => error(&message),
                }
            }
            Err(message) => error(&message),
        }
    } else if let Some(device_id) = command.strip_prefix("send-clipboard-image ") {
        match crate::clipboard::read_image().await {
            Ok(bytes) => {
                let mime = crate::clipboard::image_mime(&bytes).unwrap_or("image/png");
                let size = bytes.len();
                let mut packet = Packet::new(
                    orbit_core::CLIPBOARD_IMAGE,
                    json!({ "size": size, "mime": mime }),
                );
                packet.payload = bytes;
                match state.send_to_device(device_id, packet).await {
                    Ok(()) => {
                        state.record_clipboard(
                            "sent",
                            &format!("Picture ({} KB)", size.div_ceil(1024)),
                        );
                        ok()
                    }
                    Err(message) => error(&message),
                }
            }
            Err(message) => error(&message),
        }
    } else if command == "refresh-photo" {
        // The window saved a new picture; push it to every connected phone.
        let packet = crate::photo::own_packet().unwrap_or_else(crate::photo::removal_packet);
        for device in state.status().connected {
            let _ = state.send_to_device(&device, packet.clone()).await;
        }
        ok()
    } else if let Some(arguments) = command.strip_prefix("remote ") {
        let mut parts = arguments.splitn(3, ' ');
        let device_id = parts.next().unwrap_or("");
        let action = parts.next().unwrap_or("");
        let remainder = parts.next().unwrap_or("");
        let body = match action {
            "back" | "home" | "recents" => Some(json!({ "action": action })),
            "tap" => {
                let mut coordinates = remainder.split_whitespace();
                let x = coordinates.next().and_then(|v| v.parse::<i32>().ok());
                let y = coordinates.next().and_then(|v| v.parse::<i32>().ok());
                // An optional hold time in milliseconds turns the tap into a long press.
                let hold = match coordinates.next() {
                    Some(value) => value.parse::<u64>().ok().map(Some),
                    None => Some(None),
                };
                match (x, y, hold, coordinates.next()) {
                    (Some(x), Some(y), Some(None), None) => {
                        Some(json!({ "action": "tap", "x": x, "y": y }))
                    }
                    (Some(x), Some(y), Some(Some(hold)), None) => {
                        Some(json!({ "action": "tap", "x": x, "y": y, "duration": hold }))
                    }
                    _ => None,
                }
            }
            "swipe" => {
                let mut coordinates = remainder.split_whitespace();
                let x1 = coordinates.next().and_then(|v| v.parse::<i32>().ok());
                let y1 = coordinates.next().and_then(|v| v.parse::<i32>().ok());
                let x2 = coordinates.next().and_then(|v| v.parse::<i32>().ok());
                let y2 = coordinates.next().and_then(|v| v.parse::<i32>().ok());
                let duration_text = coordinates.next();
                let duration = match duration_text {
                    Some(value) => value.parse::<u64>().ok(),
                    None => Some(300),
                };
                if coordinates.next().is_none() {
                    match (x1, y1, x2, y2, duration) {
                        (Some(x1), Some(y1), Some(x2), Some(y2), Some(duration)) => Some(json!({
                            "action": "swipe",
                            "x1": x1,
                            "y1": y1,
                            "x2": x2,
                            "y2": y2,
                            "duration": duration,
                        })),
                        _ => None,
                    }
                } else {
                    None
                }
            }
            "text"
                if !remainder.is_empty()
                    && remainder.len() <= 512
                    && !remainder.chars().any(char::is_control) =>
            {
                Some(json!({ "action": "text", "text": remainder }))
            }
            _ => None,
        };
        if device_id.is_empty() {
            error("usage: remote <device-id> back|home|tap <x> <y>|swipe <x1> <y1> <x2> <y2> [duration]|text <text>")
        } else if let Some(body) = body {
            match state
                .send_to_device(device_id, Packet::new("orbit.remote.command", body))
                .await
            {
                Ok(()) => ok(),
                Err(message) => error(&message),
            }
        } else {
            error("invalid remote command")
        }
    } else if let Some(arguments) = command.strip_prefix("feature ") {
        let mut parts = arguments.split_whitespace();
        match (parts.next(), parts.next(), parts.next()) {
            (Some(name), Some(value @ ("on" | "off")), None) => {
                match state.features.set(name, value == "on") {
                    Ok(()) => {
                        if name == "screenForPhone" && value == "off" {
                            state.screen.stop();
                        }
                        if name == "keepHistory" && value == "off" {
                            state.clear_history();
                        }
                        ok()
                    }
                    Err(message) => error(&message),
                }
            }
            _ => error("usage: feature <name> <on|off>"),
        }
    } else if let Some(arguments) = command.strip_prefix("find-phone ") {
        match arguments.split_whitespace().collect::<Vec<_>>().as_slice() {
            [device_id, action @ ("start" | "stop")] => {
                let packet = Packet::new(format!("orbit.find.{action}"), json!({}));
                match state.send_to_device(device_id, packet).await {
                    Ok(()) => ok(),
                    Err(message) => error(&message),
                }
            }
            _ => error("usage: find-phone <device-id> <start|stop>"),
        }
    } else if let Some(arguments) = command.strip_prefix("media ") {
        match arguments.split_whitespace().collect::<Vec<_>>().as_slice() {
            [device_id, action @ ("play" | "pause" | "playpause" | "next" | "previous")] => {
                let packet = Packet::new("orbit.media.command", json!({ "action": action }));
                match state.send_to_device(device_id, packet).await {
                    Ok(()) => ok(),
                    Err(message) => error(&message),
                }
            }
            _ => error("usage: media <device-id> <play|pause|playpause|next|previous>"),
        }
    } else if let Some(arguments) = command.strip_prefix("reply ") {
        // Tab-separated so that the message may contain spaces.
        let mut parts = arguments.splitn(3, '\t');
        let device_id = parts.next().unwrap_or("");
        let reply_id = parts.next().unwrap_or("");
        let text = parts.next().unwrap_or("");
        if device_id.is_empty()
            || reply_id.is_empty()
            || reply_id.len() > 64
            || text.is_empty()
            || text.len() > 2 * 1024
            || text.chars().any(char::is_control)
        {
            error("usage: reply <device-id><TAB><reply id><TAB><message>")
        } else {
            let packet = Packet::new(
                "orbit.notification.reply",
                json!({ "replyId": reply_id, "text": text }),
            );
            match state.send_to_device(device_id, packet).await {
                Ok(()) => ok(),
                Err(message) => error(&message),
            }
        }
    } else if let Some(arguments) = command.strip_prefix("quiet-hours ") {
        let parts: Vec<&str> = arguments.split_whitespace().collect();
        let hours = match parts.as_slice() {
            ["off"] => Ok(None),
            [start, end] => match (start.parse::<u8>(), end.parse::<u8>()) {
                (Ok(start), Ok(end)) => Ok(Some(orbit_core::QuietHours { start, end })),
                _ => Err("hours must be numbers from 0 to 23"),
            },
            _ => Err("usage: quiet-hours <start> <end> | off"),
        };
        match hours {
            Ok(hours) => match state.features.set_quiet_hours(hours) {
                Ok(()) => ok(),
                Err(message) => error(&message),
            },
            Err(message) => error(message),
        }
    } else if let Some(arguments) = command.strip_prefix("mirror-start ") {
        // `mirror-start <device id> <max size px> <fps> <kbps>`
        let parts: Vec<&str> = arguments.split_whitespace().collect();
        let numbers: Option<Vec<u32>> = parts
            .iter()
            .skip(1)
            .map(|value| value.parse::<u32>().ok())
            .collect();
        match (parts.first(), numbers.as_deref()) {
            (Some(device_id), Some(&[max_size, fps, kbps]))
                if (240..=2560).contains(&max_size)
                    && (5..=60).contains(&fps)
                    && (200..=12_000).contains(&kbps) =>
            {
                let packet = Packet::new(
                    "orbit.mirror.start",
                    json!({ "maxSize": max_size, "fps": fps, "bitrate": kbps * 1000 }),
                );
                match state.send_to_device(device_id, packet).await {
                    Ok(()) => {
                        state.mirror.begin(device_id);
                        ok()
                    }
                    Err(message) => error(&message),
                }
            }
            _ => error("usage: mirror-start <device id> <240-2560> <5-60> <200-12000>"),
        }
    } else if let Some(device_id) = command.strip_prefix("mirror-stop ") {
        let _ = state
            .send_to_device(device_id, Packet::new("orbit.mirror.stop", json!({})))
            .await;
        state.mirror.end();
        ok()
    } else if let Some(device_id) = command.strip_prefix("mirror-keyframe ") {
        match state
            .send_to_device(device_id, Packet::new("orbit.mirror.keyframe", json!({})))
            .await
        {
            Ok(()) => ok(),
            Err(message) => error(&message),
        }
    } else if let Some(arguments) = command.strip_prefix("notify ") {
        // Tab-separated so that the title may contain spaces.
        let mut parts = arguments.splitn(3, '\t');
        let device_id = parts.next().unwrap_or("");
        let title = parts.next().unwrap_or("");
        let text = parts.next().unwrap_or("");
        if device_id.is_empty()
            || title.is_empty()
            || text.is_empty()
            || title.len() > 512
            || text.len() > 2 * 1024
            || title.chars().any(char::is_control)
            || text.chars().any(char::is_control)
        {
            error("usage: notify <device-id> <title> <message>")
        } else {
            match state
                .send_to_device(
                    device_id,
                    Packet::new(
                        "orbit.notification.display",
                        json!({ "title": title, "text": text }),
                    ),
                )
                .await
            {
                Ok(()) => ok(),
                Err(message) => error(&message),
            }
        }
    } else {
        execute(&state, &command)
    };
    stream.write_all(reply.as_bytes()).await?;
    stream.write_all(b"\n").await?;
    stream.shutdown().await?;
    Ok(())
}

/// Commands: `status`, `accept`, `reject`, `unpair <device id>`.
pub fn execute(state: &State, command: &str) -> String {
    let mut parts = command.split_whitespace();
    match (parts.next(), parts.next(), parts.next()) {
        (Some("status"), None, None) => {
            serde_json::to_string(&state.status()).unwrap_or_else(|e| error(&e.to_string()))
        }
        (Some("pair-start"), None, None) => answer(state.start_invite().map(|_| ())),
        (Some("pair-stop"), None, None) => {
            state.end_invite();
            ok()
        }
        (Some("accept"), None, None) => answer(state.decide(true)),
        (Some("reject"), None, None) => answer(state.decide(false)),
        (Some("remote-enable"), None, None) => {
            state.set_remote_control_enabled(true);
            ok()
        }
        (Some("remote-disable"), None, None) => {
            state.set_remote_control_enabled(false);
            state.screen.stop();
            ok()
        }
        (Some("unpair"), Some(id), None) => match state.unpair(id) {
            Ok(true) => ok(),
            Ok(false) => error("no paired device with that id"),
            Err(e) => error(&e.to_string()),
        },
        _ => error("unknown command"),
    }
}

fn answer(result: Result<(), String>) -> String {
    match result {
        Ok(()) => ok(),
        Err(message) => error(&message),
    }
}

fn ok() -> String {
    json!({ "ok": true }).to_string()
}

fn error(message: &str) -> String {
    json!({ "error": message }).to_string()
}
