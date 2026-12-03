use std::process::Stdio;

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::process::Command;

use crate::session;

pub const MAX_CLIPBOARD_BYTES: usize = 128 * 1024;

pub async fn write_text(text: &str) -> Result<(), String> {
    if text.len() > MAX_CLIPBOARD_BYTES {
        return Err("clipboard text exceeds the 128 KiB limit".into());
    }
    let mut command = Command::new("xclip");
    command
        .args(["-selection", "clipboard", "-i"])
        .stdin(Stdio::piped())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    session::prepare(&mut command);
    let mut child = command
        .spawn()
        .map_err(|e| format!("cannot start xclip: {e}"))?;
    let mut stdin = child.stdin.take().ok_or("xclip stdin unavailable")?;
    if let Err(error) = stdin.write_all(text.as_bytes()).await {
        drop(stdin);
        let _ = child.kill().await;
        let _ = child.wait().await;
        return Err(error.to_string());
    }
    drop(stdin);
    let status = child.wait().await.map_err(|e| e.to_string())?;
    if status.success() {
        Ok(())
    } else {
        Err("xclip could not update the desktop clipboard".into())
    }
}

pub async fn read_text() -> Result<String, String> {
    let mut command = Command::new("xclip");
    command
        .args(["-selection", "clipboard", "-o"])
        .stdout(Stdio::piped())
        .stderr(Stdio::null());
    session::prepare(&mut command);
    let mut child = command
        .spawn()
        .map_err(|e| format!("cannot read desktop clipboard: {e}"))?;
    let stdout = child.stdout.take().ok_or("xclip stdout unavailable")?;
    let mut bytes = Vec::with_capacity(MAX_CLIPBOARD_BYTES + 1);
    let read_result = stdout
        .take((MAX_CLIPBOARD_BYTES + 1) as u64)
        .read_to_end(&mut bytes)
        .await;
    if let Err(error) = read_result {
        let _ = child.kill().await;
        let _ = child.wait().await;
        return Err(error.to_string());
    }
    if bytes.len() > MAX_CLIPBOARD_BYTES {
        let _ = child.kill().await;
        let _ = child.wait().await;
        return Err("desktop clipboard text exceeds the 128 KiB limit".into());
    }
    let status = child.wait().await.map_err(|e| e.to_string())?;
    if !status.success() {
        return Err("xclip could not read the desktop clipboard".into());
    }
    String::from_utf8(bytes).map_err(|_| "desktop clipboard is not valid UTF-8".into())
}

#[cfg(test)]
mod tests {
    use super::MAX_CLIPBOARD_BYTES;

    #[test]
    fn clipboard_limit_is_bounded() {
        assert_eq!(MAX_CLIPBOARD_BYTES, 128 * 1024);
    }
}
