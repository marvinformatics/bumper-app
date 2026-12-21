---
type: decision
title: No-go zones halfway under the two tables, proposed by Claude and confirmed by the owner
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Can you set no go areas benit it"
  - owner dialog 2026-12-21 "Claude proposes, I confirm"
  - owner dialog 2026-12-21 "A +B is a single table. Merge in a single area."
  - owner 2026-12-21 "T1 and T2 look correct"
  - owner 2026-12-21 "I want to move the no go zone under the table"
  - owner 2026-12-21 "No, I want to move in the other axis"
  - owner dialog 2026-12-21 "Write it"
---

# No-go zones halfway under the two tables, proposed by Claude and confirmed by the owner

## Orders

2026-12-21: "There are 2 table with chairs.  Can you set no go areas benit it.
Half way into the chairs. Robot has the habit of getting stuck if goes all way
in"

Dialog 2026-12-21, "For the no-go zones under the two tables: the robot's map
doesn't show tables (it drives under them), so the exact spots are easiest to
judge on your phone. Who draws them?": "Claude proposes, I confirm". The
option read: "I pull the map from Bumper, render it with two proposed
rectangles from chair-leg obstacle marks, and send you the image. I add the
zones to the robot only after you OK them."

Dialog 2026-12-21, "I've sent you the map with two proposed no-go zones, A
and B… Is that where the two tables are?": "A +B is a single table. Merge in a
single area.  There is another one around [two grid cells of the proposal
image]". The cell labels are left out, since they place the table in the home.

Dialog 2026-12-21, on the redrawn zones T1 and T2: "Merge t1 and T2 into a
single no go zone, then add". The owner then wrote: "Sorry, didn't realized
there is a new map" and "T1 and T2 look correct", which withdrew the merge
answer ([conflicts.md](../conflicts.md)).

2026-12-21: "I want to move the no go zone under the table [on one side of
the home].

I want it to align with the middle of [a piece of furniture]". The side and
the furniture are left out, since they place the table in the home. Asked
which zone, the owner answered on 2026-12-21: "T2".

On the first proposal, which shifted T2 along one axis so its centre sat on
the furniture's middle, the owner answered on 2026-12-21: "No, I want to move
in the other axis".

Dialog 2026-12-21, on the second proposal, "T2 moved [along the other axis]
(new image): same size, its [nearer] edge now on the [furniture]'s middle
line, 32.5 cm further [that way] than today. Note: the dark blob [near one
edge] (likely the table's pedestal) ends up just outside the zone's [far]
edge. Write it?": "Write it". The directions and the furniture are left out,
as above.

## Reason

The robot gets stuck when it goes fully under the two tables with chairs. The
map does not show the tables, so the zones are placed from the chair-leg
obstacle marks and the owner checks them.

## What it means

- An agent reads the map from Bumper, read-only, and renders it with two
  proposed rectangles reaching halfway under the tables.
- The owner gets the image and confirms or corrects it.
- The zones are written to the robot only after the owner's OK.
- The brain records no coordinates and no layout of the home; the proposal
  images stay outside the repo.

## Replaced

Nothing.

## Applied

- First proposal, 2026-12-21: two zones, which the owner said both cover the
  same table.
- Second proposal, 2026-12-21: T1 for that table, merged from the first two,
  and T2 for the second table where the owner pointed. The owner said both
  look correct, so they go in as two separate zones.
- 2026-12-21: T1 and T2 were written to the robot as two separate no-go
  zones and read back; the robot now has five no-go zones
  ([master plan](../plan/master-plan.md)).
- 2026-12-21: the owner asked to move T2 so it lines up with the middle of a
  piece of furniture. The first proposal moved it along the wrong axis; the
  owner approved the second, which keeps T2's size and shifts it 32.5 cm so
  one edge sits on the furniture's middle line.
- 2026-12-21: the new T2 was added to the robot as zone 5 and the old one,
  zone 4, deleted. Read back, the robot has five no-go zones
  ([master plan](../plan/master-plan.md)).
