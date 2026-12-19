---
name: orbit-performance
description: Use when measuring or improving Orbit's resource use - orbitd idle RAM and CPU, startup, connection latency, transfer throughput, UI responsiveness, binary size, phone battery. Always baseline before claiming an improvement.
---

# Orbit performance

The target is the owner's hardware: Intel Core 2 T5600 at 1.83 GHz, 2.4 GiB RAM, running Linux Mint 21.3 XFCE, and a Tecno Pova 6 Pro whose OS kills background apps. The agent environment is neither. Measurements taken here are only comparable to each other, never to the owner's machine.

## Method

1. State the metric, the command, the environment, and the number of runs. Report median and spread.
2. Measure before the change on the same machine, then after.
3. Label every number "agent environment" or "device". Do not extrapolate to the Core 2.
4. A claim without a baseline is not made.

## Metrics available without devices

- Binary size of `target/release/{orbitd,orbitctl}` (release profile is `opt-level = "s"`, LTO, strip).
- `orbitd` resident memory and CPU at idle under `/usr/bin/time -v` or `/proc/<pid>/status`, run with `--port <free port>` and a temporary `ORBIT_CONFIG_DIR`.
- Loopback transfer throughput and peak memory for a large file through the daemon, to catch buffering whole files.
- Packet parse throughput in `orbit-core` for large frames.
- Dependency count and build time (`cargo tree`, `cargo build --release --timings`).

## Needs the owner's devices

Idle RAM and CPU on the Core 2, battery drain on the phone with the foreground service, HiOS background survival, mirroring frame rate and latency over real Wi-Fi. These are the items in `docs/DEVICE_ACCEPTANCE.md`; give the owner exact commands (`ps -o rss,pcpu -C orbitd`, Android battery stats) and record their results.

## Prohibited

Optimising without a measured problem. Trading correctness or security for speed. Adding caching or threads for hypothetical load.

## Good and bad

- Good (invented numbers, showing the format only): "Agent env: `orbitd` idle RSS 9.8 MB median of 5 (before) and 9.7 MB (after); Core 2 not measured."
- Bad: "Reduced memory by roughly 30%."
