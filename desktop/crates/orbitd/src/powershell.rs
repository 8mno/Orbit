//! Windows helpers: the clipboard and desktop notifications go through PowerShell, which ships with
//! every supported Windows version. The scripts take their data from stdin or environment
//! variables, never from the script text, so clipboard or notification content cannot be run as code.

use std::process::Stdio;
use std::time::Duration;

use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::process::Command;
use tokio::time::timeout;

use crate::session;

const SCRIPT_TIMEOUT: Duration = Duration::from_secs(15);

pub const READ_CLIPBOARD_SCRIPT: &str =
    "[Console]::OutputEncoding = [System.Text.UTF8Encoding]::new($false); \
$t = Get-Clipboard -Raw; if ($null -ne $t) { [Console]::Out.Write($t) }";

pub const WRITE_CLIPBOARD_SCRIPT: &str =
    "[Console]::InputEncoding = [System.Text.UTF8Encoding]::new($false); \
$t = [Console]::In.ReadToEnd(); Set-Clipboard -Value $t";

/// Prints the clipboard picture as base64 PNG, or exits with an error when there is none.
pub const READ_IMAGE_SCRIPT: &str = "Add-Type -AssemblyName System.Windows.Forms; Add-Type -AssemblyName System.Drawing; \
$img = [System.Windows.Forms.Clipboard]::GetImage(); if ($null -eq $img) { exit 3 }; \
$ms = New-Object System.IO.MemoryStream; $img.Save($ms, [System.Drawing.Imaging.ImageFormat]::Png); \
[Console]::Out.Write([Convert]::ToBase64String($ms.ToArray()))";

/// Puts a picture, sent as base64 on stdin, on the clipboard.
pub const WRITE_IMAGE_SCRIPT: &str =
    "Add-Type -AssemblyName System.Windows.Forms; Add-Type -AssemblyName System.Drawing; \
$bytes = [Convert]::FromBase64String([Console]::In.ReadToEnd().Trim()); \
$ms = New-Object System.IO.MemoryStream(, $bytes); \
[System.Windows.Forms.Clipboard]::SetImage([System.Drawing.Image]::FromStream($ms))";

pub const TOAST_SCRIPT: &str = "$ErrorActionPreference = 'Stop'; \
[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null; \
$xml = [Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02); \
$text = $xml.GetElementsByTagName('text'); \
$text.Item(0).AppendChild($xml.CreateTextNode($env:ORBIT_TITLE)) | Out-Null; \
$text.Item(1).AppendChild($xml.CreateTextNode($env:ORBIT_BODY)) | Out-Null; \
$toast = [Windows.UI.Notifications.ToastNotification]::new($xml); \
[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\\WindowsPowerShell\\v1.0\\powershell.exe').Show($toast)";

/// Runs a script, feeding it `input` on stdin, and returns what it printed (at most `limit` bytes).
pub async fn run(
    script: &str,
    envs: &[(&str, &str)],
    input: Option<&[u8]>,
    limit: usize,
) -> Result<Vec<u8>, String> {
    let mut command = Command::new("powershell.exe");
    command
        .args([
            "-NoProfile",
            "-NonInteractive",
            "-STA",
            "-ExecutionPolicy",
            "Bypass",
            "-Command",
            script,
        ])
        .envs(envs.iter().copied())
        .stdin(if input.is_some() {
            Stdio::piped()
        } else {
            Stdio::null()
        })
        .stdout(Stdio::piped())
        .stderr(Stdio::null());
    session::prepare(&mut command);
    let mut child = command
        .spawn()
        .map_err(|e| format!("cannot start PowerShell: {e}"))?;
    if let Some(bytes) = input {
        let mut stdin = child.stdin.take().ok_or("PowerShell stdin unavailable")?;
        stdin.write_all(bytes).await.map_err(|e| e.to_string())?;
        drop(stdin);
    }
    let mut stdout = child.stdout.take().ok_or("PowerShell stdout unavailable")?;
    let work = async {
        let mut bytes = Vec::new();
        (&mut stdout)
            .take((limit + 1) as u64)
            .read_to_end(&mut bytes)
            .await
            .map_err(|e| e.to_string())?;
        if bytes.len() > limit {
            return Err("PowerShell printed more than expected".to_string());
        }
        let status = child.wait().await.map_err(|e| e.to_string())?;
        if status.success() {
            Ok(bytes)
        } else {
            Err("PowerShell could not finish the request".to_string())
        }
    };
    match timeout(SCRIPT_TIMEOUT, work).await {
        Ok(result) => result,
        Err(_) => Err("PowerShell timed out".into()),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn scripts_read_their_data_from_outside_the_script_text() {
        assert!(WRITE_CLIPBOARD_SCRIPT.contains("[Console]::In"));
        assert!(TOAST_SCRIPT.contains("$env:ORBIT_TITLE"));
        assert!(TOAST_SCRIPT.contains("$env:ORBIT_BODY"));
        assert!(!READ_CLIPBOARD_SCRIPT.contains('\n'));
    }
}
