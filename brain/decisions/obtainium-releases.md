---
type: decision
title: Signed APKs on GitHub releases, for Obtainium
updated: 2026-12-20
sources:
  - owner 2026-12-20 (first message)
  - owner dialog 2026-12-20 "Signed APK releases for Obtainium (Recommended)"
  - owner dialog 2026-12-20 "Yes, for this session (Recommended)"
  - owner dialog 2026-12-20 "Real EC P-256 release key now (Recommended)"
  - owner dialog 2026-12-20 "Release workflow first (Recommended)"
---

# Signed APKs on GitHub releases, for Obtainium

## Orders

2026-12-20: "I can only install it on my phone using obtanium"

Dialog 2026-12-20, "Which pieces should the project get?", among the answers:
"Signed APK releases for Obtainium (Recommended)". The option read:
"Publishing a GitHub release builds the APK, signed with a new EC P-256 key
(never RSA), and attaches it; Obtainium tracks the repo".

Dialog 2026-12-20, "Go-ahead for this session: may agents create the repo,
push the bootstrap commit to main, open PRs, and merge each on APPROVE plus
green CI? (Releases still ask you each time.)": "Yes, for this session
(Recommended)".

Dialog 2026-12-20, "rc.1 conflict: your repo's AGENTS.md says releases are
built and signed only by the release workflow (key from repo secrets, refuses
unless main's build is green), but my plan was to build rc.1 locally and
upload it by hand. Which way?": "Release workflow first (Recommended)". The
option read: "One small PR adds the release workflow (pre-releases allowed for
-rc tags); you set 4 secrets with `! gh secret set` (keystore as base64,
passwords, alias), then rc.1 is cut by the workflow like every later release.
Adds roughly one PR + review before you get the APK".

## Reason

Obtainium is the only way the owner installs the app; it tracks a public
repo's GitHub releases and installs the APK attached to them.

## What it means

- Publishing a GitHub release `v<major>.<minor>.<patch>` builds the APK,
  signs it and attaches it to the release.
- The release key is new and EC P-256, never RSA. The owner keeps it in a
  local keystore outside the repo, and the release workflow gets it from the
  `release` environment's secrets, which only `v*` tags can read
  ([manager call](release-calls.md)).
- The same key signs the [test pre-release](test-prerelease.md) `v0.1.0-rc.1`,
  so releases install over it.
- Every release is the owner's call, asked each time.
- The release workflow also publishes pre-releases for `-rc` tags, such as
  `v0.1.0-rc.1`, the same way (owner dialog 2026-12-20, "Release workflow
  first (Recommended)"; see [test pre-release](test-prerelease.md)).
- The workflow's four secrets (the keystore as base64, its passwords and the
  key alias) are the `release` environment's secrets, set with
  `gh secret set --env release`; the manager set them on 2026-12-21 at the
  owner's request.
- How releases run is in the root [AGENTS.md](../../AGENTS.md#releasing).

## Replaced

Nothing.

## Applied

- The root `AGENTS.md` and the README's Install section, in the bootstrap
  commit `dcbe3d9`.
- The release workflow, in
  [#6](https://github.com/marvinformatics/bumper-app/pull/6) and
  [#8](https://github.com/marvinformatics/bumper-app/pull/8).
- The `release` environment, limited to `v*` tags, and its four `BUMPER_*`
  secrets, created on 2026-12-21.
