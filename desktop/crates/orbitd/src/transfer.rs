use std::path::{Path, PathBuf};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

use orbit_core::Packet;
use sha2::{Digest, Sha256};
use tokio::fs::{self, File, OpenOptions};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::sync::oneshot::error::TryRecvError;
use tokio::time::timeout;

use crate::state::State;

pub const CHUNK_SIZE: usize = 128 * 1024;
/// Linux allows 255 bytes per file name; leave room for a ` (n)` collision suffix.
const MAX_NAME_BYTES: usize = 200;
/// The Android side rejects offers whose name is longer than this many characters.
const MAX_NAME_CHARS: usize = 128;

pub struct IncomingTransfer {
    file: File,
    temporary_path: PathBuf,
    destination_path: PathBuf,
    expected_size: u64,
    received: u64,
    /// Digest announced in the offer; senders may instead send it with `complete`.
    expected_hash: Option<String>,
    hasher: Sha256,
    /// Partial files with a stable key survive a dropped connection so the sender can resume.
    resumable: bool,
}

impl IncomingTransfer {
    pub async fn create(
        transfer_id: &str,
        name: &str,
        size: u64,
        sha256: &str,
        file_key: &str,
    ) -> Result<Self, String> {
        validate_transfer_id(transfer_id)?;
        if !sha256.is_empty() && !is_sha256_hex(sha256) {
            return Err("invalid SHA-256 digest".into());
        }

        let home = std::env::var_os("HOME")
            .or_else(|| std::env::var_os("USERPROFILE"))
            .ok_or("HOME is not set")?;
        let directory = PathBuf::from(home).join("Downloads").join("Orbit");
        fs::create_dir_all(&directory)
            .await
            .map_err(|e| e.to_string())?;
        remove_stale_partials(&directory).await;
        Self::create_in(&directory, transfer_id, name, size, sha256, file_key).await
    }

    async fn create_in(
        directory: &Path,
        transfer_id: &str,
        name: &str,
        size: u64,
        sha256: &str,
        file_key: &str,
    ) -> Result<Self, String> {
        validate_transfer_id(transfer_id)?;
        if !sha256.is_empty() && !is_sha256_hex(sha256) {
            return Err("invalid SHA-256 digest".into());
        }
        let safe_name = sanitize_file_name(name)?;
        let destination_path = unique_destination(directory, &safe_name);
        let resumable = is_sha256_hex(file_key);
        let temporary_path = if resumable {
            directory.join(format!(".orbit-{}.part", file_key.to_ascii_lowercase()))
        } else {
            directory.join(format!(".{transfer_id}.part"))
        };

        let mut hasher = Sha256::new();
        let mut received = 0u64;
        let mut options = OpenOptions::new();
        if resumable {
            let existing = fs::metadata(&temporary_path)
                .await
                .map(|m| m.len())
                .unwrap_or(0);
            if existing > 0 && existing < size {
                // Feed the bytes already on disk into the digest so verification covers the whole file.
                let mut old = File::open(&temporary_path)
                    .await
                    .map_err(|e| e.to_string())?;
                let mut buffer = vec![0u8; CHUNK_SIZE];
                let mut remaining = existing;
                while remaining > 0 {
                    let want = buffer.len().min(remaining as usize);
                    let count = old
                        .read(&mut buffer[..want])
                        .await
                        .map_err(|e| e.to_string())?;
                    if count == 0 {
                        break;
                    }
                    hasher.update(&buffer[..count]);
                    remaining -= count as u64;
                }
                received = existing - remaining;
            }
            if received > 0 {
                options.append(true);
            } else {
                options.write(true).create(true).truncate(true);
            }
        } else {
            options.write(true).create_new(true);
        }
        let file = options
            .open(&temporary_path)
            .await
            .map_err(|e| e.to_string())?;

        Ok(Self {
            file,
            temporary_path,
            destination_path,
            expected_size: size,
            received,
            expected_hash: (!sha256.is_empty()).then(|| sha256.to_ascii_lowercase()),
            hasher,
            resumable,
        })
    }

    /// Bytes already stored; the sender continues from this offset.
    pub fn expected_size(&self) -> u64 {
        self.expected_size
    }

    pub fn received(&self) -> u64 {
        self.received
    }

    #[cfg(test)]
    pub async fn write_chunk(&mut self, offset: u64, encoded: &str) -> Result<(), String> {
        use base64::engine::general_purpose::STANDARD;
        use base64::Engine;
        let bytes = STANDARD
            .decode(encoded)
            .map_err(|_| "invalid base64 file chunk")?;
        self.write_bytes(offset, &bytes).await
    }

    pub async fn write_bytes(&mut self, offset: u64, bytes: &[u8]) -> Result<(), String> {
        if offset != self.received {
            return Err("file chunk is out of order".into());
        }
        if bytes.is_empty() || bytes.len() > CHUNK_SIZE {
            return Err("file chunk has an invalid size".into());
        }
        let next = self
            .received
            .checked_add(bytes.len() as u64)
            .ok_or("file size overflow")?;
        if next > self.expected_size {
            return Err("file transfer exceeds the announced size".into());
        }
        self.file
            .write_all(bytes)
            .await
            .map_err(|e| e.to_string())?;
        self.hasher.update(bytes);
        self.received = next;
        Ok(())
    }

    /// `claimed` is the digest the sender put in `complete`; it is used when the offer had none.
    pub async fn finish(mut self, claimed: Option<&str>) -> Result<PathBuf, String> {
        self.file.flush().await.map_err(|e| e.to_string())?;
        self.file.sync_all().await.map_err(|e| e.to_string())?;
        if self.received != self.expected_size {
            let _ = fs::remove_file(&self.temporary_path).await;
            return Err("received file size does not match the offer".into());
        }
        let hasher = std::mem::take(&mut self.hasher);
        let actual_hash = format!("{:x}", hasher.finalize());
        let expected = match (&self.expected_hash, claimed) {
            (Some(hash), _) => hash.clone(),
            (None, Some(hash)) if is_sha256_hex(hash) => hash.to_ascii_lowercase(),
            _ => {
                let _ = fs::remove_file(&self.temporary_path).await;
                return Err("the sender did not provide a SHA-256 digest".into());
            }
        };
        if actual_hash != expected {
            let _ = fs::remove_file(&self.temporary_path).await;
            return Err("file SHA-256 verification failed".into());
        }
        let destination = if self.destination_path.exists() {
            let directory = self
                .destination_path
                .parent()
                .ok_or("invalid destination path")?;
            let name = self
                .destination_path
                .file_name()
                .and_then(|v| v.to_str())
                .ok_or("invalid destination name")?;
            unique_destination(directory, name)
        } else {
            self.destination_path.clone()
        };
        fs::rename(&self.temporary_path, &destination)
            .await
            .map_err(|e| e.to_string())?;
        Ok(destination)
    }

    pub async fn cancel(self) {
        let _ = fs::remove_file(&self.temporary_path).await;
    }
}

impl Drop for IncomingTransfer {
    fn drop(&mut self) {
        if !self.resumable {
            let _ = std::fs::remove_file(&self.temporary_path);
        }
    }
}

/// Removes abandoned resumable partial files older than a week.
async fn remove_stale_partials(directory: &Path) {
    let Ok(mut entries) = fs::read_dir(directory).await else {
        return;
    };
    let week = Duration::from_secs(7 * 24 * 3600);
    while let Ok(Some(entry)) = entries.next_entry().await {
        let name = entry.file_name();
        let name = name.to_string_lossy();
        if !(name.starts_with(".orbit-") && name.ends_with(".part")) {
            continue;
        }
        let old = entry
            .metadata()
            .await
            .ok()
            .and_then(|m| m.modified().ok())
            .and_then(|t| t.elapsed().ok())
            .is_some_and(|age| age > week);
        if old {
            let _ = fs::remove_file(entry.path()).await;
        }
    }
}

pub fn is_sha256_hex(value: &str) -> bool {
    value.len() == 64 && value.bytes().all(|b| b.is_ascii_hexdigit())
}

pub async fn send_file(state: &State, device_id: &str, source: &Path) -> Result<(), String> {
    let metadata = fs::metadata(source).await.map_err(|e| e.to_string())?;
    if !metadata.is_file() {
        return Err("source is not a regular file".into());
    }
    let name = source
        .file_name()
        .and_then(|v| v.to_str())
        .ok_or("invalid source filename")?;
    let name = sanitize_file_name(name)?;
    let mut buffer = vec![0u8; CHUNK_SIZE];
    let transfer_id = format!(
        "{:x}-{:x}",
        SystemTime::now()
            .duration_since(UNIX_EPOCH)
            .unwrap_or_default()
            .as_nanos(),
        std::process::id()
    );
    let file_key = format!(
        "{:x}",
        Sha256::digest(format!("{}:{}", name, metadata.len()))
    );
    let decision = state.begin_outgoing_transfer(device_id.to_string(), transfer_id.clone());
    if let Err(error) = state
        .send_to_device(
            device_id,
            Packet::new(
                "orbit.file.offer",
                serde_json::json!({
                    "transferId": transfer_id,
                    "name": name,
                    "size": metadata.len(),
                    "fileKey": file_key,
                }),
            ),
        )
        .await
    {
        state.resolve_outgoing_transfer(&transfer_id, None);
        return Err(error);
    }

    let accepted = match timeout(Duration::from_secs(60), decision).await {
        Ok(Ok(accepted)) => accepted,
        Ok(Err(_)) => {
            state.resolve_outgoing_transfer(&transfer_id, None);
            return Err("device disconnected before approving the file".into());
        }
        Err(_) => {
            state.resolve_outgoing_transfer(&transfer_id, None);
            let _ = state
                .send_to_device(
                    device_id,
                    Packet::new(
                        "orbit.file.cancel",
                        serde_json::json!({ "transferId": transfer_id }),
                    ),
                )
                .await;
            return Err("file transfer approval timed out".into());
        }
    };
    let Some(resume_from) = accepted else {
        return Err("file transfer was rejected on the phone".into());
    };
    if resume_from > metadata.len() {
        return Err("the phone asked to resume past the end of the file".into());
    }

    let mut result = state.begin_outgoing_result(device_id.to_string(), transfer_id.clone());
    state.progress_start(
        &transfer_id,
        device_id,
        &name,
        "sending",
        resume_from,
        metadata.len(),
    );
    let transfer_result = async {
        let mut file = File::open(source).await.map_err(|e| e.to_string())?;
        let mut hasher = Sha256::new();
        let mut offset = 0u64;
        // Resuming: the phone already has the first `resume_from` bytes; they still count toward the digest.
        while offset < resume_from {
            let want = buffer.len().min((resume_from - offset) as usize);
            let count = file
                .read(&mut buffer[..want])
                .await
                .map_err(|e| e.to_string())?;
            if count == 0 {
                return Err("file is shorter than the phone's partial copy".to_string());
            }
            hasher.update(&buffer[..count]);
            offset += count as u64;
        }
        loop {
            // The phone answers `reject`/`cancel` by resolving the result channel; stop sending
            // the rest of a large file to a phone that has already given up.
            if !matches!(result.try_recv(), Err(TryRecvError::Empty)) {
                return Err("the phone cancelled the file transfer".to_string());
            }
            let count = file.read(&mut buffer).await.map_err(|e| e.to_string())?;
            if count == 0 {
                break;
            }
            hasher.update(&buffer[..count]);
            state
                .send_to_device(
                    device_id,
                    Packet::data(&transfer_id, offset, buffer[..count].to_vec()),
                )
                .await?;
            offset += count as u64;
            state.progress_update(&transfer_id, offset);
        }
        state
            .send_to_device(
                device_id,
                Packet::new(
                    "orbit.file.complete",
                    serde_json::json!({
                        "transferId": transfer_id,
                        "sha256": format!("{:x}", hasher.finalize()),
                    }),
                ),
            )
            .await?;
        Ok::<(), String>(())
    }
    .await;
    state.progress_end(&transfer_id);
    if let Err(error) = transfer_result {
        state.resolve_outgoing_result(&transfer_id, false);
        let _ = state
            .send_to_device(
                device_id,
                Packet::new(
                    "orbit.file.cancel",
                    serde_json::json!({
                        "transferId": transfer_id,
                    }),
                ),
            )
            .await;
        return Err(error);
    }
    let completed = match timeout(Duration::from_secs(30 * 60), &mut result).await {
        Ok(Ok(completed)) => completed,
        Ok(Err(_)) => {
            state.resolve_outgoing_result(&transfer_id, false);
            return Err("device disconnected before confirming the file".into());
        }
        Err(_) => {
            state.resolve_outgoing_result(&transfer_id, false);
            let _ = state
                .send_to_device(
                    device_id,
                    Packet::new(
                        "orbit.file.cancel",
                        serde_json::json!({ "transferId": transfer_id }),
                    ),
                )
                .await;
            return Err("file transfer completion timed out".into());
        }
    };
    state.resolve_outgoing_result(&transfer_id, false);
    if !completed {
        return Err("phone reported a failed file transfer".into());
    }
    Ok(())
}

fn validate_transfer_id(value: &str) -> Result<(), String> {
    if value.is_empty()
        || value.len() > 64
        || !value
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-')
    {
        return Err("invalid transfer ID".into());
    }
    Ok(())
}

fn sanitize_file_name(value: &str) -> Result<String, String> {
    let leaf = Path::new(value)
        .file_name()
        .and_then(|v| v.to_str())
        .ok_or("invalid filename")?;
    let cleaned: String = leaf
        .chars()
        .filter(|c| !c.is_control() && *c != '/' && *c != '\\' && *c != ':')
        .collect();
    let cleaned = cleaned.trim().trim_matches('.');
    if cleaned.is_empty() || cleaned == "." || cleaned == ".." {
        return Err("invalid filename".into());
    }
    Ok(limit_name(cleaned))
}

/// Shortens a file name to the filesystem's byte limit (non-ASCII names take several bytes per
/// character) and to the character limit the phone accepts, keeping a short extension.
fn limit_name(name: &str) -> String {
    if name.len() <= MAX_NAME_BYTES && name.chars().count() <= MAX_NAME_CHARS {
        return name.to_string();
    }
    let path = Path::new(name);
    let extension = path
        .extension()
        .and_then(|v| v.to_str())
        .filter(|extension| extension.len() <= 16);
    let stem = path.file_stem().and_then(|v| v.to_str()).unwrap_or(name);
    let suffix = extension.map(|e| format!(".{e}")).unwrap_or_default();
    let byte_budget = MAX_NAME_BYTES.saturating_sub(suffix.len());
    let char_budget = MAX_NAME_CHARS.saturating_sub(suffix.chars().count());
    let mut shortened = String::new();
    for (chars, c) in stem.chars().enumerate() {
        if chars >= char_budget || shortened.len() + c.len_utf8() > byte_budget {
            break;
        }
        shortened.push(c);
    }
    format!("{shortened}{suffix}")
}

fn unique_destination(directory: &Path, name: &str) -> PathBuf {
    let original = Path::new(name);
    let stem = original
        .file_stem()
        .and_then(|v| v.to_str())
        .unwrap_or("file");
    let extension = original.extension().and_then(|v| v.to_str());
    for index in 0..10_000u32 {
        let candidate = if index == 0 {
            directory.join(name)
        } else if let Some(extension) = extension {
            directory.join(format!("{stem} ({index}).{extension}"))
        } else {
            directory.join(format!("{stem} ({index})"))
        };
        if !candidate.exists() {
            return candidate;
        }
    }
    directory.join(format!("orbit-{}.bin", std::process::id()))
}

#[cfg(test)]
mod tests {
    use super::{sanitize_file_name, unique_destination, validate_transfer_id, IncomingTransfer};
    use base64::engine::general_purpose::STANDARD;
    use base64::Engine;
    use sha2::{Digest, Sha256};

    #[test]
    fn file_names_are_reduced_to_safe_leaf_names() {
        assert_eq!(sanitize_file_name("../report.txt").unwrap(), "report.txt");
        assert_eq!(sanitize_file_name("a\\\\b.txt").unwrap(), "ab.txt");
        assert!(sanitize_file_name("...").is_err());
        assert!(sanitize_file_name("").is_err());
    }

    #[test]
    fn long_non_ascii_names_fit_the_filesystem_limit() {
        let name = format!("{}.pdf", "\u{645}\u{644}\u{641}".repeat(100));
        let cleaned = sanitize_file_name(&name).unwrap();
        assert!(cleaned.len() <= 200);
        assert!(cleaned.chars().count() <= 128);
        assert!(cleaned.ends_with(".pdf"));
        let ascii = format!("{}.tar.gz", "a".repeat(400));
        let cleaned = sanitize_file_name(&ascii).unwrap();
        assert!(cleaned.len() <= 200);
        assert!(cleaned.ends_with(".gz"));
    }

    #[test]
    fn collision_suffix_stays_within_the_name_limit() {
        let directory =
            std::env::temp_dir().join(format!("orbit-name-test-{}", std::process::id()));
        std::fs::create_dir_all(&directory).unwrap();
        let name = sanitize_file_name(&format!("{}.txt", "b".repeat(300))).unwrap();
        std::fs::write(directory.join(&name), b"x").unwrap();
        let second = unique_destination(&directory, &name);
        assert!(second.file_name().unwrap().len() <= 255);
        assert_ne!(second, directory.join(&name));
        std::fs::remove_dir_all(&directory).unwrap();
    }

    #[test]
    fn transfer_ids_are_bounded_and_path_safe() {
        assert!(validate_transfer_id("a1-b2-c3").is_ok());
        assert!(validate_transfer_id("").is_err());
        assert!(validate_transfer_id("../bad").is_err());
        assert!(validate_transfer_id(&"a".repeat(65)).is_err());
    }

    #[tokio::test]
    async fn incoming_transfer_checks_offsets_and_sha256_before_commit() {
        let directory =
            std::env::temp_dir().join(format!("orbit-transfer-test-{}", std::process::id()));
        let _ = tokio::fs::remove_dir_all(&directory).await;
        tokio::fs::create_dir_all(&directory).await.unwrap();
        let bytes = b"Orbit transfer integrity test";
        let digest = format!("{:x}", Sha256::digest(bytes));
        let mut transfer = IncomingTransfer::create_in(
            &directory,
            "test-1",
            "../safe.txt",
            bytes.len() as u64,
            &digest,
            "",
        )
        .await
        .unwrap();

        assert!(transfer
            .write_chunk(1, &STANDARD.encode(bytes))
            .await
            .is_err());
        transfer
            .write_chunk(0, &STANDARD.encode(bytes))
            .await
            .unwrap();
        let destination = transfer.finish(None).await.unwrap();
        assert_eq!(destination.file_name().unwrap(), "safe.txt");
        assert_eq!(tokio::fs::read(&destination).await.unwrap(), bytes);
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn incoming_transfer_rejects_a_bad_digest() {
        let directory =
            std::env::temp_dir().join(format!("orbit-transfer-bad-hash-{}", std::process::id()));
        let _ = tokio::fs::remove_dir_all(&directory).await;
        tokio::fs::create_dir_all(&directory).await.unwrap();
        let bytes = b"not the expected digest";
        let mut transfer = IncomingTransfer::create_in(
            &directory,
            "test-2",
            "bad.txt",
            bytes.len() as u64,
            &"0".repeat(64),
            "",
        )
        .await
        .unwrap();
        transfer
            .write_chunk(0, &STANDARD.encode(bytes))
            .await
            .unwrap();
        assert!(transfer.finish(None).await.is_err());
        assert!(std::fs::read_dir(&directory).unwrap().next().is_none());
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn incoming_transfer_uses_the_digest_sent_with_complete() {
        let directory =
            std::env::temp_dir().join(format!("orbit-transfer-late-{}", std::process::id()));
        let _ = tokio::fs::remove_dir_all(&directory).await;
        tokio::fs::create_dir_all(&directory).await.unwrap();
        let bytes = b"digest arrives with complete";
        let digest = format!("{:x}", Sha256::digest(bytes));

        let mut good =
            IncomingTransfer::create_in(&directory, "late-1", "ok.bin", bytes.len() as u64, "", "")
                .await
                .unwrap();
        good.write_bytes(0, bytes).await.unwrap();
        assert!(good.finish(Some(&digest)).await.is_ok());

        let mut wrong =
            IncomingTransfer::create_in(&directory, "late-2", "no.bin", bytes.len() as u64, "", "")
                .await
                .unwrap();
        wrong.write_bytes(0, bytes).await.unwrap();
        assert!(wrong.finish(Some(&"0".repeat(64))).await.is_err());

        let mut missing = IncomingTransfer::create_in(
            &directory,
            "late-3",
            "none.bin",
            bytes.len() as u64,
            "",
            "",
        )
        .await
        .unwrap();
        missing.write_bytes(0, bytes).await.unwrap();
        assert!(missing.finish(None).await.is_err());
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    async fn fresh_dir(name: &str) -> std::path::PathBuf {
        let directory =
            std::env::temp_dir().join(format!("orbit-transfer-{name}-{}", std::process::id()));
        let _ = tokio::fs::remove_dir_all(&directory).await;
        tokio::fs::create_dir_all(&directory).await.unwrap();
        directory
    }

    fn names(directory: &std::path::Path) -> Vec<String> {
        let mut found: Vec<String> = std::fs::read_dir(directory)
            .unwrap()
            .map(|e| e.unwrap().file_name().to_string_lossy().into_owned())
            .collect();
        found.sort();
        found
    }

    #[tokio::test]
    async fn an_empty_file_transfers() {
        let directory = fresh_dir("empty").await;
        let digest = format!("{:x}", Sha256::digest(b""));
        let transfer =
            IncomingTransfer::create_in(&directory, "empty-1", "empty.txt", 0, &digest, "")
                .await
                .unwrap();
        let destination = transfer.finish(None).await.unwrap();
        assert_eq!(tokio::fs::read(&destination).await.unwrap(), b"");
        assert_eq!(names(&directory), vec!["empty.txt"]);
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn a_duplicate_name_gets_a_numbered_suffix() {
        let directory = fresh_dir("duplicate").await;
        let bytes = b"same name twice";
        let digest = format!("{:x}", Sha256::digest(bytes));
        for id in ["dup-1", "dup-2", "dup-3"] {
            let mut transfer = IncomingTransfer::create_in(
                &directory,
                id,
                "photo.jpg",
                bytes.len() as u64,
                &digest,
                "",
            )
            .await
            .unwrap();
            transfer.write_bytes(0, bytes).await.unwrap();
            transfer.finish(None).await.unwrap();
        }
        assert_eq!(
            names(&directory),
            vec!["photo (1).jpg", "photo (2).jpg", "photo.jpg"]
        );
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn a_short_transfer_is_rejected_and_leaves_nothing_behind() {
        let directory = fresh_dir("short").await;
        let mut transfer =
            IncomingTransfer::create_in(&directory, "short-1", "cut.bin", 100, &"0".repeat(64), "")
                .await
                .unwrap();
        transfer.write_bytes(0, &[7u8; 40]).await.unwrap();
        assert_eq!(transfer.received(), 40);
        assert!(transfer.finish(None).await.is_err());
        assert!(names(&directory).is_empty());
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn data_beyond_the_announced_size_is_refused() {
        let directory = fresh_dir("long").await;
        let mut transfer =
            IncomingTransfer::create_in(&directory, "long-1", "big.bin", 10, &"0".repeat(64), "")
                .await
                .unwrap();
        assert!(transfer.write_bytes(0, &[1u8; 11]).await.is_err());
        assert!(transfer.write_bytes(0, &[]).await.is_err());
        transfer.cancel().await;
        assert!(names(&directory).is_empty());
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn a_dropped_connection_discards_a_plain_partial_file() {
        let directory = fresh_dir("dropped").await;
        let mut transfer =
            IncomingTransfer::create_in(&directory, "drop-1", "half.bin", 100, &"0".repeat(64), "")
                .await
                .unwrap();
        transfer.write_bytes(0, &[3u8; 30]).await.unwrap();
        assert_eq!(names(&directory), vec![".drop-1.part"]);
        drop(transfer);
        assert!(names(&directory).is_empty());
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn a_resumable_partial_survives_and_the_whole_file_is_verified() {
        let directory = fresh_dir("resume").await;
        let bytes: Vec<u8> = (0..200u8).collect();
        let digest = format!("{:x}", Sha256::digest(&bytes));
        let key = "a".repeat(64);

        let mut first = IncomingTransfer::create_in(
            &directory,
            "resume-1",
            "data.bin",
            bytes.len() as u64,
            &digest,
            &key,
        )
        .await
        .unwrap();
        first.write_bytes(0, &bytes[..120]).await.unwrap();
        drop(first);
        assert_eq!(names(&directory), vec![format!(".orbit-{key}.part")]);

        let mut second = IncomingTransfer::create_in(
            &directory,
            "resume-2",
            "data.bin",
            bytes.len() as u64,
            &digest,
            &key,
        )
        .await
        .unwrap();
        assert_eq!(second.received(), 120);
        assert!(second.write_bytes(0, &bytes[..50]).await.is_err());
        second.write_bytes(120, &bytes[120..]).await.unwrap();
        let destination = second.finish(None).await.unwrap();
        assert_eq!(tokio::fs::read(&destination).await.unwrap(), bytes);
        assert_eq!(names(&directory), vec!["data.bin"]);
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }

    #[tokio::test]
    async fn resuming_with_corrupt_leftovers_fails_verification() {
        let directory = fresh_dir("corrupt").await;
        let bytes: Vec<u8> = (0..100u8).collect();
        let digest = format!("{:x}", Sha256::digest(&bytes));
        let key = "b".repeat(64);
        std::fs::write(directory.join(format!(".orbit-{key}.part")), [255u8; 40]).unwrap();

        let mut transfer = IncomingTransfer::create_in(
            &directory,
            "corrupt-1",
            "data.bin",
            bytes.len() as u64,
            &digest,
            &key,
        )
        .await
        .unwrap();
        assert_eq!(transfer.received(), 40);
        transfer.write_bytes(40, &bytes[40..]).await.unwrap();
        assert!(transfer.finish(None).await.is_err());
        assert!(names(&directory).is_empty());
        tokio::fs::remove_dir_all(&directory).await.unwrap();
    }
}
