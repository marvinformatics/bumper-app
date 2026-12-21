---
type: decision
title: The next pre-release, v0.1.0-rc.2, waits for schedule editing
updated: 2026-12-21
sources:
  - owner dialog 2026-12-21 "Wait for schedules"
  - https://github.com/marvinformatics/bumper-app/pull/10
---

# The next pre-release, v0.1.0-rc.2, waits for schedule editing

## Order

Dialog 2026-12-21, "The Back fix (PR #10) passed its third review and is being
merged now. Should I publish it as pre-release v0.1.0-rc.2 for your phone once
main's build is green, or wait and bundle it with schedule editing?": "Wait
for schedules". The option read: "Next pre-release comes after schedule
editing merges, so fewer updates on your phone."

## Reason

Fewer updates on the owner's phone.

## What it means

- The Back fix from [#10](https://github.com/marvinformatics/bumper-app/pull/10)
  is not released on its own.
- `v0.1.0-rc.2` comes after [schedule editing](schedules-and-notifications.md)
  merges, and carries both. It is cut by the release workflow like
  [rc.1](test-prerelease.md).
- Publishing it is still the owner's call when the time comes
  ([signed releases](obtainium-releases.md)).

## Replaced

Nothing.

## Applied

Schedule editing merged 2026-12-21
([#11](https://github.com/marvinformatics/bumper-app/pull/11)), so rc.2 is
unblocked; it waits only on the owner's word
([master plan](../plan/master-plan.md)).
