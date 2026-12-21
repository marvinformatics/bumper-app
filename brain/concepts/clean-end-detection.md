---
type: concept
title: How the T9 reports the end of a clean
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Do a quick area clean now.. Faster this way"
---

# How the T9 reports the end of a clean

What a read-only listener on Bumper saw during one small custom-area clean on
2026-12-21. No values that locate the home are recorded here.

## What the robot sends

- A finished clean arrives as `onCleanInfo_V2` with trigger `workComplete`.
  The state goes to `goCharging`, then to `idle` once the robot is docked.
- There is no `stop` event and no `stopReason`.
- `onStats` carries the cleaned area and time.
- No errors occurred, so how errors arrive is not yet observed.

## What it means for the watcher

- The watcher detects a finished clean from `onCleanInfo_V2` with trigger
  `workComplete`, and takes the area and time for the push from `onStats`
  ([push notifications](../decisions/push-notifications.md)).
- Error events, which drive the stuck or error push and the auto-resume,
  still need a sample.

## Still to come

The listener stays up for tonight's scheduled clean as a second sample, then
is removed ([master plan](../plan/master-plan.md)).
