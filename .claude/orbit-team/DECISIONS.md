# Decisions

Architecture decision records for the team. Product-feature ADRs from the earlier team live in `.10x/adrs/` and stay there.

Entry format: ID, date, status, context, decision, alternatives, consequences, affected roles.

## D-001 (2026-12-19, accepted): team scaffolding is documentation only

- Context: `release.yml` publishes a release for any push to `main` that is not docs or Markdown only. Adding `.claude/` files must not ship a build to the owner's devices.
- Decision: every file in the scaffolding PR is a Markdown file. No `.gitkeep`, JSON or scripts.
- Consequence: the scaffolding PR triggers no CI and no release. Review is its only gate.

## D-002 (2026-12-19, accepted): roles are briefed subagents, not persistent agents

- Context: `.claude/agents/` definitions cannot be loaded or tested mid-session, and subagents keep no memory between runs.
- Decision: a role is a fresh subagent given its skill file and the task. Continuity is the files in this folder.
- Alternatives: persistent agent files now (untestable here).
- Consequence: revisit once persistent agents are confirmed to load in the owner's Claude Code.

## D-003 (2026-12-19, accepted): team policy supplies the merge gates GitHub does not

- Context: `main` is unprotected and has no required checks.
- Decision: the merge conditions in `orbit-orchestration` are mandatory team policy. The jobs `check` (workflow Desktop) and `build` (workflow Android) are treated as required when a PR touches their paths. Windows and Debian-source jobs are advisory (`continue-on-error: true` in the workflows) but their result is reported in the PR.
- Consequence: no technical enforcement; the orchestrator must verify the actual GitHub state before every merge.
