---
type: decision
title: A quick switch between robots in the app
updated: 2026-12-24
sources:
  - owner 2026-12-24 "I uninstalled and installed it again. Works. Need a quick switch between boots"
  - https://github.com/marvinformatics/bumper-app/pull/32
  - https://github.com/marvinformatics/bumper-app/pull/33
  - https://github.com/marvinformatics/bumper-app/pull/34
  - owner dialog 2026-12-24 "Publish now (Recommended)"
---

# A quick switch between robots in the app

## Order

2026-12-24: "I uninstalled and installed it again. Works. Need a quick switch
between boots". "Boots" means bots, the robots.

## Reason

With the T9 and the ROIDMI in one app, the owner wants to move between them
fast.

## What it means

- The app gets a quick switch between robots.
- Design, a manager decision and not an owner order: a robot menu on the
  title in the top bar.
- It was built after
  [#31](https://github.com/marvinformatics/bumper-app/pull/31) and is merged
  (see Applied).
- It ships in [rc.4](rc4-robot-switch.md), approved by the owner
  2026-12-24.

## Replaced

Nothing.

## Applied

Merged 2026-12-24 as `e063f28`
([#32](https://github.com/marvinformatics/bumper-app/pull/32)), with the
follow-up `df2571c`
([#33](https://github.com/marvinformatics/bumper-app/pull/33)); not
released. The small follow-up
[#34](https://github.com/marvinformatics/bumper-app/pull/34) merged as
`32ba8ce`. Published 2026-12-24 in the pre-release
[rc.4](rc4-robot-switch.md), on the owner's word; not yet confirmed
installed ([master plan](../plan/master-plan.md)).
