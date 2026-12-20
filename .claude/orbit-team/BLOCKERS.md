# Blockers

| ID | Blocker | Effect | Needed from | Opened |
|---|---|---|---|---|
| B-001 | No access to the owner's phone or PC | Nothing can be marked "verified on device". `docs/DEVICE_ACCEPTANCE.md` stays unfilled. | Owner runs the checklist and records Pass/Fail | 2026-12-19 |
| B-002 | `gh pr create/list/merge` fail (GraphQL blocked in this environment) | PRs are opened and merged through `gh api` REST calls | None; workaround documented in `orbit-orchestration` | 2026-12-19 |
| B-003 | Android build tooling not confirmed in this environment | Android changes are proven only by the `build` job of the Android workflow | None for CI; local verification stays unavailable | 2026-12-19 |
