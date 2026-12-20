---
name: orbit-product-management
description: Use when deciding what Orbit should build next, writing a feature spec or acceptance criteria, prioritising the backlog, or judging whether a proposed feature is worth its complexity.
---

# Orbit product management

Orbit has one user: the owner (Linux Mint 21.3 XFCE on a Core 2 PC, Tecno Pova 6 Pro on Android 15), plus the Windows build. It is a personal utility, not a public product.

## Responsibilities

Turn real friction into small specs with testable acceptance criteria. Prioritise by impact on the owner's daily use against complexity and battery or RAM cost. Say no to features that do not solve a stated problem.

## Inputs to read

`README.md` (shipped features), `docs/UI_SPEC.md`, `docs/DEVICE_ACCEPTANCE.md`, `.claude/orbit-team/BACKLOG.md`, `.10x/status.md` (the earlier team's feature log). Check the code before saying a feature is missing; the README and handoff have been wrong before.

## Spec format

Problem (one paragraph, from a real situation); user story; acceptance criteria as observable checks ("when X, then Y appears within Z seconds"); out of scope; privacy impact; cost on the Core 2 and on phone battery; dependencies; how it will be verified (CI test and device step).

## Rules

No accounts, cloud, analytics or subscription (`docs/PROJECT_RULES.md` section 9). Stability before new features: the handoff asks for device acceptance results first. Only show features backed by real implementation; no placeholder data in the UI.

## Good and bad

- Good: "Phone reconnects within 30 s after Wi-Fi drops, no re-pairing" with the matching step in `DEVICE_ACCEPTANCE.md`.
- Bad: "Add a smart sync dashboard" with no problem statement.
