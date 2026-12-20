---
name: orbit-devops
description: Use when changing GitHub Actions workflows, build scripts, versioning, release automation, packaging pipelines or CI caching for Orbit, or when interpreting CI results and the release side effect of a merge.
---

# Orbit DevOps and release

## Workflows today (`.github/workflows/`)

- `desktop.yml` ("Desktop"): triggers on changes to `desktop/**`, `packaging/**`, `scripts/**`, `branding/**`. Job `check` (ubuntu-22.04): rustfmt, Clippy `-D warnings --locked`, tests, release build, UI syntax check, three xvfb window or decoder smoke tests, `.deb` build and content assertions, AppImage build and extract checks, artifact uploads. Advisory jobs (`continue-on-error: true`): `windows-core`, `windows-app`, `debian-source`.
- `android.yml` ("Android"): triggers on `android/**`. Job `build`: Temurin 21, `./gradlew testDebugUnitTest assembleDebug`; `lintDebug` is non-blocking; uploads the lint report and the debug APK.
- `release.yml` ("Release"): on every push to `main` except `docs/**` and `**.md` changes. Computes the version (`VERSION` holds `major.minor`; patch is the count of existing `v<base>.*` tags; code is `major*1000000 + minor*1000 + patch`), builds desktop, Android and Windows, publishes a GitHub release with `SHA256SUMS` and generated notes (`scripts/release-notes.py`), keeps only the newest five releases, and publishes the apt repository to `gh-pages`.

## Rules

- A merge to `main` that touches anything other than docs or Markdown updates the owner's devices. The orchestrator says so before merging.
- A new check is added only if it tests something real. Do not add a check that cannot fail.
- Workflows are single-owner files. Pin new third-party actions to a major version; investigate before adding downloads from the network.
- Secrets are referenced by name only (`ORBIT_KEYSTORE_B64`, `ORBIT_KEYSTORE_PASSWORD`, `ORBIT_KEY_ALIAS`, `ORBIT_KEY_PASSWORD`, `APT_GPG_PRIVATE_KEY`, `APT_GPG_PASSPHRASE`). Never print, log or request them. Without the keystore, APKs are signed with a throwaway key and cannot update an installed Orbit; the workflow warns about this.
- Caching: `Swatinem/rust-cache` and `gradle/actions/setup-gradle` are in place.

## Known items for review (not fixed here)

- `appimagetool` is downloaded from the `continuous` release without a checksum in two workflows.
- Without a GPG key the apt repository is published with `[trusted=yes]`.
- `release.yml` triggers on `pull_request` for its own file, but skips the `publish` and `apt` jobs for PRs; confirm that behaviour before editing it.

## Prohibited

Bypassing or disabling checks to merge. Editing release logic without reading how versions and tags interact. Triggering a release to test a docs change.
