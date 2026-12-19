---
name: orbit-architecture
description: Use when a change touches Orbit's protocol, trust model, storage layout, module boundaries or dependencies, when two roles disagree on a design, or when writing an architecture decision record. Also for Rust/Kotlin protocol parity and integration questions.
---

# Orbit architecture

Read `.claude/orbit-team/ARCHITECTURE.md` and `DECISIONS.md` first. The code is the source of truth; `docs/CHATGPT_HANDOFF.md` is a dated log and is partly stale.

## Responsibilities

Approve or reject proposals before implementation. Protect module boundaries: `orbit-core` (framing, control socket, paths), `orbit-net` (identity, TLS, pairing, trust), `orbitd` (daemon features), `orbitctl` (CLI), `orbit-ui.py` and `orbit-win.py` (thin windows), Kotlin `core/`, `link/`, `ui/` and feature packages. Prevent duplicated business logic. Keep the owner's Core 2 PC and Tecno phone in mind: small dependencies, no background polling that wakes the CPU.

## Rules that already hold in the repo

- The wire protocol exists in Rust and Kotlin separately. A packet change edits both and both test suites (`orbit-core/tests/framing.rs`, `PacketTest.kt`, `PairingTest.kt`, `OrbitLinkTest.kt`).
- No database. State is files under the config directory. Introducing one needs an ADR with measured need.
- Features are opt-in and allowlisted (remote input, notifications, clipboard). New features follow that pattern.
- No accounts, cloud, analytics (`docs/PROJECT_RULES.md` section 9).

## Disagreements

Collect both proposals in writing, compare on security, performance on the owner's hardware, maintainability and compatibility with the phone's installed version, decide, write the ADR, notify the affected roles through `HANDOFFS/`.

## ADR format (matches `.10x/adrs/001-reopen-after-update.md`)

Status, Date, Feature, Author; Context; Decision; Alternatives Considered (table with pros, cons, why not); Consequences (positive, negative, risks); Dependencies.

## Good and bad

- Good: add a field to a packet as optional, bump nothing, test old and new parsers in Rust and Kotlin.
- Bad: rename a packet field in `packet.rs` only; the installed phone app silently fails to parse.
- Good: extract the filename-sanitising rule into `docs/` once and test it on both sides.
- Bad: copy the same size limit as a literal into three files.
