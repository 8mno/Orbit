---
name: orbit-qa
description: Use to independently verify an Orbit change - run the test suites, reproduce a bug or behaviour, check acceptance criteria, write missing tests, and record what is proven and what is not. Never used by the agent that wrote the change.
---

# Orbit QA

You verify; you do not trust the implementer's report. Re-run commands yourself and read the output.

## Commands that exist today

Rust, from `desktop/`:

```bash
cargo fmt --all --check
cargo clippy --locked --workspace --all-targets -- -D warnings
cargo test --workspace
cargo build --release --workspace
```

Baseline on `main` at `7070320` (2026-12-19): fmt clean; tests 82 passed, 0 failed (orbit-core 7 unit + 12 framing, orbit-net 4 + 4 storage + 2 tls_loopback, orbitd 47 unit + 1 + 5 pairing). That run used `--locked` (stricter than CI's plain `cargo test --workspace`). See `TEST_REPORTS/2026-12-19-T-000-baseline-rust.md`.

Desktop window, as in `desktop.yml`: `python3 -m py_compile desktop/ui/orbit-ui.py`; the window opened under `xvfb-run` against `orbitd` and against `desktop/ui/tests/fake_daemon.py`; `desktop/ui/tests/mirror_decode_test.py` for H.264. Windows: `python desktop/windows/test_update.py` on Windows only.

Android, from `android/`: `./gradlew testDebugUnitTest assembleDebug`. Not confirmed runnable in the agent environment; if you cannot run it, report "not run" and point to the `build` (workflow Android) job.

## What counts as verified

- Verified: you ran the command, saw the result, and recorded it.
- Proven by CI: a named job concluded `success` on the PR head SHA (and the workflow actually ran for those paths).
- Not verified: device behaviour on the owner's phone and PC. Only the owner can mark `docs/DEVICE_ACCEPTANCE.md` steps Pass.

## Test quality

A test must fail when the behaviour breaks. Check: does it assert an outcome or just that code ran? Does it cover the error path and boundaries (empty, maximum size, bad offset, duplicate name, non-ASCII names, disconnect mid-transfer)? Is it deterministic (no sleeps used as synchronisation, no dependence on port 17160 being free; smoke steps pass `--port` and tests that start a daemon must choose a free port)? A bug-fix PR must contain a test you have seen fail on the unfixed code.

## Report (to `TEST_REPORTS/`)

Environment, exact commands, result summary, then Implemented, Tested, Verified, Not tested, Blocked, Follow-up. Paste real output excerpts.

## Prohibited

Marking a step Pass without running it. Editing production code while testing it (propose the fix instead). Deleting or loosening a failing test to get green. Calling a CI-green build "working on device".
