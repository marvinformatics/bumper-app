---
type: decision
title: Schedule editing and a notification when cleaning finishes
updated: 2026-12-21
sources:
  - owner 2026-12-21 "I would like app to be able to configure schedule, and to get a notification once it completes"
  - owner dialog 2026-12-21 "Full: add, edit, delete (Recommended)"
---

# Schedule editing and a notification when cleaning finishes

## Order

2026-12-21: "I would like app to be able to configure schedule, and to get a
notification once it completes"

Dialog 2026-12-21, "What should schedule editing cover?": "Full: add, edit,
delete (Recommended)". The option read: "On/off, time, days of the week, and
what to clean (the whole house or chosen rooms). Each change is sent to the
robot, so schedules keep running with the phone off."

## Reason

The owner wants to manage the robot's schedules from the app and to know when
a cleaning is over without opening it.

## What it means

- Schedule editing is full: add, edit and delete schedules, each with on/off,
  time, days of the week, and what to clean (the whole house or chosen
  rooms).
- Each change is sent to the robot, so schedules run with the phone off.
- The app notifies the owner when a cleaning finishes, through Google push
  from a watcher in this repo ([push notifications](push-notifications.md)).
- Work order: schedule editing comes after the Back fix, then push
  ([manager calls](push-calls.md)).
- The robot's existing schedule stays as it is until the owner changes it
  ([schedule kept](robot-schedule-kept.md)).

## Replaced

Schedules read-only in the app, and the note on
[schedule kept](robot-schedule-kept.md) that schedule editing was not a plan
item. That note was right when the owner chose "Leave it"; this order adds
the feature. It extends the earlier answer, so it is not a conflict.

## Applied

Not yet ([master plan](../plan/master-plan.md)).
