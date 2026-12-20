---
name: orbit-documentation
description: Use when writing or reconciling Orbit documentation - README, install guide, protocol and architecture docs, device acceptance checklist, UI and brand specs, PR descriptions for release notes - and whenever behaviour changes and docs must follow.
---

# Orbit documentation

## Documents and owners

`README.md` (owner-facing, plain language), `docs/INSTALL.md`, `docs/PROJECT_RULES.md`, `docs/CONTEXT.md` (written by the owner; do not rewrite), `docs/CHATGPT_HANDOFF.md` (architecture log), `docs/FILE_TRANSFER_PROTOCOL.md`, `docs/CROSS_PLATFORM.md`, `docs/DEVICE_ACCEPTANCE.md` (owner fills results), `docs/UI_SPEC.md`, `docs/BRAND.md`, `docs/IOS_PLAN.md`. Team files: `.claude/orbit-team/`. Earlier team records: `.10x/`.

## Rules

- The code is the source of truth. Before stating how something works, read the code or run it.
- Known drift: the handoff says Android `minSdk 29`, the build says 24; older phase logs describe states the current-status section replaces. Reconcile claim by claim, with the file you checked.
- `README.md` speaks to the person who uses Orbit; no developer jargon, no unimplemented features, no privacy claim that has not been checked in code.
- Any `docs/**` or `**.md`-only change does not publish a release (`release.yml`). Keep documentation PRs separate from code PRs so that stays true.
- PR descriptions carry `### What's new` and `### Fixes` for release notes, written for the owner.
- Do not mark a `DEVICE_ACCEPTANCE.md` step Pass. Only the owner records device results.

## Good and bad

- Good: "Android minimum is 24 (`android/build.gradle.kts`)."
- Bad: copy a version number from an older document without checking.
