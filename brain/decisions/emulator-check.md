---
type: decision
title: A read-only emulator run before any APK goes to the owner
updated: 2026-12-21
sources:
  - owner 2026-12-20 "Did you ran it on simulator?"
  - owner dialog 2026-12-20 "Yes, read-only (Recommended)"
---

# A read-only emulator run before any APK goes to the owner

## Orders

2026-12-20: "Is the project heavy with integration tests? Did you ran it on
simulator? Can you get me a first APK to test?"

Dialog 2026-12-20, "Should the coding agent run the app on an emulator before
you get it?": "Yes, read-only (Recommended)". The option read: "Create a phone
emulator from the local Android 11 image, install the APK, connect to your
Bumper server, and screenshot each screen; reads only, no cleaning, no
setting changes".

## Reason

The Compose UI, its gestures and the HTTP client on Android were not yet run
anywhere; unit tests cover the logic only.

## What it means

- Before an APK goes to the owner, a coding agent runs it on a phone emulator
  made from the local Android 11 image, connected to the owner's Bumper
  server.
- It screenshots each screen.
- Reads only: no cleaning, no setting changes, nothing written to the robot.

## Replaced

Nothing.

## Applied

- Ran and passed on 2026-12-20, after #3's review fixes and before the
  [test pre-release](test-prerelease.md): an Android 11 (API 30, x86_64)
  phone emulator, the APK built locally from #3's code, connected to the
  owner's Bumper server, read-only, with no commands sent. Screenshots
  covered connection, home (docked, battery 100%), the map (rooms, no-go
  zones, dock) and settings with consumables. Logcat showed no crashes.
- It was not repeated on the code of
  [#5](https://github.com/marvinformatics/bumper-app/pull/5) to
  [#9](https://github.com/marvinformatics/bumper-app/pull/9), which merged
  later, so rc.1's commit `0863a33` was not itself run on the emulator.
- The screenshots show the real floor plan, so they stay outside the repo.
