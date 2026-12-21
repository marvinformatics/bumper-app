---
type: decision
title: Full control of every Ecovacs robot that Bumper lists, and the ROIDMI EVE
updated: 2026-12-21
sources:
  - owner 2026-12-20 (first message)
  - owner dialog 2026-12-20 "Ecovacs via Bumper, any robot (Recommended)"
  - owner dialog 2026-12-21 "Also cut it off the internet"
---

# Full control of every Ecovacs robot that Bumper lists, and the ROIDMI EVE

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

Dialog 2026-12-21, on the ROIDMI EVE after its feasibility check: "Also cut
it off the internet", which widens the scope to a second robot brand
([ROIDMI EVE](roidmi-feasibility.md)).

## Reason

Bumper replaces the Ecovacs cloud on the local network, and once the robots
are cut off from it the official app no longer works. "Full control" means
everything the official app offers for the robot: cleaning, rooms, zones,
no-go zones, the map, settings, consumables and schedules.

## What it means

- For Ecovacs robots the app goes through a Bumper server, never the Ecovacs
  cloud. The owner's later message puts a single gateway between the app and
  Bumper, with Bumper local only; its details are being asked
  ([single gateway](single-gateway.md)).
- Robots are discovered from what the server lists; nothing is hard-coded to
  one model. Today that is a DEEBOT T9+.
- The local scaffold's Xiaomi stub and its manual "floor" field are dropped.
- The owner's other robot, a ROIDMI EVE, joins as a second robot through a
  local miio bridge, then is cut off the internet. It gets the basic commands
  first, then room, zone and spot cleaning on a static map, no-go zones,
  schedules and more; it has no live map ([ROIDMI EVE](roidmi-feasibility.md)).
- The feature areas are in the [master plan](../plan/master-plan.md).

## Replaced

The local scaffold's Xiaomi stub and manual floor field. On 2026-12-21, the
Ecovacs-only scope, now widened to the ROIDMI EVE.

## Applied

- `README.md` and the root `AGENTS.md` in the bootstrap commit `dcbe3d9`.
- The ROIDMI widening is not applied yet: both files still describe an
  Ecovacs-only app, and the ROIDMI design doc PR comes first
  ([master plan](../plan/master-plan.md)).
