# Roadmap

Status as of 2026-12-19. Phases 1 and 2 of team setup are in progress; Phase 3 assessments have not run, so the technical roadmap below is a draft built only from what the repository already says. It is replaced by the unified roadmap once assessments are reviewed.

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
| 2026-12-19 | Team scaffolding | pending | pending |
