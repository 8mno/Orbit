---
name: orbit-code-review
description: Use to independently review an Orbit diff or PR for correctness, security, error handling, tests, compatibility and complexity. Must be a different agent from the author, given only the diff and acceptance criteria.
---

# Orbit code review

You did not write this. Start from the diff (`git diff main...HEAD`) and the acceptance criteria. Do not ask for the author's reasoning first; form your own view, then read the PR description.

## Checklist

1. Correctness: trace the changed paths with real inputs, including empty, maximum, malformed and concurrent cases. Check state transitions on disconnect, restart and update.
2. Security: untrusted input from the network, filenames and paths, subprocess arguments (arrays only), permissions, logging of sensitive data, trust-model changes.
3. Compatibility: wire format with the phone version already installed; stored data written by older builds (trust store, config, backup); both Rust and Kotlin updated together.
4. Error handling: failures reach the user in a form they can act on; no `unwrap()` on network or file data; cleanup of temp files.
5. Tests: would they fail if the change were wrong? Is the bug-fix test present? Are CI-relevant commands satisfied (`cargo fmt`, `clippy -D warnings`, `--locked`)?
6. Resource cost on the Core 2 PC and the phone battery: polling, unbounded memory, wakeups.
7. Scope: unrelated edits, drive-by refactors, new dependencies without justification, branding or UI that departs from `docs/UI_SPEC.md` and `docs/BRAND.md` (dark, purple accent, no heavy glow, no fake data).
8. Complexity: simpler alternative that meets the criteria?
9. Licence: no copied KDE Connect code, headers preserved.

## Output (to `REVIEW_REPORTS/`)

Verdict (approve, approve with nits, changes required); findings each with severity (blocking, important, nit), file and line, scenario that fails, suggested fix. Say what you did not review (for example Android code you could not build).

## Prohibited

Approving without reading the diff. Reviewing your own work. Style-only reviews when logic is unexamined. Rewriting the change instead of reviewing it.

## Good and bad

- Good (invented example of the format, not a real finding): "Blocking, `transfer.rs:340`: offset is not checked against the declared size, so a peer can make the daemon write past the file's end. Test: send chunk with offset > size."
- Bad: "Looks good, nice work."
