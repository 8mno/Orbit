# Backlog

Priority: P0 broken or unsafe, P1 high impact, P2 useful, P3 later. Source says where the item came from. Items from assessments are added with evidence after Phase 3.

| ID | Item | Priority | Source | Notes |
|---|---|---|---|---|
| BL-001 | Owner records results in `docs/DEVICE_ACCEPTANCE.md` (HiOS background survival, TLS interop, orbitd idle RAM and CPU on the Core 2, mirroring) | P0 | `docs/CHATGPT_HANDOFF.md`, current status | Only the owner can do this. Blocks claims of "working". |
| BL-002 | Cross-language packet tests: fixed JSON packet bytes parsed by both `PacketReader` implementations, same expected fields | P2 | Architecture review; narrowed 2026-12-28 | Pairing-code equality is already covered by a shared vector (see `INTEGRATION_STATUS.md`). Only packet bytes remain. |
| BL-003 | Split `LinkController.kt` (about 1,780 lines) by feature, behaviour-preserving | P2 | `docs/CHATGPT_HANDOFF.md` | Needs characterisation tests first. Single-owner file. |
| BL-004 | Split `desktop/ui/orbit-ui.py` (about 3,340 lines) | P2 | `docs/CHATGPT_HANDOFF.md` | Same rule. Smoke tests exist in `desktop.yml`. |
| BL-005 | Make Android lint blocking after the first report is reviewed | P2 | `.github/workflows/android.yml` comment | Review the uploaded `orbit-android-lint-report` artifact. |
| BL-006 | Reconcile `docs/CHATGPT_HANDOFF.md` with code (for example `minSdk` 29 versus 24) | P2 | Found this session | Documentation Engineer. |
| BL-007 | Decide whether the Windows CI jobs become blocking | P3 | `desktop.yml` comments | Needs a stable Windows build first. |
