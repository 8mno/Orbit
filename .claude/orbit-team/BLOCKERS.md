# Blockers

| ID | Blocker | Effect | Needed from | Opened |
|---|---|---|---|---|
| B-001 | No access to the owner's phone or PC | Nothing can be marked "verified on device". `docs/DEVICE_ACCEPTANCE.md` stays unfilled. | Owner runs the checklist and records Pass/Fail | 2026-12-19 |
| B-002 | `gh pr create/list/merge` fail (GraphQL blocked in this environment) | PRs are opened and merged through `gh api` REST calls | None; workaround documented in `orbit-orchestration` | 2026-12-19 |
| B-003 | Android build tooling not confirmed in this environment | Android changes are proven only by the `build` job of the Android workflow | None for CI; local verification stays unavailable | 2026-12-19 |
| B-004 | Remote branch deletion is blocked (REST `DELETE git/refs` returns 403 from the proxy; `git push --delete` disconnects) | Merged task branches stay on GitHub. `chore/orbit-team-scaffold` is stale and safe to delete. | Owner deletes it in the GitHub UI | 2026-12-20 |
| B-005 | Subagent runs repeatedly failed with the account's 5-hour usage limit (2026-12-20, 12-26, 12-27) | Phase 3 security, architecture and product/UX assessments could not complete through subagents | Wait for the limit reset, then rerun; independent review stays mandatory | 2026-12-28 |
