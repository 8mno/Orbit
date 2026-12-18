use std::collections::{HashMap, VecDeque};
use std::error::Error;
use std::sync::Arc;
use std::time::{Duration, Instant};

use orbit_core::{DeviceStatus, Packet, PacketReader, PairedDevice, PROTOCOL_VERSION};
use orbit_net::tls;
use serde_json::json;
use tokio::io::{AsyncRead, AsyncReadExt, AsyncWrite, AsyncWriteExt};
use tokio::net::TcpStream;
use tokio::sync::mpsc;
use tokio::time::{interval, timeout, MissedTickBehavior};
use tokio_rustls::TlsAcceptor;

use crate::clipboard::{write_image, write_text, MAX_CLIPBOARD_BYTES};
use crate::state::State;
use crate::transfer::IncomingTransfer;

pub type BoxError = Box<dyn Error + Send + Sync>;

const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(10);
const UNPAIRED_IDLE_TIMEOUT: Duration = Duration::from_secs(30);
const PAIRING_TIMEOUT: Duration = Duration::from_secs(60);
/// A paired phone sends a heartbeat every 20 seconds and a status report every minute; a longer
/// silence means the connection is half-open (for example the phone left the Wi-Fi network).
const TRUSTED_IDLE_TIMEOUT: Duration = Duration::from_secs(90);
const HOUSEKEEPING_INTERVAL: Duration = Duration::from_secs(5);
const READ_BUFFER_SIZE: usize = 32 * 1024;

/// Serves one incoming connection: TLS handshake, identity exchange, pairing, then paired traffic.
pub async fn handle_peer(
    state: Arc<State>,
    acceptor: TlsAcceptor,
    tcp: TcpStream,
) -> Result<(), BoxError> {
    let mut stream = timeout(HANDSHAKE_TIMEOUT, acceptor.accept(tcp)).await??;
    let fingerprint = tls::peer_fingerprint(stream.get_ref().1.peer_certificates())
        .ok_or("peer sent no certificate")?;
    let result = serve(&state, &mut stream, &fingerprint).await;
    let _ = stream.shutdown().await;
    result
}

async fn serve<S>(state: &Arc<State>, stream: &mut S, fingerprint: &str) -> Result<(), BoxError>
where
    S: AsyncRead + AsyncWrite + Unpin,
{
    let mut trusted = state.is_trusted(fingerprint);
    let device_id = fingerprint[..32].to_string();
    let (outbound_tx, mut outbound_rx) = mpsc::channel(8);
    let _connection = ConnectionGuard {
        state: state.clone(),
        device_id: device_id.clone(),
        sender: outbound_tx.clone(),
    };
    if trusted {
        state.register_connection(device_id.clone(), outbound_tx.clone());
        state.log_activity(
            "connection",
            format!("Connected to {}", paired_name(state, &device_id)),
        );
        if state.features.popup_allowed("popupConnection") {
            tokio::spawn(crate::notification::notify_local(
                "Orbit connected".to_string(),
                format!("Linked to {}", paired_name(state, &device_id)),
            ));
        }
    }

    let identity = Packet::new(
        "orbit.identity",
        json!({
            "deviceId": state.identity.device_id(),
            "deviceName": state.device_name,
            "protocolVersion": PROTOCOL_VERSION,
            "paired": trusted,
        }),
    );
    send(stream, &identity).await?;
    if trusted {
        send_desktop_status(state, stream).await?;
        if let Some(photo) = crate::photo::own_packet() {
            send(stream, &photo).await?;
        }
    }

    let mut reader = PacketReader::new();
    let mut transfers: HashMap<String, IncomingTransfer> = HashMap::new();
    let mut remote_event_times: VecDeque<Instant> = VecDeque::new();
    let mut buf = vec![0u8; READ_BUFFER_SIZE];
    let mut last_activity = Instant::now();
    let mut housekeeping = interval(HOUSEKEEPING_INTERVAL);
    housekeeping.set_missed_tick_behavior(MissedTickBehavior::Delay);
    loop {
        let n = if trusted {
            tokio::select! {
                read = stream.read(&mut buf) => read?,
                outbound = outbound_rx.recv() => {
                    if let Some(packet) = outbound {
                        send(stream, &packet).await?;
                    }
                    continue;
                }
                _ = housekeeping.tick() => {
                    // `orbitctl unpair` removes the device from the trust store; end its session.
                    if !state.is_trusted(fingerprint) {
                        return Ok(());
                    }
                    if last_activity.elapsed() > TRUSTED_IDLE_TIMEOUT {
                        return Err("the device stopped responding".into());
                    }
                    continue;
                }
            }
        } else {
            timeout(UNPAIRED_IDLE_TIMEOUT, stream.read(&mut buf)).await??
        };
        if n == 0 {
            // Interrupted transfers keep their partial file so the sender can resume them.
            for id in transfers.keys() {
                state.progress_end(id);
            }
            transfers.clear();
            return Ok(());
        }
        last_activity = Instant::now();
        reader.push(&buf[..n]);
        while let Some(packet) = reader.next_packet()? {
            match packet.kind.as_str() {
                "orbit.pair" if packet.body["action"] == "request" => {
                    let name = sanitize_name(packet.body["deviceName"].as_str().unwrap_or(""));
                    let token = packet.body["token"].as_str().map(str::to_string);
                    if run_pairing(
                        state,
                        stream,
                        &mut reader,
                        fingerprint,
                        &name,
                        token.as_deref(),
                    )
                    .await?
                    {
                        trusted = true;
                        state.register_connection(device_id.clone(), outbound_tx.clone());
                        send_desktop_status(state, stream).await?;
                        if let Some(photo) = crate::photo::own_packet() {
                            send(stream, &photo).await?;
                        }
                    } else {
                        return Ok(());
                    }
                }
                "orbit.ping" if trusted => {
                    send(stream, &Packet::new("orbit.ping", packet.body)).await?;
                }
                "orbit.device.status" if trusted => {
                    if let Ok(status) = serde_json::from_value::<DeviceStatus>(packet.body) {
                        let valid = status.device_id == device_id
                            && status.device_name.len() <= 128
                            && status.platform.len() <= 32
                            && status.os_version.len() <= 256
                            && status.battery_percent.is_none_or(|value| value <= 100)
                            && match (status.storage_total_bytes, status.storage_free_bytes) {
                                (Some(total), Some(free)) => free <= total,
                                _ => true,
                            };
                        if valid {
                            if !status.device_name.trim().is_empty() {
                                let name = sanitize_name(&status.device_name);
                                let _ = state.rename_trusted(&device_id, &name);
                            }
                            state.update_device_status(status);
                        }
                    }
                }
                "orbit.clipboard.set" if trusted => {
                    let text = packet.body["text"].as_str().unwrap_or("");
                    let result = if !state.features.enabled("clipboardFromPhone") {
                        Err("Clipboard sync from the phone is turned off on this PC".to_string())
                    } else if text.len() <= MAX_CLIPBOARD_BYTES {
                        write_text(text).await
                    } else {
                        Err("clipboard text exceeds the 128 KiB limit".to_string())
                    };
                    match result {
                        Ok(()) => {
                            state.clipboard_sync().remember(text);
                            state.record_clipboard("received", text);
                            send(
                                stream,
                                &Packet::new("orbit.clipboard.result", json!({ "ok": true })),
                            )
                            .await?;
                        }
                        Err(error) => {
                            send(
                                stream,
                                &Packet::new(
                                    "orbit.clipboard.result",
                                    json!({ "ok": false, "reason": error }),
                                ),
                            )
                            .await?;
                        }
                    }
                }
                "orbit.clipboard.text" if trusted => {
                    let result = if !state.features.enabled("clipboardFromPhone") {
                        Err("Clipboard sync from the phone is turned off on this PC".to_string())
                    } else {
                        match std::str::from_utf8(&packet.payload) {
                            Ok(text) => write_text(text).await.map(|()| {
                                state.clipboard_sync().remember(text);
                                text.len()
                            }),
                            Err(_) => Err("the text is not valid UTF-8".to_string()),
                        }
                    };
                    match result {
                        Ok(length) => {
                            state.record_clipboard(
                                "received",
                                &format!("Long text ({} KB)", length.div_ceil(1024)),
                            );
                            send(
                                stream,
                                &Packet::new("orbit.clipboard.result", json!({ "ok": true })),
                            )
                            .await?;
                        }
                        Err(error) => {
                            send(
                                stream,
                                &Packet::new(
                                    "orbit.clipboard.result",
                                    json!({ "ok": false, "reason": error }),
                                ),
                            )
                            .await?;
                        }
                    }
                }
                "orbit.clipboard.image" if trusted => {
                    let result = if !state.features.enabled("clipboardFromPhone") {
                        Err("Clipboard sync from the phone is turned off on this PC".to_string())
                    } else {
                        write_image(&packet.payload).await
                    };
                    match result {
                        Ok(()) => {
                            state.record_clipboard(
                                "received",
                                &format!("Picture ({} KB)", packet.payload.len().div_ceil(1024)),
                            );
                            send(
                                stream,
                                &Packet::new("orbit.clipboard.result", json!({ "ok": true })),
                            )
                            .await?;
                        }
                        Err(error) => {
                            send(
                                stream,
                                &Packet::new(
                                    "orbit.clipboard.result",
                                    json!({ "ok": false, "reason": error }),
                                ),
                            )
                            .await?;
                        }
                    }
                }
                "orbit.share.text" if trusted => {
                    let text = packet.body["text"].as_str().unwrap_or("");
                    let response = match if state.features.enabled("textFromPhone") {
                        crate::share::receive(state, text).await
                    } else {
                        Err("Receiving text is turned off on this PC".to_string())
                    } {
                        Ok(()) => Packet::new("orbit.share.result", json!({ "ok": true })),
                        Err(error) => Packet::new(
                            "orbit.share.result",
                            json!({ "ok": false, "reason": error }),
                        ),
                    };
                    send(stream, &response).await?;
                }
                "orbit.notification.post" if trusted => {
                    let package_name = packet.body["packageName"].as_str().unwrap_or("");
                    let title = packet.body["title"].as_str().unwrap_or("");
                    let body = packet.body["text"].as_str().unwrap_or("");
                    if package_name.len() <= 256 && title.len() <= 512 && body.len() <= 8 * 1024 {
                        let reply_id = packet.body["replyId"]
                            .as_str()
                            .filter(|id| {
                                !id.is_empty()
                                    && id.len() <= 64
                                    && id.bytes().all(|b| {
                                        b.is_ascii_alphanumeric() || b == b'-' || b == b'_'
                                    })
                            })
                            .map(str::to_string);
                        state.record_notification_from(
                            &device_id,
                            package_name,
                            title,
                            body,
                            reply_id,
                        );
                    }
                    let result = if state.features.enabled("notificationsFromPhone") {
                        if state.features.popup_allowed("popupPhoneNotifications") {
                            crate::notification::show(package_name, title, body).await
                        } else {
                            Ok(())
                        }
                    } else {
                        Err("Phone notifications are turned off on this PC".to_string())
                    };
                    let response = match result {
                        Ok(()) => Packet::new("orbit.notification.result", json!({ "ok": true })),
                        Err(error) => Packet::new(
                            "orbit.notification.result",
                            json!({ "ok": false, "reason": error }),
                        ),
                    };
                    send(stream, &response).await?;
                }
                "orbit.screen.start" if trusted => {
                    let denied = if !state.remote_control_enabled() {
                        Some("Turn on \"Phone controls this computer\" in Orbit on the PC first")
                    } else if !state.features.enabled("screenForPhone") {
                        Some("Showing this screen on the phone is turned off in Orbit's settings on the PC")
                    } else {
                        None
                    };
                    let reply = match denied {
                        Some(message) => Some(message.to_string()),
                        None => match crate::screen::start(
                            state.clone(),
                            device_id.clone(),
                            crate::screen::Request::from_body(&packet.body),
                        )
                        .await
                        {
                            Ok(()) => {
                                tokio::spawn(crate::notification::notify_local(
                                    "Orbit".to_string(),
                                    "Your phone is viewing this screen. Turn off \"Phone controls this computer\" to stop it.".to_string(),
                                ));
                                None
                            }
                            Err(message) => Some(message),
                        },
                    };
                    if let Some(message) = reply {
                        send(
                            stream,
                            &Packet::new(
                                "orbit.screen.state",
                                json!({ "state": "denied", "message": message }),
                            ),
                        )
                        .await?;
                    }
                }
                "orbit.screen.stop" if trusted => {
                    state.screen.device_gone(&device_id);
                }
                "orbit.screen.keyframe" if trusted => {}
                "orbit.mirror.state" if trusted => {
                    state.mirror.set_state(&device_id, &packet.body);
                }
                "orbit.mirror.frame" if trusted => {
                    let action = state
                        .mirror
                        .frame(&device_id, &packet.body, &packet.payload);
                    if action == crate::mirror::FrameAction::RequestKeyframe {
                        send(stream, &Packet::new("orbit.mirror.keyframe", json!({}))).await?;
                    }
                }
                "orbit.find.state" if trusted => {
                    state.phone.set_ringing(
                        &device_id,
                        packet.body["ringing"].as_bool().unwrap_or(false),
                    );
                }
                "orbit.media.state" if trusted => {
                    state.phone.set_media(&device_id, &packet.body);
                }
                "orbit.device.photo" if trusted => {
                    if let Err(error) = crate::photo::save_peer(&device_id, &packet.body) {
                        eprintln!("orbitd: ignored photo from {device_id}: {error}");
                    }
                }
                "orbit.remote.input" if trusted => {
                    let response = if !state.remote_control_enabled() {
                        Packet::new(
                            "orbit.remote.result",
                            json!({ "ok": false, "reason": "Remote input is disabled on this desktop" }),
                        )
                    } else {
                        let now = Instant::now();
                        while remote_event_times
                            .front()
                            .is_some_and(|time| now.duration_since(*time) >= Duration::from_secs(1))
                        {
                            remote_event_times.pop_front();
                        }
                        if remote_event_times.len() >= 120 {
                            Packet::new(
                                "orbit.remote.result",
                                json!({ "ok": false, "reason": "Remote input rate limit exceeded" }),
                            )
                        } else {
                            remote_event_times.push_back(now);
                            let is_move = matches!(
                                packet.body["action"].as_str(),
                                Some(
                                    "move"
                                        | "moveto"
                                        | "down"
                                        | "up"
                                        | "downat"
                                        | "upat"
                                        | "clickat"
                                )
                            );
                            match crate::remote_input::execute(&packet.body).await {
                                // Pointer moves are fire-and-forget: a reply per move only adds traffic.
                                Ok(()) if is_move => continue,
                                Ok(()) => Packet::new("orbit.remote.result", json!({ "ok": true })),
                                Err(error) => Packet::new(
                                    "orbit.remote.result",
                                    json!({ "ok": false, "reason": error }),
                                ),
                            }
                        }
                    };
                    send(stream, &response).await?;
                }
                "orbit.file.offer" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    let name = packet.body["name"].as_str().unwrap_or("");
                    let size = packet.body["size"].as_u64();
                    let sha256 = packet.body["sha256"].as_str().unwrap_or("");
                    let file_key = packet.body["fileKey"].as_str().unwrap_or("");
                    let response = match size {
                        _ if !state.features.enabled("filesFromPhone") => {
                            Err("Receiving files is turned off on this PC".to_string())
                        }
                        _ if transfers.len() >= 2 => {
                            Err("too many active file transfers".to_string())
                        }
                        None => Err("missing file size".to_string()),
                        Some(size) => {
                            IncomingTransfer::create(transfer_id, name, size, sha256, file_key)
                                .await
                        }
                    };
                    match response {
                        Ok(transfer) => {
                            let resume_from = transfer.received();
                            state.progress_start(
                                transfer_id,
                                &device_id,
                                name,
                                "receiving",
                                resume_from,
                                transfer.expected_size(),
                            );
                            transfers.insert(transfer_id.to_string(), transfer);
                            send(
                                stream,
                                &Packet::new(
                                    "orbit.file.accept",
                                    json!({
                                        "transferId": transfer_id,
                                        "resumeFrom": resume_from,
                                    }),
                                ),
                            )
                            .await?;
                        }
                        Err(error) => {
                            send(
                                stream,
                                &Packet::new(
                                    "orbit.file.reject",
                                    json!({
                                        "transferId": transfer_id,
                                        "reason": error,
                                    }),
                                ),
                            )
                            .await?;
                        }
                    }
                }
                "orbit.file.data" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    let offset = packet.body["offset"].as_u64().unwrap_or(u64::MAX);
                    let result = match transfers.get_mut(transfer_id) {
                        Some(transfer) => {
                            let written = transfer.write_bytes(offset, &packet.payload).await;
                            state.progress_update(transfer_id, transfer.received());
                            written
                        }
                        None => Err("unknown file transfer".to_string()),
                    };
                    if let Err(error) = result {
                        state.progress_end(transfer_id);
                        if let Some(transfer) = transfers.remove(transfer_id) {
                            transfer.cancel().await;
                        }
                        send(
                            stream,
                            &Packet::new(
                                "orbit.file.reject",
                                json!({
                                    "transferId": transfer_id,
                                    "reason": error,
                                }),
                            ),
                        )
                        .await?;
                    }
                }
                "orbit.file.complete" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    let claimed = packet.body["sha256"].as_str();
                    state.progress_end(transfer_id);
                    let result = match transfers.remove(transfer_id) {
                        Some(transfer) => transfer.finish(claimed).await,
                        None => Err("unknown file transfer".to_string()),
                    };
                    match result {
                        Ok(path) => {
                            eprintln!(
                                "orbitd: received file from {}: {}",
                                device_id,
                                path.display()
                            );
                            state.log_activity(
                                "received",
                                format!(
                                    "Received {}",
                                    path.file_name().and_then(|v| v.to_str()).unwrap_or("file")
                                ),
                            );
                            if state.features.popup_allowed("popupFiles") {
                                tokio::spawn(crate::notification::notify_local(
                                    "File received".to_string(),
                                    format!(
                                        "{} saved in Downloads/Orbit",
                                        path.file_name().and_then(|v| v.to_str()).unwrap_or("file")
                                    ),
                                ));
                            }
                            send(stream, &Packet::new("orbit.file.result", json!({
                                "transferId": transfer_id,
                                "ok": true,
                                "name": path.file_name().and_then(|v| v.to_str()).unwrap_or("file"),
                            }))).await?;
                        }
                        Err(error) => {
                            send(
                                stream,
                                &Packet::new(
                                    "orbit.file.result",
                                    json!({
                                        "transferId": transfer_id,
                                        "ok": false,
                                        "reason": error,
                                    }),
                                ),
                            )
                            .await?;
                        }
                    }
                }
                "orbit.file.cancel" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    state.progress_end(transfer_id);
                    if let Some(transfer) = transfers.remove(transfer_id) {
                        transfer.cancel().await;
                    }
                    state.resolve_outgoing_result(transfer_id, false);
                }
                "orbit.file.accept" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    let resume_from = packet.body["resumeFrom"].as_u64().unwrap_or(0);
                    state.resolve_outgoing_transfer(transfer_id, Some(resume_from));
                }
                "orbit.file.reject" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    state.resolve_outgoing_transfer(transfer_id, None);
                    state.resolve_outgoing_result(transfer_id, false);
                }
                "orbit.file.result" if trusted => {
                    let transfer_id = packet.body["transferId"].as_str().unwrap_or("");
                    let success = packet.body["ok"].as_bool().unwrap_or(false);
                    state.resolve_outgoing_result(transfer_id, success);
                }
                _ => {}
            }
        }
    }
}

async fn send_desktop_status<S>(state: &State, stream: &mut S) -> Result<(), BoxError>
where
    S: AsyncWrite + Unpin,
{
    let status = crate::device_info::desktop_status(state);
    let packet = Packet::new("orbit.device.status", serde_json::to_value(status)?);
    send(stream, &packet).await
}

fn paired_name(state: &State, device_id: &str) -> String {
    state
        .status()
        .paired
        .iter()
        .find(|device| device.device_id == device_id)
        .map(|device| device.name.clone())
        .unwrap_or_else(|| "your phone".to_string())
}

struct ConnectionGuard {
    state: Arc<State>,
    device_id: String,
    sender: mpsc::Sender<Packet>,
}

impl Drop for ConnectionGuard {
    fn drop(&mut self) {
        if self
            .state
            .unregister_connection(&self.device_id, &self.sender)
        {
            self.state.cancel_transfers_for_device(&self.device_id);
            self.state.mirror.device_gone(&self.device_id);
            self.state.screen.device_gone(&self.device_id);
            self.state.phone.device_gone(&self.device_id);
            if self.state.is_trusted_device(&self.device_id) {
                self.state.log_activity(
                    "connection",
                    format!("{} disconnected", paired_name(&self.state, &self.device_id)),
                );
                if self.state.features.popup_allowed("popupConnection") {
                    tokio::spawn(crate::notification::notify_local(
                        "Orbit disconnected".to_string(),
                        format!(
                            "{} is no longer connected",
                            paired_name(&self.state, &self.device_id)
                        ),
                    ));
                }
            }
        }
    }
}

struct PendingGuard(Arc<State>);

impl Drop for PendingGuard {
    fn drop(&mut self) {
        self.0.end_pairing();
    }
}

/// Runs the pairing exchange after a `request`. Both the user on this device and the peer must
/// accept. Returns whether the peer is now trusted. Packets that arrive after the peer's answer
/// stay in `reader` for the caller.
async fn run_pairing<S>(
    state: &Arc<State>,
    stream: &mut S,
    reader: &mut PacketReader,
    fingerprint: &str,
    name: &str,
    token: Option<&str>,
) -> Result<bool, BoxError>
where
    S: AsyncRead + AsyncWrite + Unpin,
{
    let Ok((code, mut decision_rx)) = state.begin_pairing(fingerprint, name) else {
        send(stream, &pair_packet("reject")).await?;
        return Ok(false);
    };
    let _guard = PendingGuard(state.clone());
    // A phone that scanned this PC's QR code carries the one-time token, which stands in for the click.
    let invited = token.is_some_and(|token| state.use_invite(token));
    if invited {
        eprintln!("orbitd: {name} pairs with an invitation, code {code}");
        let _ = state.decide(true);
    } else {
        eprintln!("orbitd: pairing requested by {name}, code {code}; run `orbitctl accept` or `orbitctl reject`");
        tokio::spawn(crate::notification::notify_local(
            "Orbit pairing request".to_string(),
            format!("{name} wants to pair. Code {code}. Open Orbit to accept or reject."),
        ));
    }

    let deadline = tokio::time::sleep(PAIRING_TIMEOUT);
    tokio::pin!(deadline);
    let mut desktop: Option<bool> = None;
    let mut phone: Option<bool> = None;
    let mut buf = vec![0u8; READ_BUFFER_SIZE];

    loop {
        match (desktop, phone) {
            (Some(false), _) | (_, Some(false)) => {
                eprintln!("orbitd: pairing with {name} was rejected");
                return Ok(false);
            }
            (Some(true), Some(true)) => {
                state.add_trusted(PairedDevice {
                    device_id: fingerprint[..32].to_string(),
                    name: name.to_string(),
                    fingerprint: fingerprint.to_string(),
                })?;
                eprintln!("orbitd: paired with {name}");
                return Ok(true);
            }
            _ => {}
        }

        tokio::select! {
            decision = &mut decision_rx, if desktop.is_none() => {
                let accept = decision.unwrap_or(false);
                desktop = Some(accept);
                send(stream, &pair_packet(if accept { "accept" } else { "reject" })).await?;
            }
            read = stream.read(&mut buf) => {
                let n = read?;
                if n == 0 {
                    return Ok(false);
                }
                reader.push(&buf[..n]);
                while let Some(packet) = reader.next_packet()? {
                    if packet.kind != "orbit.pair" {
                        continue;
                    }
                    match packet.body["action"].as_str() {
                        Some("accept") => {
                            phone = Some(true);
                            break;
                        }
                        Some("reject") => {
                            phone = Some(false);
                            break;
                        }
                        _ => {}
                    }
                }
            }
            _ = &mut deadline => {
                eprintln!("orbitd: pairing with {name} timed out");
                return Ok(false);
            }
        }
    }
}

fn pair_packet(action: &str) -> Packet {
    Packet::new("orbit.pair", json!({ "action": action }))
}

async fn send<S>(stream: &mut S, packet: &Packet) -> Result<(), BoxError>
where
    S: AsyncWrite + Unpin,
{
    stream.write_all(&packet.encode()?).await?;
    stream.flush().await?;
    Ok(())
}

fn sanitize_name(raw: &str) -> String {
    let cleaned: String = raw.chars().filter(|c| !c.is_control()).take(64).collect();
    let trimmed = cleaned.trim();
    if trimmed.is_empty() {
        "unknown device".to_string()
    } else {
        trimmed.to_string()
    }
}
