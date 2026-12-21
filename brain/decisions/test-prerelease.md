---
type: decision
title: A test pre-release v0.1.0-rc.1, cut by the release workflow with the permanent EC P-256 key
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Set for me"
  - owner dialog 2026-12-21 "Publish v0.1.0-rc.1 (Recommended)"
  - owner 2026-12-20 "Can you get me a first APK to test?"
  - owner dialog 2026-12-20 "Pre-release after review fixes (Recommended)"
  - owner dialog 2026-12-20 "Real EC P-256 release key now (Recommended)"
  - owner dialog 2026-12-20 "Release workflow first (Recommended)"
---

# A test pre-release v0.1.0-rc.1, cut by the release workflow with the permanent EC P-256 key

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

Dialog 2026-12-20, "rc.1 conflict: your repo's AGENTS.md says releases are
built and signed only by the release workflow (key from repo secrets, refuses
unless main's build is green), but my plan was to build rc.1 locally and
upload it by hand. Which way?": "Release workflow first (Recommended)". The
option read: "One small PR adds the release workflow (pre-releases allowed for
-rc tags); you set 4 secrets with `! gh secret set` (keystore as base64,
passwords, alias), then rc.1 is cut by the workflow like every later release.
Adds roughly one PR + review before you get the APK".

2026-12-21: "Set for me", asking the manager to create the `release`
environment and its secrets.

Dialog 2026-12-21, "Setup is done: the release environment (v* tags only)
and its 4 signing secrets exist. Shall I publish pre-release v0.1.0-rc.1 from
main's green commit 0863a33 so Obtainium can find the APK?": "Publish
v0.1.0-rc.1 (Recommended)".

## Reason

The owner wants an APK to test on the phone soon. Signing it with the
permanent key keeps the "never RSA" rule and lets later releases install over
it. Cutting it with the release workflow keeps the root AGENTS.md's releasing
rules: no hand-built release, and none unless `main`'s build is green.

## What it means

- First, one small PR adds the release workflow, which also publishes
  pre-releases for `-rc` tags ([signed releases](obtainium-releases.md)).
- The app's permanent EC P-256 release key is kept in a local keystore
  outside the repo, and the workflow's four signing secrets are the `release`
  environment's secrets, set with `gh secret set --env release`.
- After the [emulator check](emulator-check.md) passes, the release workflow
  builds `v0.1.0-rc.1` from `main`'s green commit `0863a33`, signs it from the
  `release` environment's secrets and attaches the APK to a GitHub
  pre-release. Nothing is built or uploaded by hand.
- No uninstall is needed when the later releases come.
- The owner adds the repo in Obtainium with "Include prereleases" on.
- This answer is the owner's word for this one pre-release; later releases
  still ask each time.

## Replaced

The first answer's "debug-signed", with its later uninstall and reinstall, and
the plan to build rc.1 locally and upload it by hand; see
[conflicts.md](../conflicts.md).

## Applied

- The release workflow, in
  [#6](https://github.com/marvinformatics/bumper-app/pull/6) and
  [#8](https://github.com/marvinformatics/bumper-app/pull/8).
- On 2026-12-21 the manager, at the owner's "Set for me", created the
  `release` environment, limited to `v*` tags, and its four `BUMPER_*`
  signing secrets.
- The [emulator check](emulator-check.md) passed on 2026-12-20 on #3's code.
- The owner approved publishing `v0.1.0-rc.1` from `0863a33` on 2026-12-21
  ([master plan](../plan/master-plan.md)).
- On 2026-12-21 Obtainium installed rc.1 from the
  [pre-release](https://github.com/marvinformatics/bumper-app/releases/tag/v0.1.0-rc.1)
  on the owner's phone, once "Include prereleases" was on, so the release
  signing works. The phone already had a copy of the app signed with another
  key, so this first install needed that copy uninstalled first. Releases
  signed with the same key install over rc.1 with no uninstall.
