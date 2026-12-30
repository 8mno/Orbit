# Active tasks

One row per running task. A file path may appear in only one row. Move finished rows to `ROADMAP.md` history when the merge is verified.

Task lifecycle: BACKLOG, ANALYSIS, ARCHITECTURE APPROVAL, ASSIGNED, IMPLEMENTATION, CODE REVIEW, QA, INTEGRATION APPROVAL, PR, CI, FINAL REVIEW, MERGED, POST-MERGE VERIFIED.

Required fields per task: ID, description, priority (P0 to P3), assigned role, acceptance criteria, dependencies, paths owned, expected tests, status, review status.

| ID | Task | Role | Paths owned | Status | Review |
|---|---|---|---|---|---|
| T-002 | Record verified baseline and correct team docs | Director | `.claude/orbit-team/**`, `.claude/skills/orbit-orchestration/SKILL.md` | CODE REVIEW | pending |

Done: T-001 team scaffolding, merged in PR #52 (70dac67), 2026-12-20.
