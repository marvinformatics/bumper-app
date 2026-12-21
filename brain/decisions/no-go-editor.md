---
type: decision
title: A no-go zone editor in the app, started ahead of the other original-app gaps
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Would be nice to be able to move, resize no go areas in the app"
  - owner dialog 2026-12-21 "Start it now (Recommended)"
  - owner dialog 2026-12-21 "Add, move, resize, delete (Recommended)"
---

# A no-go zone editor in the app, started ahead of the other original-app gaps

## Orders

2026-12-21: "Would be nice to be able to move, resize no go areas in the app"

Dialog 2026-12-21, "No-go zone editing in the app: it's part of the planned
'map editing on the robot' group, which today sits third, after warnings/error
text and the cleaning log. Start it now, ahead of those?": "Start it now
(Recommended)". The option read: "Coding agent begins the no-go editor next;
warnings and cleaning log follow."

Dialog 2026-12-21, "What should the first version of the no-go editor do?":
"Add, move, resize, delete (Recommended)". The option read: "Drag a zone to
move it, drag corner handles to resize, add a new rectangle, delete one; Save
writes to the robot (new zone saved before the old one is deleted, like
today)."

## Reason

The owner wants to adjust no-go zones from the phone instead of asking for a
proposal each time, as was just done for [T2](no-go-under-tables.md).

## What it means

- The coding agent starts the no-go editor next, ahead of warnings and error
  text and the cleaning log, which follow it.
- First version: drag a zone to move it, drag corner handles to resize it, add
  a new rectangle, delete one.
- Save writes to the robot. A changed zone is written as a new zone first,
  and the old one is deleted only after that, as was done by hand for T2.
- The rest of map editing on the robot keeps its place in the
  [original-app gaps](original-app-gaps.md).

## Replaced

The order in [original-app gaps](original-app-gaps.md), where no-go editing
sat with map editing on the robot, third after warnings and the cleaning log.

## Applied

Merged 2026-12-21 as `1d85a53` in
[#16](https://github.com/marvinformatics/bumper-app/pull/16), with `main`
green. It ships in rc.3, bundled with the ROIDMI work
([rc.3](rc3-with-roidmi.md), [master plan](../plan/master-plan.md)).
