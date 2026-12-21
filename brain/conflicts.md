---
type: conflicts
title: Conflicting and reversed owner orders
updated: 2026-12-20
---

# Conflicting and reversed owner orders

How entries are written: [AGENTS.md](AGENTS.md#recording-a-conflict).

## Open, needs the owner

None.

## Resolved

### How the test pre-release is signed

- 2026-12-20, dialog "Which pieces should the project get?", answer "Signed
  APK releases for Obtainium (Recommended)", option text: "Publishing a GitHub
  release builds the APK, signed with a new EC P-256 key (never RSA), and
  attaches it; Obtainium tracks the repo". Asked for: releases signed with an
  EC P-256 key, never RSA.
- 2026-12-20, dialog "How should I get you a first APK to test through
  Obtainium?", answer "Pre-release after review fixes (Recommended)", option
  text: "Once PR #3's fixes land and an emulator run passes, publish a GitHub
  pre-release v0.1.0-rc.1 with the APK; in Obtainium add the repo with
  'Include prereleases' on. It's debug-signed, so the later signed release
  needs one uninstall/reinstall". Asked for: a debug-signed pre-release.
  Android's default debug key is RSA 2048, so this meant an RSA-signed APK.
- Resolution, by the owner, 2026-12-20, dialog "Conflict: rc.1 was to be
  'debug-signed', but Android's default debug key here is RSA 2048, and your
  earlier order says releases are signed with an EC P-256 key, never RSA. How
  should rc.1 be signed?", answer "Real EC P-256 release key now
  (Recommended)", option text trimmed of a local path: "Generate the app's
  permanent EC P-256 signing key locally (kept in a local keystore outside
  the repo, never in the repo) and sign rc.1 with it; no uninstall later, and
  the release workflow reuses the same key via secrets you set". Applied in
  [the test pre-release](decisions/test-prerelease.md).
