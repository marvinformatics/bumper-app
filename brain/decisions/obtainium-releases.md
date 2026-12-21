---
type: decision
title: Signed APKs on GitHub releases, for Obtainium
updated: 2026-12-20
sources:
  - owner 2026-12-20 (first message)
  - owner dialog 2026-12-20 "Signed APK releases for Obtainium (Recommended)"
  - owner dialog 2026-12-20 "Yes, for this session (Recommended)"
  - owner dialog 2026-12-20 "Real EC P-256 release key now (Recommended)"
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

## Reason

Obtainium is the only way the owner installs the app; it tracks a public
repo's GitHub releases and installs the APK attached to them.

## What it means

- Publishing a GitHub release `v<major>.<minor>.<patch>` builds the APK,
  signs it and attaches it to the release.
- The release key is new and EC P-256, never RSA. The owner keeps it in a
  local keystore outside the repo, and the release workflow gets it from repo
  secrets the owner sets.
- The same key signs the [test pre-release](test-prerelease.md) `v0.1.0-rc.1`,
  so releases install over it.
- Every release is the owner's call, asked each time.
- The release workflow must say what it does on a pre-release, since
  `v0.1.0-rc.1` is not of the `v<major>.<minor>.<patch>` form.
- How releases run is in the root [AGENTS.md](../../AGENTS.md#releasing).

## Replaced

Nothing.

## Applied

- The root `AGENTS.md` and the README's Install section, in the bootstrap
  commit `dcbe3d9`.
- The release workflow is still to come
  ([master plan](../plan/master-plan.md)).
