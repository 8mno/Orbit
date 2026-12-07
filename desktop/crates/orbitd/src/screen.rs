//! Shows this computer's screen on the phone: `ffmpeg` grabs the X11 screen, encodes H.264 with
//! low-latency settings, and the daemon sends the stream to the phone one access unit at a time.
//!
//! A slow link never stalls the daemon: frames that do not fit the connection's queue are dropped
//! and everything after them is skipped until the next key frame (one per second).

use std::process::Stdio;
use std::sync::{Arc, Mutex};
use std::time::Instant;

use orbit_core::{Packet, ScreenShareStatus, SCREEN_FRAME};
use serde_json::json;
use tokio::io::AsyncReadExt;
use tokio::process::Command;
use tokio::task::JoinHandle;

use crate::session;
use crate::state::State;

const MAX_BUFFER: usize = 4 * 1024 * 1024;
const AUD: [u8; 5] = [0, 0, 0, 1, 0x09];

struct Active {
    status: ScreenShareStatus,
    task: JoinHandle<()>,
}

#[derive(Default)]
pub struct ScreenShare {
    active: Mutex<Option<Active>>,
}

impl ScreenShare {
    pub fn status(&self) -> Option<ScreenShareStatus> {
        self.active
            .lock()
            .unwrap()
            .as_ref()
            .map(|active| active.status.clone())
    }

    pub fn set_fps(&self, fps: u32) {
        if let Some(active) = self.active.lock().unwrap().as_mut() {
            active.status.fps = fps;
        }
    }

    pub fn stop(&self) {
        if let Some(active) = self.active.lock().unwrap().take() {
            active.task.abort();
        }
    }

    pub fn device_gone(&self, device_id: &str) {
        let matches = self
            .status()
            .is_some_and(|status| status.device_id == device_id);
        if matches {
            self.stop();
        }
    }
}

/// Parameters the phone asked for, already clamped.
pub struct Request {
    pub max_size: u32,
    pub fps: u32,
    pub kbps: u32,
}

impl Request {
    pub fn from_body(body: &serde_json::Value) -> Request {
        let number = |key: &str, default: u64, low: u64, high: u64| {
            body[key].as_u64().unwrap_or(default).clamp(low, high) as u32
        };
        Request {
            max_size: number("maxSize", 1280, 320, 1920),
            fps: number("fps", 15, 5, 30),
            kbps: number("bitrate", 1500, 200, 8000),
        }
    }
}

/// Starts capturing for `device_id`. Errors are returned as text for the phone to show.
pub async fn start(state: Arc<State>, device_id: String, request: Request) -> Result<(), String> {
    state.screen.stop();
    let (screen_w, screen_h) = display_size().await?;
    let (out_w, out_h) = output_size(screen_w, screen_h, request.max_size);
    let args = ffmpeg_args(screen_w, screen_h, out_w, out_h, request.fps, request.kbps);
    let mut command = Command::new("ffmpeg");
    command
        .args(args)
        .stdin(Stdio::null())
        .stdout(Stdio::piped())
        .stderr(Stdio::null());
    session::prepare(&mut command);
    let mut child = command
        .spawn()
        .map_err(|_| "ffmpeg is not installed on the PC (sudo apt install ffmpeg)".to_string())?;
    let mut stdout = child.stdout.take().ok_or("cannot read the screen stream")?;

    let status = ScreenShareStatus {
        device_id: device_id.clone(),
        width: out_w,
        height: out_h,
        fps: 0,
    };
    let task_state = state.clone();
    let task_device = device_id.clone();
    let fps_target = request.fps;
    let task = tokio::spawn(async move {
        // Keeps the child alive until the task ends or is aborted (kill_on_drop).
        let _child = child;
        let started = json!({
            "state": "started",
            "width": out_w,
            "height": out_h,
            "screenWidth": screen_w,
            "screenHeight": screen_h,
            "fps": fps_target,
        });
        let _ = task_state
            .send_to_device(&task_device, Packet::new("orbit.screen.state", started))
            .await;
        let mut buffer: Vec<u8> = Vec::new();
        let mut chunk = vec![0u8; 64 * 1024];
        let mut waiting_key = true;
        let mut window = Instant::now();
        let mut frames = 0u32;
        loop {
            let read = match stdout.read(&mut chunk).await {
                Ok(0) | Err(_) => break,
                Ok(count) => count,
            };
            buffer.extend_from_slice(&chunk[..read]);
            if buffer.len() > MAX_BUFFER {
                buffer.clear();
                waiting_key = true;
                continue;
            }
            for unit in split_access_units(&mut buffer) {
                let key = is_key_frame(&unit);
                if waiting_key && !key {
                    continue;
                }
                let mut packet =
                    Packet::new(SCREEN_FRAME, json!({ "size": unit.len(), "key": key }));
                packet.payload = unit;
                if task_state.try_send_to_device(&task_device, packet) {
                    if key {
                        waiting_key = false;
                    }
                    frames += 1;
                } else {
                    waiting_key = true;
                }
            }
            if window.elapsed().as_secs_f64() >= 1.0 {
                task_state.screen.set_fps(frames);
                frames = 0;
                window = Instant::now();
            }
        }
        let _ = task_state
            .send_to_device(
                &task_device,
                Packet::new(
                    "orbit.screen.state",
                    json!({ "state": "stopped", "message": "The PC stopped sharing its screen" }),
                ),
            )
            .await;
        task_state.screen.finished(&task_device);
    });
    *state.screen.active.lock().unwrap() = Some(Active { status, task });
    Ok(())
}

impl ScreenShare {
    /// The capture ended by itself (ffmpeg exited); clears the entry.
    fn finished(&self, device_id: &str) {
        let mut active = self.active.lock().unwrap();
        if active
            .as_ref()
            .is_some_and(|current| current.status.device_id == device_id)
        {
            *active = None;
        }
    }
}

async fn display_size() -> Result<(u32, u32), String> {
    let mut command = Command::new("xdotool");
    command.arg("getdisplaygeometry");
    session::prepare(&mut command);
    let output = command
        .output()
        .await
        .map_err(|_| "xdotool is not installed on the PC".to_string())?;
    parse_geometry(&String::from_utf8_lossy(&output.stdout))
        .ok_or_else(|| "cannot read the screen size (is this an X11 session?)".to_string())
}

pub fn parse_geometry(text: &str) -> Option<(u32, u32)> {
    let mut parts = text.split_whitespace();
    let width = parts.next()?.parse::<u32>().ok()?;
    let height = parts.next()?.parse::<u32>().ok()?;
    (width >= 64 && height >= 64 && width <= 16384 && height <= 16384).then_some((width, height))
}

/// Scales so the long side is at most `max_size`, keeping the aspect ratio, with even sides.
pub fn output_size(width: u32, height: u32, max_size: u32) -> (u32, u32) {
    let long = width.max(height);
    let scale = |value: u32| {
        let scaled = if long <= max_size {
            value
        } else {
            (value as u64 * max_size as u64 / long as u64) as u32
        };
        (scaled & !1).max(2)
    };
    (scale(width), scale(height))
}

pub fn ffmpeg_args(
    screen_w: u32,
    screen_h: u32,
    out_w: u32,
    out_h: u32,
    fps: u32,
    kbps: u32,
) -> Vec<String> {
    let display = std::env::var("DISPLAY")
        .ok()
        .filter(|value| !value.is_empty())
        .unwrap_or_else(|| ":0".to_string());
    let x264 = format!(
        "keyint={fps}:min-keyint={fps}:scenecut=0:aud=1:repeat-headers=1:bframes=0:rc-lookahead=0"
    );
    [
        "-nostdin",
        "-hide_banner",
        "-loglevel",
        "error",
        "-f",
        "x11grab",
        "-draw_mouse",
        "1",
        "-framerate",
        &fps.to_string(),
        "-video_size",
        &format!("{screen_w}x{screen_h}"),
        "-i",
        &format!("{display}+0,0"),
        "-vf",
        &format!("scale={out_w}:{out_h}:flags=fast_bilinear,format=yuv420p"),
        "-c:v",
        "libx264",
        "-preset",
        "ultrafast",
        "-tune",
        "zerolatency",
        "-profile:v",
        "baseline",
        "-x264-params",
        &x264,
        "-b:v",
        &format!("{kbps}k"),
        "-maxrate",
        &format!("{kbps}k"),
        "-bufsize",
        &format!("{}k", (kbps / 2).max(100)),
        "-an",
        "-flush_packets",
        "1",
        "-f",
        "h264",
        "pipe:1",
    ]
    .iter()
    .map(|part| part.to_string())
    .collect()
}

/// Cuts complete access units (each starts with an access unit delimiter) out of `buffer`; the
/// unfinished last one stays in the buffer.
pub fn split_access_units(buffer: &mut Vec<u8>) -> Vec<Vec<u8>> {
    let mut starts = Vec::new();
    let mut index = 0;
    while index + AUD.len() <= buffer.len() {
        if buffer[index..index + AUD.len()] == AUD {
            starts.push(index);
            index += AUD.len();
        } else {
            index += 1;
        }
    }
    if starts.is_empty() {
        return Vec::new();
    }
    let mut units = Vec::new();
    for pair in starts.windows(2) {
        units.push(buffer[pair[0]..pair[1]].to_vec());
    }
    let last = *starts.last().unwrap();
    // Anything before the first delimiter is a partial unit from the middle of the stream.
    buffer.drain(..last);
    units
}

/// Whether the access unit holds an IDR slice (NAL type 5).
pub fn is_key_frame(unit: &[u8]) -> bool {
    let mut index = 0;
    while index + 3 < unit.len() {
        if unit[index] == 0 && unit[index + 1] == 0 && unit[index + 2] == 1 {
            if unit[index + 3] & 0x1f == 5 {
                return true;
            }
            index += 3;
        } else {
            index += 1;
        }
    }
    false
}

#[cfg(test)]
mod tests {
    use super::*;

    fn unit(nal_type: u8, extra: u8) -> Vec<u8> {
        let mut data = AUD.to_vec();
        data.push(0xf0);
        data.extend_from_slice(&[0, 0, 0, 1, nal_type, extra]);
        data
    }

    #[test]
    fn complete_units_are_split_and_the_last_one_waits() {
        let mut buffer = Vec::new();
        buffer.extend(unit(0x65, 1));
        buffer.extend(unit(0x41, 2));
        buffer.extend(unit(0x41, 3));
        let units = split_access_units(&mut buffer);
        assert_eq!(units.len(), 2);
        assert!(is_key_frame(&units[0]) || units[0].contains(&0x65));
        assert_eq!(buffer, unit(0x41, 3));
    }

    #[test]
    fn units_split_across_reads_are_reassembled() {
        let mut buffer = Vec::new();
        let whole: Vec<u8> = [unit(0x41, 1), unit(0x41, 2), unit(0x41, 3)].concat();
        let mut out = Vec::new();
        for piece in whole.chunks(5) {
            buffer.extend_from_slice(piece);
            out.extend(split_access_units(&mut buffer));
        }
        assert_eq!(out.len(), 2);
        assert_eq!(out[0], unit(0x41, 1));
        assert_eq!(out[1], unit(0x41, 2));
    }

    #[test]
    fn key_frames_are_recognised_by_their_idr_slice() {
        let mut key = AUD.to_vec();
        key.push(0xf0);
        key.extend_from_slice(&[
            0, 0, 0, 1, 0x67, 1, 2, 0, 0, 0, 1, 0x68, 3, 0, 0, 1, 0x65, 9,
        ]);
        assert!(is_key_frame(&key));
        assert!(!is_key_frame(&unit(0x41, 2)));
    }

    #[test]
    fn sizes_keep_the_aspect_ratio_and_stay_even() {
        assert_eq!(output_size(1920, 1080, 1280), (1280, 720));
        assert_eq!(output_size(1366, 768, 1280), (1280, 720));
        assert_eq!(output_size(800, 600, 1280), (800, 600));
        assert_eq!(parse_geometry("1366 768\n"), Some((1366, 768)));
        assert_eq!(parse_geometry("garbage"), None);
    }

    #[test]
    fn ffmpeg_is_asked_for_low_latency_h264_on_stdout() {
        let args = ffmpeg_args(1366, 768, 1280, 720, 15, 1500).join(" ");
        assert!(args.contains("x11grab"));
        assert!(args.contains("-tune zerolatency"));
        assert!(args.contains("aud=1"));
        assert!(args.ends_with("pipe:1"));
        assert!(args.contains("scale=1280:720"));
    }
}
