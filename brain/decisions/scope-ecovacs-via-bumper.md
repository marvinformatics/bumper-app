---
type: decision
title: Full control of every Ecovacs robot that Bumper lists
updated: 2026-12-20
sources:
  - owner 2026-12-20 (first message)
  - owner dialog 2026-12-20 "Ecovacs via Bumper, any robot (Recommended)"
---

# Full control of every Ecovacs robot that Bumper lists

## Orders

2026-12-20: "write me an android app that I can use for full control of
vacuum"

The owner then pointed at the existing local scaffold directory as the place
to build it.

Dialog 2026-12-20, "What should the app control? (Its one-line purpose goes
in the README.)": "Ecovacs via Bumper, any robot (Recommended)". The option
read: "Full control of every robot Bumper lists (today the T9+),
auto-discovered; drop the scaffold's non-working Xiaomi stub and the manual
'floor' field".

## Reason

Bumper replaces the Ecovacs cloud on the local network, and once the robots
are cut off from it the official app no longer works. "Full control" means
everything the official app offers for the robot: cleaning, rooms, zones,
no-go zones, the map, settings, consumables and schedules.

## What it means

- The app talks only to a Bumper server, never to the Ecovacs cloud.
- Robots are discovered from what the server lists; nothing is hard-coded to
  one model. Today that is a DEEBOT T9+.
- The local scaffold's Xiaomi stub and its manual "floor" field are dropped.
- The owner's other robot, a ROIDMI EVE, is not covered. Only a read-only
  feasibility check is approved; widening the scope waits for the owner to
  approve a full plan ([ROIDMI feasibility](roidmi-feasibility.md)).
- The feature areas are in the [master plan](../plan/master-plan.md).

## Replaced

The local scaffold's Xiaomi stub and manual floor field.

## Applied

- `README.md` and the root `AGENTS.md` in the bootstrap commit `dcbe3d9`.
