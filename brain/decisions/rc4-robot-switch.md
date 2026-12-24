---
type: decision
title: Pre-release v0.1.0-rc.4 with the robot switch and the App section in Settings
updated: 2026-12-24
sources:
  - owner dialog 2026-12-24 "Publish now (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/32
  - https://github.com/marvinformatics/bumper-app/pull/33
  - https://github.com/marvinformatics/bumper-app/pull/34
  - https://github.com/marvinformatics/bumper-app/releases/tag/v0.1.0-rc.4
---

# Pre-release v0.1.0-rc.4 with the robot switch and the App section in Settings

## Order

Dialog 2026-12-24, "Everything for v0.1.0-rc.4 is merged and tested (400 app
tests pass, main's build is green). It adds: the quick robot switch on the
robot's name; the app version and connection at the bottom of Settings; and
a fix so the app returns to pairing whenever the hub no longer recognises
your phone. Publish it as a pre-release, so Obtainium offers the update?":
"Publish now (Recommended)". The other options were to wait for a ROIDMI
clean or to leave the App section out.

## Reason

The owner asked for a [quick switch between robots](robot-switch.md) and
asked "How do I know which version am I running?"; rc.4 brings both to the
phone through Obtainium.

## What it means

- `v0.1.0-rc.4` ships the quick robot switch on the robot's name, the app
  version and connection at the bottom of Settings, and the return to
  pairing whenever the hub no longer recognises the phone.
- The App section in Settings is decided: the owner chose to ship it over
  leaving it out.

## Replaced

The App section in Settings was a manager proposal with no owner answer; it
is now decided.

## Applied

Merged in [#32](https://github.com/marvinformatics/bumper-app/pull/32)
(`e063f28`), [#33](https://github.com/marvinformatics/bumper-app/pull/33)
(`df2571c`) and [#34](https://github.com/marvinformatics/bumper-app/pull/34)
(`32ba8ce`). Published 2026-12-24 on the owner's word as the
[pre-release `v0.1.0-rc.4`](https://github.com/marvinformatics/bumper-app/releases/tag/v0.1.0-rc.4):
tag at `32ba8ce`, versionCode 10004, signed with the same EC certificate as
rc.1 to rc.3. Not yet confirmed installed on the owner's phone
([master plan](../plan/master-plan.md)).
