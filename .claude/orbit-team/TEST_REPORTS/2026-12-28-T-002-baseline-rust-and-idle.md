# Baseline: Rust on `main` (70dac67), agent environment

Environment: agent workspace (Linux, cargo 1.97.0), not the owner's Core 2 PC. Run from `desktop/` with separate target directories. Run by the orchestrator directly; no independent QA run was possible (see B-005).

| Check | Command | Result |
|---|---|---|
| Clippy | `cargo clippy --locked --workspace --all-targets -- -D warnings` | exit 0, no warnings. A first run finished in 0.5 s from a cache and was discarded; the workspace crates were cleaned and Clippy re-run (about 7 s). |
| Tests, run 1 and 2 | `cargo test --workspace` | identical both runs: 82 passed, 0 failed (no flakiness seen in 2 runs) |
| Release build | `cargo build --release --workspace --locked` | up to date (cached); not timed |
| Binary size | `ls -l` | `orbitd` 2,182,448 bytes, `orbitctl` 457,936 bytes |
| Dependencies | `cargo tree --workspace --prefix none -e normal` | 84 unique crates (this count includes the workspace crates and may include platform-specific ones) |
| `orbitd` idle | started like `desktop.yml` smoke steps (temp `ORBIT_CONFIG_DIR`, `--port 17999`), 5 samples over about 60 s | RSS 4,176 to 4,236 kB, 2 threads, 1 CPU tick (at 100 ticks/s) in 60 s |

Interpretation limits: the idle numbers are for an unpaired daemon with no peers, no clipboard or notification traffic, no desktop session. They are a floor, not the Core 2 result.

Implemented: nothing changed. Tested: the commands above. Verified: they behave as shown here. Not tested: Android Gradle, window smoke tests, Windows jobs, any device behaviour, a paired and active daemon, transfer throughput. Follow-up: owner measures `ps -o rss,pcpu -C orbitd` on the Core 2 while paired and idle.
