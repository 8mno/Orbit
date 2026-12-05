# Orbit Link file transfer protocol

This document defines the file-transfer packet contract used by the Android and Linux desktop applications. All packets are carried inside the existing TLS 1.3 mutually authenticated session and are accepted only after the existing two-sided pairing trust check.

## Limits

- No maximum file size; only free disk space limits a transfer.
- Chunk payload: at most 128 KiB raw bytes.
- Chunks must arrive in strictly increasing offset order, starting at zero.
- The sender includes a SHA-256 digest in the offer.
- The receiver commits a file only after the final size and digest match.
- Desktop receive location: `~/Downloads/Orbit/`.
- Android receive destination: chosen by the user through the Storage Access Framework.
- Desktop-originated file offers require explicit approval on Android.
- Android-originated transfers are initiated by the user and saved by the desktop into the dedicated Orbit download directory.

## Packets

| Packet | Direction | Body fields | Purpose |
|---|---|---|---|
| `orbit.file.offer` | sender → receiver | `transferId`, `name`, `size`, `sha256` | Announce a transfer |
| `orbit.file.accept` | receiver → sender | `transferId` | User/receiver accepted |
| `orbit.file.reject` | receiver → sender | `transferId`, `reason` | Refused or invalid transfer |
| `orbit.file.chunk` | sender → receiver | `transferId`, `offset`, `data` | Base64-encoded chunk |
| `orbit.file.complete` | sender → receiver | `transferId` | All chunks sent |
| `orbit.file.result` | receiver → sender | `transferId`, `ok`, optional `reason` | Final integrity result |
| `orbit.file.cancel` | either direction | `transferId` | Abort transfer |

## Receiver rules

1. Validate transfer ID, filename, size, digest, and active-transfer count before creating a temporary file.
2. Never use a sender-provided path. Treat `name` as a display filename only.
3. Reject out-of-order chunks, malformed base64, empty chunks, oversized chunks, and data exceeding the announced size.
4. Write to a temporary file, update SHA-256 while streaming, flush and sync, then rename to a collision-safe destination only after exact size and digest verification.
5. Delete incomplete temporary files on cancellation or connection loss.
6. Return `orbit.file.result` only after the verified file has been committed.

## Desktop CLI

Send a file to a connected paired Android device:

```bash
orbitctl status
orbitctl send-file <device-id> "/path/to/file with spaces.zip"
```

The phone displays an incoming-file prompt and the user chooses the save destination. The command waits for the phone's final integrity result.

## Verification still required

- Test both directions on the physical Android 15 phone and Linux Mint desktop.
- Test zero-byte, small, multi-chunk, large, duplicate-name, and interrupted transfers.
- Verify cancellation, insufficient storage, SAF provider failures, and Wi-Fi loss.
- Confirm that a rejected transfer leaves no partial file.
