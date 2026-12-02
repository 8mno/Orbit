use tokio::process::Command;

const MAX_NOTIFICATION_BYTES: usize = 8 * 1024;

pub async fn show(package_name: &str, title: &str, body: &str) -> Result<(), String> {
    if package_name.len() > 256 || title.len() > 512 || body.len() > MAX_NOTIFICATION_BYTES {
        return Err("notification payload exceeds the size limit".into());
    }
    if title.is_empty() && body.is_empty() {
        return Err("notification is empty".into());
    }
    let app_name = format!("Orbit · {}", package_name);
    let status = Command::new("notify-send")
        .args(["--app-name", &app_name, "--urgency=normal", title, body])
        .status()
        .await
        .map_err(|e| format!("cannot start notify-send: {e}"))?;
    if status.success() {
        Ok(())
    } else {
        Err("desktop notification could not be displayed".into())
    }
}
