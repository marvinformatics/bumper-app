---
type: decision
title: Four gaps from the original app join the plan
updated: 2026-12-21
sources:
  - owner 2026-12-21 "We had several screen shots from original app, are we covering it all?"
  - owner dialog 2026-12-21, all four gaps chosen
  - owner 2026-12-21 "Would be nice to be able to move, resize no go areas in the app"
---

# Four gaps from the original app join the plan

## Orders

2026-12-21: "We had several screen shots from original app, are we covering it
all?"

Dialog 2026-12-21, "Which of the gaps found in the original-app comparison
should I add to the plan? They'd go after schedule editing and the
cleaning-finished push.": the owner chose all four options.

- "Warnings + error text (Recommended)": "A 'Filter has expired'-style warning
  on Home with hours left, consumable warnings sent as a push too, and
  readable error messages instead of codes. Cheap: the data is already
  fetched."
- "Cleaning log (Recommended)": "A list of past cleans (time, m², minutes) and
  a detail view with the map and path. The watcher records each finished
  clean, which fits the push work."
- "Map editing on the robot": "Room names saved on the robot, combining and
  dividing rooms, renaming the map, virtual wall lines, no-mop zones. Some
  commands need checking on the T9 first."
- "Cleaning UX extras": "Several zones in one custom clean with sizes shown,
  the live cleaning path, firmware version, carpet boost."

2026-12-21: "Would be nice to be able to move, resize no go areas in the app".
It relates to map editing on the robot. Its priority and scope are not set
yet; the manager is asking the owner next.

## Reason

A read-only audit compared the app with the original Ecovacs app's
screenshots, kept outside the repo, and found these gaps. Full control means
covering what the original app does ([scope](scope-ecovacs-via-bumper.md)).

## What it means

- Four plan areas, in this order: warnings and error text, the cleaning log,
  map editing on the robot, and cleaning UX extras.
- They come after [schedule editing](schedules-and-notifications.md) and the
  [cleaning-finished push](push-notifications.md), and before the integration
  tests against a fake Bumper server.
- Consumable warnings also go out as a push, and the watcher records each
  finished clean for the log.
- Commands not yet confirmed for the robot (combining and dividing rooms,
  renaming rooms, virtual wall lines, no-mop zones, carpet boost) are checked
  against primary sources first, then tried once, carefully, on the T9. No
  write to the robot happens without the owner's OK.
- The owner also wants to move and resize no-go areas in the app. It sits
  with map editing until the owner sets its priority and scope.

## Replaced

Nothing.

## Applied

Not yet ([master plan](../plan/master-plan.md)).
