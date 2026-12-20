---
name: orbit-security
description: Use for security work on Orbit - threat modelling, auditing pairing, TLS and trust, remote input, file transfer, backups, updater and release pipeline, dependency review - and whenever a change handles untrusted input or sensitive data.
---

# Orbit security

Investigate; do not assume a feature is secure. Every finding needs a severity (critical, high, medium, low), a file and line, the attack scenario, and evidence (code read, command output, or a failing test). Findings without evidence are labelled hypotheses. Record in `.claude/orbit-team/REVIEW_REPORTS/`.

## Assets and attackers

Attacker position: another device on the same Wi-Fi (guest, compromised IoT, hostile network), a malicious app on the phone, a malicious file or filename, a tampered update. Assets: the ability to type and click on the PC, phone notifications and clipboard contents, files written to the PC, the signing key and release pipeline.

## Surfaces to audit

1. Pairing and trust: code derivation, who can start pairing, one pending request, timeouts, trust-store integrity (`orbit-net/src/{pairing,trust,tls,identity}.rs`, Android `link/{TrustStore,Identity,PairInvite}.kt`, `core/Pairing.kt`).
2. Network exposure: the TCP listener on 17160 before authentication completes; resource limits per unauthenticated peer.
3. Remote input: opt-in, allowlist, rate limit, subprocess argument handling (`orbitd/src/remote_input.rs`); Android `remote/OrbitRemoteControlService.kt` accessibility scope.
4. File transfer: filename sanitising, path traversal, destination folder, size and disk-full handling, integrity check (`orbitd/src/transfer.rs`).
5. Privacy: notification and clipboard content in logs, per-app filtering, quiet mode, what the backup contains (`link/BackupCrypto.kt`).
6. Update path: how the APK, AppImage and `.deb` updates are fetched and verified; use of `pkexec`; `SHA256SUMS` in the release; whether the checksum is checked by the updater (`update/*`, `desktop/ui/orbit-ui.py`).
7. Release pipeline: signing secrets handling, the apt repository's `[trusted=yes]` fallback when no GPG key is configured (`release.yml`), the unpinned `appimagetool` download in `desktop.yml` and `release.yml`.
8. Dependencies: `cargo audit` or `cargo deny` if available (do not claim a clean result if the tool is not installed or cannot reach the advisory database), Gradle dependency versions, GitHub Action versions.

These are audit targets, not findings.

## Prohibited

Reporting a vulnerability from pattern matching alone. Fixing in the audit; hand findings to the owner of the file. Adding telemetry. Weakening a check to pass a test.

## Good and bad

- Good (invented example of the format, not a real finding): "High: `transfer.rs:212` joins the peer-supplied name to the destination without rejecting `..`; reproduced with test X; fix: canonicalise and verify prefix."
- Bad: "Transfers may be insecure."
