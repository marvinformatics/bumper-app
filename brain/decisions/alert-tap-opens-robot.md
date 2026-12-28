---
type: decision
title: Tapping an alert opens the robot, its error and the map with its location
updated: 2026-12-28
sources:
  - owner 2026-12-28 "Eu recebi uma notificação de erro e está com o map. Ótimo. Mas quando cliquei abre o app e não aparece nada. Especialmente o não com a localização seria ótimo"
  - https://github.com/marvinformatics/bumper-app/pull/46
  - https://github.com/marvinformatics/bumper-app/pull/47
  - https://github.com/marvinformatics/bumper-app/pull/48
---

# Tapping an alert opens the robot, its error and the map with its location

## Order

The owner, 2026-12-27 or 2026-12-28 (typed as the reply to an unrelated
dialog): "Eu recebi uma notificação de erro e está com o map. Ótimo.

Mas quando cliquei abre o app e não aparece nada. Especialmente o não com a
localização seria ótimo"

## Reason

The alert's picture shows where the robot is, but tapping it opens the app
on its home tab, with nothing about the alert. The notification carries no
alert or robot, so the app cannot open the right one.

## What it means

- Tapping an alert opens the app on that robot, showing the error and the
  map with the robot's location.
- It confirms the first real ROIDMI error push with its picture on the
  owner's phone ([alerts](robot-location-in-alerts.md)).
- It needs an app release, which needs the owner's word.

## Replaced

Nothing.

## Applied

[#46](https://github.com/marvinformatics/bumper-app/pull/46), tapping an
alert opens that robot's map, was approved after three review rounds, with
the emulator, and merged as `b1c28b5`. It ships in
[rc.6](rc6-alert-tap.md), approved by the owner 2026-12-28. Its design, a
manager decision and not an owner order:

- The alert's position is a red ring on the live map, next to the robot's
  live blue dot, with a card for the robot, the error and the time.
- When the hub cannot be reached, the card shows the notification's kept
  picture at full width.
- Only the app's own notifications may open a card.
- Kept pictures are deleted on unpairing.

Next, a manager call:
[#47](https://github.com/marvinformatics/bumper-app/pull/47): a paired
phone that cannot reach its hub keeps the pairing, shows its robot's name
and retries by itself, instead of the pairing form. Approved after two
review rounds and merged as `61f3b46`. It ships in
[rc.7](rc7-hub-out-of-reach.md), approved by the owner 2026-12-28.

[#48](https://github.com/marvinformatics/bumper-app/pull/48) closes #47's
review follow-ups: after pairing a new hub nothing of the old one comes
back, and Cancel or Back lead to the new hub's robot list; the usage page
describes the retries; plus a hub test, with no hub code change. Approved
and merged as `e4623ee`. It is not in rc.7 and goes in the next release, on
the owner's word, with no hurry.

Remaining app follow-up: the Map screen needs its own landscape layout
([master plan](../plan/master-plan.md)).
