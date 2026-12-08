use std::time::Duration;

use serde_json::Value;
use tokio::process::Command;
use tokio::time::timeout;

use crate::session;

const XDOTOOL_TIMEOUT: Duration = Duration::from_secs(10);

const ALLOWED_KEYS: &[&str] = &[
    "Return",
    "Escape",
    "BackSpace",
    "Tab",
    "space",
    "Left",
    "Right",
    "Up",
    "Down",
    "Home",
    "End",
    "Page_Up",
    "Page_Down",
    "Delete",
    "F5",
    "F11",
    "XF86AudioPlay",
    "XF86AudioNext",
    "XF86AudioPrev",
    "XF86AudioRaiseVolume",
    "XF86AudioLowerVolume",
    "XF86AudioMute",
];

/// Shortcuts the phone may press; anything else is refused so the phone cannot run arbitrary key chords.
const ALLOWED_COMBOS: &[&str] = &[
    "ctrl+c",
    "ctrl+v",
    "ctrl+x",
    "ctrl+a",
    "ctrl+z",
    "ctrl+y",
    "ctrl+f",
    "ctrl+s",
    "ctrl+w",
    "ctrl+t",
    "ctrl+l",
    "ctrl+shift+t",
    "ctrl+Tab",
    "alt+Tab",
    "alt+Left",
    "alt+Right",
];

pub async fn execute(body: &Value) -> Result<(), String> {
    let args = command_args(body)?;
    let mut command = Command::new("xdotool");
    command.args(args);
    session::prepare(&mut command);
    let status = match timeout(XDOTOOL_TIMEOUT, command.status()).await {
        Ok(result) => result.map_err(|e| format!("cannot start xdotool: {e}"))?,
        Err(_) => return Err("xdotool timed out".into()),
    };
    if status.success() {
        Ok(())
    } else {
        Err("xdotool could not perform the requested input".into())
    }
}

fn command_args(body: &Value) -> Result<Vec<String>, String> {
    let action = body["action"].as_str().ok_or("missing remote action")?;
    let args = match action {
        "move" => {
            let dx = body["dx"].as_i64().ok_or("invalid horizontal movement")?;
            let dy = body["dy"].as_i64().ok_or("invalid vertical movement")?;
            if !(-2000..=2000).contains(&dx) || !(-2000..=2000).contains(&dy) {
                return Err("pointer movement is outside the allowed range".into());
            }
            vec![
                "mousemove_relative".into(),
                "--".into(),
                dx.to_string(),
                dy.to_string(),
            ]
        }
        "moveto" => {
            let x = body["x"].as_i64().ok_or("invalid x position")?;
            let y = body["y"].as_i64().ok_or("invalid y position")?;
            if !(0..=16384).contains(&x) || !(0..=16384).contains(&y) {
                return Err("pointer position is outside the screen".into());
            }
            vec!["mousemove".into(), x.to_string(), y.to_string()]
        }
        "clickat" | "downat" | "upat" => {
            let x = body["x"].as_i64().ok_or("invalid x position")?;
            let y = body["y"].as_i64().ok_or("invalid y position")?;
            if !(0..=16384).contains(&x) || !(0..=16384).contains(&y) {
                return Err("pointer position is outside the screen".into());
            }
            let button = body["button"].as_u64().unwrap_or(1);
            if !(1..=3).contains(&button) {
                return Err("only left, middle, and right mouse buttons are allowed".into());
            }
            let step = match action {
                "clickat" => "click",
                "downat" => "mousedown",
                _ => "mouseup",
            };
            vec![
                "mousemove".into(),
                x.to_string(),
                y.to_string(),
                step.into(),
                button.to_string(),
            ]
        }
        "down" | "up" => {
            let button = body["button"].as_u64().unwrap_or(1);
            if !(1..=3).contains(&button) {
                return Err("only left, middle, and right mouse buttons are allowed".into());
            }
            let name = if action == "down" {
                "mousedown"
            } else {
                "mouseup"
            };
            vec![name.into(), button.to_string()]
        }
        "click" => {
            let button = body["button"].as_u64().ok_or("invalid mouse button")?;
            if !(1..=3).contains(&button) {
                return Err("only left, middle, and right mouse buttons are allowed".into());
            }
            vec!["click".into(), button.to_string()]
        }
        "dblclick" => {
            let button = body["button"].as_u64().unwrap_or(1);
            if !(1..=3).contains(&button) {
                return Err("only left, middle, and right mouse buttons are allowed".into());
            }
            vec![
                "click".into(),
                "--repeat".into(),
                "2".into(),
                "--delay".into(),
                "80".into(),
                button.to_string(),
            ]
        }
        "combo" => {
            let combo = body["combo"].as_str().ok_or("missing key combination")?;
            if !ALLOWED_COMBOS.contains(&combo) {
                return Err("key combination is not in the remote-control allowlist".into());
            }
            vec!["key".into(), combo.into()]
        }
        "scroll" => {
            let direction = body["direction"]
                .as_str()
                .ok_or("missing scroll direction")?;
            let button = match direction {
                "up" => "4",
                "down" => "5",
                "left" => "6",
                "right" => "7",
                _ => return Err("invalid scroll direction".into()),
            };
            let amount = body["amount"].as_u64().unwrap_or(1);
            if !(1..=10).contains(&amount) {
                return Err("scroll amount must be between 1 and 10".into());
            }
            vec![
                "click".into(),
                "--repeat".into(),
                amount.to_string(),
                "--delay".into(),
                "0".into(),
                button.into(),
            ]
        }
        "key" => {
            let key = body["key"].as_str().ok_or("missing key name")?;
            if !ALLOWED_KEYS.contains(&key) {
                return Err("key is not in the remote-control allowlist".into());
            }
            vec!["key".into(), key.into()]
        }
        "type" => {
            let text = body["text"].as_str().ok_or("missing text")?;
            if text.is_empty() || text.len() > 512 {
                return Err("typed text must be between 1 and 512 bytes".into());
            }
            vec![
                "type".into(),
                "--clearmodifiers".into(),
                "--delay".into(),
                "1".into(),
                "--".into(),
                text.into(),
            ]
        }
        _ => return Err("unsupported remote action".into()),
    };
    Ok(args)
}

#[cfg(test)]
mod tests {
    use super::{command_args, ALLOWED_KEYS};
    use serde_json::json;

    #[test]
    fn remote_key_allowlist_excludes_arbitrary_commands() {
        assert!(ALLOWED_KEYS.contains(&"Return"));
        assert!(ALLOWED_KEYS.contains(&"Escape"));
        assert!(!ALLOWED_KEYS.contains(&"xdotool"));
        assert!(!ALLOWED_KEYS.contains(&"Control_L+Alt_L+t"));
    }

    #[test]
    fn double_clicks_and_shortcuts_are_limited_to_known_values() {
        assert_eq!(
            command_args(&json!({ "action": "dblclick" })).unwrap(),
            vec!["click", "--repeat", "2", "--delay", "80", "1"]
        );
        assert!(command_args(&json!({ "action": "dblclick", "button": 8 })).is_err());
        assert_eq!(
            command_args(&json!({ "action": "combo", "combo": "ctrl+c" })).unwrap(),
            vec!["key", "ctrl+c"]
        );
        assert!(command_args(&json!({ "action": "combo", "combo": "ctrl+alt+Delete" })).is_err());
        assert!(command_args(&json!({ "action": "key", "key": "XF86AudioMute" })).is_ok());
    }

    #[test]
    fn remote_input_rejects_out_of_range_or_unknown_actions() {
        assert!(command_args(&json!({ "action": "move", "dx": 2001, "dy": 0 })).is_err());
        assert!(command_args(&json!({ "action": "click", "button": 9 })).is_err());
        assert!(command_args(&json!({ "action": "shell", "command": "id" })).is_err());
        assert!(command_args(&json!({ "action": "type", "text": "hello" })).is_ok());
        assert_eq!(
            command_args(&json!({ "action": "moveto", "x": 10, "y": 20 })).unwrap(),
            vec!["mousemove", "10", "20"]
        );
        assert!(command_args(&json!({ "action": "moveto", "x": -1, "y": 20 })).is_err());
        assert_eq!(
            command_args(&json!({ "action": "down", "button": 1 })).unwrap(),
            vec!["mousedown", "1"]
        );
        assert!(command_args(&json!({ "action": "up", "button": 7 })).is_err());
        assert_eq!(
            command_args(&json!({ "action": "clickat", "x": 5, "y": 6, "button": 3 })).unwrap(),
            vec!["mousemove", "5", "6", "click", "3"]
        );
        assert_eq!(
            command_args(&json!({ "action": "downat", "x": 5, "y": 6 })).unwrap(),
            vec!["mousemove", "5", "6", "mousedown", "1"]
        );
        assert!(command_args(&json!({ "action": "upat", "x": 99999, "y": 6 })).is_err());
    }
}
