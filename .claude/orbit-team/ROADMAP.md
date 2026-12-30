# Roadmap

Status as of 2026-12-30. Team setup (phases 1 and 2) is done and merged. Phase 3 is partly done: the Rust baseline and a protocol-parity spot check are recorded; the independent security, architecture and product/UX assessments could not run because of the usage limit (B-005). The technical roadmap below is therefore still a draft built from what the repository says, plus those two verified checks.

## Product state (from `README.md` and `docs/CHATGPT_HANDOFF.md`)

Shipped on `main`: file transfer, text and links, clipboard (text and images), notification mirroring, remote input, screen viewing, find my phone, pairing from either device, backup and restore, in-app update notices. Platforms: Linux (.deb, AppImage, Debian source package), Windows (not CI-blocking), Android APK.

Not verified on the owner's hardware: everything in `docs/DEVICE_ACCEPTANCE.md`. The handoff says to record pass/fail there before adding more features.

## Direction

1. **Make what exists provably reliable.** Device acceptance, protocol parity tests across Rust and Kotlin, security review of pairing and remote control.
2. **Pay down the two structural hotspots** (`LinkController.kt`, `orbit-ui.py`) in small, behaviour-preserving steps with tests first.
3. **Only then add features**, chosen by the Product Manager against real user problems.

## History

| Date | Item | PR | Verified |
|---|---|---|---|
| 2026-12-20 | Team scaffolding (T-001) | #52 (squash 70dac67) | Independent review and re-review of the fix commit both approved (see `REVIEW_REPORTS/2026-12-19-T-001-code-review.md`); no CI applicable; no release triggered (verified: no Release run for the merge commit) |
