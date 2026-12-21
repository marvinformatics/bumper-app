---
type: decision
title: A test pre-release v0.1.0-rc.1, signed with the permanent EC P-256 release key
updated: 2026-12-20
sources:
  - owner 2026-12-20 "Can you get me a first APK to test?"
  - owner dialog 2026-12-20 "Pre-release after review fixes (Recommended)"
  - owner dialog 2026-12-20 "Real EC P-256 release key now (Recommended)"
---

# A test pre-release v0.1.0-rc.1, signed with the permanent EC P-256 release key

## Orders

2026-12-20: "Is the project heavy with integration tests? Did you ran it on
simulator? Can you get me a first APK to test?"

Dialog 2026-12-20, "How should I get you a first APK to test through
Obtainium?": "Pre-release after review fixes (Recommended)". The option read:
"Once PR #3's fixes land and an emulator run passes, publish a GitHub
pre-release v0.1.0-rc.1 with the APK; in Obtainium add the repo with 'Include
prereleases' on. It's debug-signed, so the later signed release needs one
uninstall/reinstall".

Dialog 2026-12-20, "Conflict: rc.1 was to be 'debug-signed', but Android's
default debug key here is RSA 2048, and your earlier order says releases are
signed with an EC P-256 key, never RSA. How should rc.1 be signed?": "Real
EC P-256 release key now (Recommended)". The option read, trimmed of a local
path: "Generate the app's permanent EC P-256 signing key locally (kept in a
local keystore outside the repo, never in the repo) and sign rc.1 with it; no
uninstall later, and the release workflow reuses the same key via secrets you
set".

## Reason

The owner wants an APK to test on the phone now, before the release workflow
exists. Signing it with the permanent key keeps the "never RSA" rule and lets
later releases install over it.

## What it means

- After [#3](https://github.com/marvinformatics/bumper-app/pull/3) merged and
  the [emulator check](emulator-check.md) passes, a GitHub pre-release
  `v0.1.0-rc.1` carries the APK.
- The APK is signed with the app's permanent EC P-256 release key, generated
  locally and kept in a local keystore outside the repo. No uninstall is
  needed when the signed releases come.
- The owner adds the repo in Obtainium with "Include prereleases" on.
- The release workflow will reuse the same key through repo secrets the owner
  sets ([signed releases](obtainium-releases.md)).
- This answer is the owner's word for this one pre-release; later releases
  still ask each time.

## Replaced

The first answer's "debug-signed", and with it the later uninstall and
reinstall; see [conflicts.md](../conflicts.md).

## Applied

Still to come ([master plan](../plan/master-plan.md)).
