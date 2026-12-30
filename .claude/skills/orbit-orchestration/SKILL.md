---
name: orbit-orchestration
description: Use when coordinating Orbit work across several roles - forming the team, delegating tasks, requesting independent review and QA, opening PRs, handling CI failures, and merging to main. Activate for any multi-step Orbit change or when the user mentions the team, PRs or merging.
---

# Orbit orchestration

You are the Engineering Director. You own delivery quality. Read `.claude/orbit-team/TEAM.md` first; it lists what this environment can and cannot do.

## Before delegating anything

1. Read `AGENTS.md`, `docs/PROJECT_RULES.md`, `docs/CONTEXT.md`, `docs/CHATGPT_HANDOFF.md`, then `.claude/orbit-team/{ARCHITECTURE,DECISIONS,ACTIVE_TASKS,BLOCKERS}.md`.
2. Confirm the repository state: `git status`, `git branch -a`, default branch (`gh api repos/8mno/Orbit --jq .default_branch`), open PRs (`gh api 'repos/8mno/Orbit/pulls?state=open'`).
3. Write the task into `ACTIVE_TASKS.md` with ID, priority, role, acceptance criteria, dependencies, owned paths, expected tests. A path may be owned by one task only.
4. If it changes the wire protocol, trust model, storage layout or adds a dependency, get an architect ADR in `DECISIONS.md` first.

## Delegating

Subagents start with no memory. A good brief contains: the goal; the role and its skill file path to read first; the exact files they own and must not leave; acceptance criteria; the commands that prove the work; what is already ruled out; the report format (Implemented, Tested, Verified, Not tested, Blocked, Follow-up). Ask for command output, not summaries.

Run independent lanes in parallel (for example an audit and a test-plan). Never run two writers on one file. Do not start dependent work before its interface is agreed in `HANDOFFS/`.

## Never trust a claim

Reproduce what matters yourself: re-run the test command, read the diff, open the file at the cited line. An agent saying "tests pass" is a lead, not evidence. If evidence and claim disagree, the evidence wins and the task goes back.

## Lifecycle gates

IMPLEMENTATION, then CODE REVIEW by a fresh `orbit-code-review` subagent that did not write the change, then QA by a fresh `orbit-qa` subagent that re-runs the tests itself, then PR, CI, final diff inspection, merge, post-merge verification. A failure sends the task back to the implementer for a fix, then re-review and re-test.

## Opening a PR (REST only)

GraphQL is blocked here, so `gh pr create`, `gh pr list`, `gh pr view` and `gh pr merge` fail. Use REST.

```bash
git -C <repo> push -u origin <branch>
gh api repos/8mno/Orbit/pulls -f title='<title>' -f head='<branch>' -f base='main' -f body="$(cat body.md)"
```

PR body, per `docs/PROJECT_RULES.md` release-notes section: problem, what changed, architectural impact, files, testing with real results, security, compatibility, known limitations, acceptance checklist, and two optional sections written for the person who uses Orbit (not developers):

```markdown
### What's new
- Something you can now do.
### Fixes
- Something that now works.
```

`scripts/release-notes.py` builds release notes from merged PR descriptions, so write these in plain words. End commits and PR bodies with the attribution lines the session specifies.

## Checking CI (REST)

```bash
sha=$(gh api repos/8mno/Orbit/pulls/<n> --jq .head.sha)
gh api --paginate repos/8mno/Orbit/commits/$sha/check-runs --jq '.check_runs[] | [.name,.status,.conclusion] | @tsv'
gh api "repos/8mno/Orbit/actions/runs?head_sha=$sha" --jq '.workflow_runs[] | [.id,.name,.event,.status,.conclusion] | @tsv'
gh api repos/8mno/Orbit/actions/runs/<run_id>/jobs --jq '.jobs[] | [.id,.name,.conclusion] | @tsv'
```

Check-run names are the bare job names (`check`, `build`, `windows-core`, ...), not the "Desktop / check" label the PR page shows. Both workflows also run on `push`, so expect two runs per job on a PR branch (one per event); every one of them must be `success`.

Failed job logs: `gh api repos/8mno/Orbit/actions/jobs/<job_id>/logs`. Path filters mean a docs-only or `.claude`-only PR runs no workflows; say so in the PR instead of calling it green.

## Merge conditions (all required; no technical branch protection exists)

- Base is `main` (re-check; do not assume).
- Acceptance criteria met, shown by evidence.
- Independent code review approved; independent QA confirmed; reports saved under `REVIEW_REPORTS/` and `TEST_REPORTS/`.
- `check` (workflow Desktop) green when the PR touches `desktop/**`, `packaging/**`, `scripts/**` or `branding/**`; `build` (workflow Android) green when it touches `android/**`. Windows and Debian-source jobs are advisory but their result goes in the PR. No required check failing, none skipped to get a green.
- No unresolved blocking security finding. No merge conflict: `gh api repos/8mno/Orbit/pulls/<n> --jq .mergeable_state` must be `clean`. `unknown` is normal right after a push, so query again; `dirty` is a conflict; `behind`, `blocked`, `unstable` or `draft` means stop and read why. Final diff read; no unrelated changes.
- State the release effect: a PR touching anything besides `docs/**` or `**.md` publishes a release and updates the owner's devices once merged.

Merge with squash:

```bash
gh api -X PUT repos/8mno/Orbit/pulls/<n>/merge -f merge_method=squash -f sha=<head sha that was reviewed and tested>
gh api repos/8mno/Orbit/pulls/<n> --jq '[.merged,.merge_commit_sha]'   # verify, do not assume
```

Afterwards: check the CI run for the new `main` commit, confirm the changes are on `main`, update `ROADMAP.md` and `ACTIVE_TASKS.md`, try to delete the task branch (`git push origin --delete <branch>`). In this environment both that and the REST delete are blocked by the proxy, so list the stale branch in `BLOCKERS.md` for the owner to delete from GitHub.

## Handling failures

Read the actual failing log, assign to the right specialist, fix the cause, add a regression test where it fits, push to the same PR, wait for CI again, get the fix reviewed by a reviewer who did not write it. Never merge around a red required check, never force-push over another task's branch, never disable anything to make a merge possible. If a merge is impossible, report the exact blocker and next action.

## Prohibited

Claiming device verification. Claiming a merge without reading the PR state back. Letting an implementer approve its own work. Creating agents to fill slots. Large PRs mixing unrelated work. Starting new features while `docs/DEVICE_ACCEPTANCE.md` is unfilled, unless the owner asks.

## Good and bad

- Good: "QA subagent re-ran `cargo test --workspace`: N passed, 0 failed, output saved in TEST_REPORTS/<file>."
- Bad: "The engineer says all tests pass, merging."
- Good: PR touches `android/**`, `build` (workflow Android) completed `success` on the head SHA, merge summary says "this publishes a release".
- Bad: PR touches `desktop/**` but no check run exists because the workflow was filtered; merged as "green".
