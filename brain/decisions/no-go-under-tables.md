---
type: decision
title: No-go zones halfway under the two tables, proposed by Claude and confirmed by the owner
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Can you set no go areas benit it"
  - owner dialog 2026-12-21 "Claude proposes, I confirm"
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

A read-only agent is drafting the proposal ([master plan](../plan/master-plan.md)).
