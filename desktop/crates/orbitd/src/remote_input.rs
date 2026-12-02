use serde_json::Value;
use tokio::process::Command;

const ALLOWED_KEYS: &[&str] = &[
    "Return", "Escape", "BackSpace", "Tab", "space", "Left", "Right", "Up", "Down",
    "Home", "End", "Page_Up", "Page_Down", "Delete",
];

pub async fn execute(body: &Value) -> Result<(), String> {
    let args = command_args(body)?;
    let status = Command::new("xdotool")
        .args(args)
        .status()
        .await
        .map_err(|e| format!("cannot start xdotool: {e}"))?;
    if status.success() {
        Ok(())
    } else {
        Err("xdotool could not perform the requested input".into())
    }
}

fn command_args(body: &Value) -> Result<Vec<String>, String> {
    let action = body["action"].as_str().ok_or("missing remote action")?;
    let args: Vec<String> = match action {    Ok(args)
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
    fn remote_input_rejects_out_of_range_or_unknown_actions() {
        assert!(command_args(&json!({ "action": "move", "dx": 2001, "dy": 0 })).is_err());
        assert!(command_args(&json!({ "action": "click", "button": 9 })).is_err());
        assert!(command_args(&json!({ "action": "shell", "command": "id" })).is_err());
        assert!(command_args(&json!({ "action": "type", "text": "hello" })).is_ok());
    }
}
