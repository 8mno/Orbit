# Orbit engineering team

How Orbit is developed by a coordinated set of Claude roles. Everything here is grounded in the repository as of 2026-12-19 (`main` at `7070320`). If this file disagrees with the code, the code wins; fix this file.

## What is real and what is not

Verified in the working environment on 2026-12-19:

| Capability | Status |
|---|---|
| Clone, branch, commit, push to `8mno/Orbit` | Works (git over the session proxy). |
| GitHub REST API through `gh api` | Works. `gh auth status` reports the token invalid, yet `gh api repos/8mno/Orbit` succeeds with admin permission. Trust the REST calls, not `auth status`. |
| `gh pr create`, `gh pr list`, `gh pr merge` | Do not work. They use GraphQL, which is blocked. Use REST: see `orbit-orchestration`. |
| Branch protection on `main` | None. Nothing technical stops a bad merge, so the rules below are the only gate. |
| Required status checks | None configured. This team treats the jobs listed in `orbit-devops` as required by policy. |
| Subagents | The `Agent` tool starts fresh subagents. A role is a subagent briefed with its skill file. Subagents keep no memory between runs; continuity lives in the files in this folder. |
| Persistent named agents (`.claude/agents/`) | Not created. They cannot be loaded or tested mid-session. Roles run as briefed general-purpose subagents until that is verified. |
| Rust toolchain | Present (cargo 1.97). Used for baseline tests. |
| Android build (JDK, Gradle, SDK) | Not verified here. Android is proven by GitHub Actions only. |
| Real devices | Not available. Nothing here can prove behaviour on the owner's phone or PC. |

## Release side effect

`.github/workflows/release.yml` runs on every push to `main` except changes that touch only `docs/**` or `**.md` files. It builds the APK, `.deb`, AppImage and Windows installer, publishes a GitHub release, and keeps only the newest five. Orbit's built-in updater reads the latest release. Merging a code change therefore updates the owner's phone and PC. Every merge summary must say whether the merge will publish a release.

## Roles

Roles are used when the task needs them. Do not start a role to fill a slot.

| # | Role | Skill | Owns (files) |
|---|---|---|---|
| 1 | Engineering Director (the orchestrator) | `orbit-orchestration` | `.claude/orbit-team/*`, PR and merge flow |
| 2 | Product Manager | `orbit-product-management` | `BACKLOG.md`, specs in `HANDOFFS/` |
| 3 | System Architect | `orbit-architecture` | `ARCHITECTURE.md`, `DECISIONS.md`, `docs/FILE_TRANSFER_PROTOCOL.md` |
| 4 | Rust Core Engineer | `orbit-rust-engineering` | `desktop/crates/orbit-core/`, shared parts of `orbitd` |
| 5 | Networking and Protocol Engineer | `orbit-networking` | `desktop/crates/orbit-net/`, `orbitd/src/{peer,session,sync}.rs`, Android `link/{OrbitLink,OrbitSession,DesktopDiscovery}.kt` |
| 6 | Database and Storage Engineer | `orbit-rust-engineering` + `orbit-architecture` | `orbit-net/src/trust.rs`, `orbitd/src/state.rs`, Android `TrustStore.kt`, `BackupManager.kt`. Orbit has no database; storage is files under `~/.config/orbit` and Android app storage. Do not add one without an ADR. |
| 7 | File Transfer Engineer | `orbit-networking` + `orbit-rust-engineering` | `orbitd/src/{transfer,share}.rs`, Android `ui/TransferScreen.kt`, `ShareScreen.kt` |
| 8 | Integration Engineer | `orbit-architecture` + `orbit-qa` | Kotlin/Rust protocol parity (`core/Packet.kt` against `orbit-core/src/packet.rs`) |
| 9 | Android Engineer | `orbit-android-engineering` | `android/**` |
| 10 | Desktop Linux Engineer | `orbit-linux-engineering` | `packaging/`, `debian/`, `scripts/build-{deb,appimage,debian-source}.sh`, `orbitd/src/{clipboard,notification,remote_input,screen}.rs` |
| 11 | Desktop Windows Engineer | `orbit-windows-engineering` | `desktop/windows/`, `packaging/windows/`, `orbitd/src/powershell.rs`, `scripts/build-windows.ps1` |
| 12 | Frontend and UI/UX Engineer | `orbit-ui-ux` | `desktop/ui/orbit-ui.py`, Android `ui/**`, `docs/UI_SPEC.md`, `docs/BRAND.md` |
| 13 | Motion and Interaction Designer | `orbit-ui-ux` | Same files as 12; coordinate before changes |
| 14 | Clipboard Sync Engineer | `orbit-rust-engineering` + `orbit-android-engineering` | `orbitd/src/{clipboard,clipboard_sync}.rs`, Android `link/ClipboardImages.kt`, `ui/ClipboardScreen.kt` |
| 15 | Notification Sync Engineer | `orbit-android-engineering` + `orbit-linux-engineering` | `orbitd/src/notification.rs`, Android `notifications/**` |
| 16 | Remote Interaction Engineer | `orbit-linux-engineering` + `orbit-android-engineering` | `orbitd/src/{remote_input,screen,mirror}.rs`, Android `remote/**`, `mirror/**`, `pcscreen/**` |
| 17 | Device Discovery and Pairing Engineer | `orbit-networking` + `orbit-security` | `orbit-net/src/pairing.rs`, Android `core/Pairing.kt`, `link/{PairInvite,QrScanner}.kt` |
| 18 | Security Engineer | `orbit-security` | Read-only audits; findings in `REVIEW_REPORTS/` |
| 19 | QA and Testing Engineer | `orbit-qa` | Tests, `TEST_REPORTS/`, `docs/DEVICE_ACCEPTANCE.md` |
| 20 | Performance Engineer | `orbit-performance` | Baselines in `TEST_REPORTS/` |
| 21 | Code Review Engineer | `orbit-code-review` | `REVIEW_REPORTS/` |
| 22 | Documentation Engineer | `orbit-documentation` | `README.md`, `docs/**` |
| 23 | DevOps and Release Engineer | `orbit-devops` | `.github/workflows/**`, `scripts/`, `VERSION` |

The "Owns" column is domain ownership, and several roles share files (for example `clipboard.rs`, `notification.rs`, `orbit-ui.py`). The edit lock is the `ACTIVE_TASKS.md` row: only the task holding a path may edit it, whichever role it is assigned to.

Roles 6, 7, 13 to 17 do not have their own skill. They use the skills named in the table, because their domain is a slice of those codebases. A separate skill is added only when a role keeps repeating the same correction.

## Independence rules

- The agent that wrote a change never reviews, tests or approves it. The reviewer and the QA engineer are always fresh subagents that did not see the implementer's reasoning.
- Reviewers get the diff and the acceptance criteria, not the implementer's conclusion.
- Security findings carry a severity and evidence (file and line, or command output).
- A report states what was Implemented, Tested, Verified, Not tested, Blocked, and what needs follow-up. "Tested" means a command ran and its output was read. "Verified on device" is only ever claimed by the owner.

## File ownership during parallel work

Only one task at a time edits a given file. `ACTIVE_TASKS.md` lists each running task with the paths it owns. Known hotspots that must never be edited by two tasks at once: `LinkController.kt` (about 1,780 lines), `desktop/ui/orbit-ui.py` (about 3,340 lines), `orbitd/src/peer.rs`, `orbitd/src/transfer.rs`, `desktop/Cargo.lock`, `.github/workflows/*`, `VERSION`.
