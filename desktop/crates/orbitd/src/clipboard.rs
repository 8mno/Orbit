use std::process::Stdio;

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::process::Command;

use crate::session;

pub const MAX_CLIPBOARD_BYTES: usize = 128 * 1024;

/// Largest clipboard text that is synced when it travels as a raw payload.
pub const MAX_LARGE_TEXT_BYTES: usize = orbit_core::MAX_CLIPBOARD_PAYLOAD;

pub async fn write_text(text: &str) -> Result<(), String> {
    if text.len() > MAX_LARGE_TEXT_BYTES {
        return Err("clipboard text exceeds the 10 MiB limit".into());
    }
    if cfg!(windows) {
        return crate::powershell::run(
            crate::powershell::WRITE_CLIPBOARD_SCRIPT,
            &[],
            Some(text.as_bytes()),
            0,
        )
        .await
        .map(|_| ());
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
    if cfg!(windows) {
        let bytes = crate::powershell::run(
            crate::powershell::READ_CLIPBOARD_SCRIPT,
            &[],
            None,
            MAX_LARGE_TEXT_BYTES,
        )
        .await?;
        return String::from_utf8(bytes).map_err(|_| "desktop clipboard is not valid UTF-8".into());
    }
    let bytes = xclip_output(&["-selection", "clipboard", "-o"], MAX_LARGE_TEXT_BYTES)
        .await
        .map_err(|e| e.replace("picture", "text"))?;
    String::from_utf8(bytes).map_err(|_| "desktop clipboard is not valid UTF-8".into())
}

/// Largest picture that is synced; it has to fit in one payload.
pub const MAX_IMAGE_BYTES: usize = orbit_core::MAX_CLIPBOARD_PAYLOAD;

/// The MIME type of PNG and JPEG data, judged by its first bytes.
pub fn image_mime(bytes: &[u8]) -> Option<&'static str> {
    if bytes.starts_with(&[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A]) {
        Some("image/png")
    } else if bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
        Some("image/jpeg")
    } else {
        None
    }
}

pub async fn write_image(bytes: &[u8]) -> Result<(), String> {
    let mime = image_mime(bytes).ok_or("the picture is not a PNG or JPEG")?;
    if bytes.len() > MAX_IMAGE_BYTES {
        return Err("the picture is larger than 10 MiB".into());
    }
    if cfg!(windows) {
        use base64::Engine;
        let encoded = base64::engine::general_purpose::STANDARD.encode(bytes);
        return crate::powershell::run(
            crate::powershell::WRITE_IMAGE_SCRIPT,
            &[],
            Some(encoded.as_bytes()),
            0,
        )
        .await
        .map(|_| ());
    }
    let mut command = Command::new("xclip");
    command
        .args(["-selection", "clipboard", "-t", mime, "-i"])
        .stdin(Stdio::piped())
        .stdout(Stdio::null())
        .stderr(Stdio::null());
    session::prepare(&mut command);
    let mut child = command
        .spawn()
        .map_err(|e| format!("cannot start xclip: {e}"))?;
    let mut stdin = child.stdin.take().ok_or("xclip stdin unavailable")?;
    if let Err(error) = stdin.write_all(bytes).await {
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

async fn xclip_output(args: &[&str], limit: usize) -> Result<Vec<u8>, String> {
    let mut command = Command::new("xclip");
    command
        .args(args)
        .stdout(Stdio::piped())
        .stderr(Stdio::null());
    session::prepare(&mut command);
    let mut child = command
        .spawn()
        .map_err(|e| format!("cannot read desktop clipboard: {e}"))?;
    let stdout = child.stdout.take().ok_or("xclip stdout unavailable")?;
    let mut bytes = Vec::new();
    let read_result = stdout
        .take((limit + 1) as u64)
        .read_to_end(&mut bytes)
        .await;
    if let Err(error) = read_result {
        let _ = child.kill().await;
        let _ = child.wait().await;
        return Err(error.to_string());
    }
    if bytes.len() > limit {
        let _ = child.kill().await;
        let _ = child.wait().await;
        return Err("the desktop clipboard picture is larger than 10 MiB".into());
    }
    let status = child.wait().await.map_err(|e| e.to_string())?;
    if !status.success() {
        return Err("xclip could not read the desktop clipboard".into());
    }
    Ok(bytes)
}

/// The picture on the desktop clipboard, if it holds a PNG or a JPEG.
pub async fn read_image() -> Result<Vec<u8>, String> {
    if cfg!(windows) {
        use base64::Engine;
        let encoded = crate::powershell::run(
            crate::powershell::READ_IMAGE_SCRIPT,
            &[],
            None,
            MAX_IMAGE_BYTES / 3 * 4 + 16,
        )
        .await
        .map_err(|_| "the desktop clipboard does not hold a picture".to_string())?;
        let bytes = base64::engine::general_purpose::STANDARD
            .decode(&encoded)
            .map_err(|_| "the desktop clipboard picture could not be read".to_string())?;
        if bytes.len() > MAX_IMAGE_BYTES {
            return Err("the desktop clipboard picture is larger than 10 MiB".into());
        }
        return Ok(bytes);
    }
    let targets = xclip_output(&["-selection", "clipboard", "-t", "TARGETS", "-o"], 4096).await;
    let targets = String::from_utf8_lossy(&targets.unwrap_or_default()).into_owned();
    let mime = ["image/png", "image/jpeg"]
        .into_iter()
        .find(|mime| targets.lines().any(|line| line.trim() == *mime))
        .ok_or("the desktop clipboard does not hold a picture")?;
    xclip_output(
        &["-selection", "clipboard", "-t", mime, "-o"],
        MAX_IMAGE_BYTES,
    )
    .await
}

#[cfg(test)]
mod tests {
    use super::{image_mime, MAX_CLIPBOARD_BYTES};

    #[test]
    fn clipboard_limit_is_bounded() {
        assert_eq!(MAX_CLIPBOARD_BYTES, 128 * 1024);
    }

    #[test]
    fn only_png_and_jpeg_pictures_are_recognised() {
        assert_eq!(
            image_mime(&[0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 0]),
            Some("image/png")
        );
        assert_eq!(image_mime(&[0xFF, 0xD8, 0xFF, 0xE0]), Some("image/jpeg"));
        assert_eq!(image_mime(b"GIF89a"), None);
        assert_eq!(image_mime(&[]), None);
    }
}
