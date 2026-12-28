---
type: decision
title: Tapping an alert opens the robot, its error and the map with its location
updated: 2026-12-28
sources:
  - owner 2026-12-28 "Eu recebi uma notificação de erro e está com o map. Ótimo. Mas quando cliquei abre o app e não aparece nada. Especialmente o não com a localização seria ótimo"
  - https://github.com/marvinformatics/bumper-app/pull/46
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
alert opens that robot's map, is open; its review requested changes, being
fixed. Its design, a manager decision and not an owner order:

- The alert's position is a red ring on the live map, next to the robot's
  live blue dot, with a card for the robot, the error and the time.
- When the hub cannot be reached, the card shows the notification's kept
  picture at full width.
- Only the app's own notifications may open a card.
- Kept pictures are deleted on unpairing.

Planned next, a manager call in a separate PR after #46: a paired phone
that cannot reach the hub does not show the pairing form; it keeps the
saved robot and says the hub is out of reach ([master plan](../plan/master-plan.md)).
