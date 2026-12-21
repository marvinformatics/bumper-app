---
type: decision
title: Schedule editing and a notification when cleaning finishes
updated: 2026-12-21
sources:
  - owner 2026-12-21 "I would like app to be able to configure schedule, and to get a notification once it completes"
  - owner dialog 2026-12-21 "Full: add, edit, delete (Recommended)"
  - owner dialog 2026-12-21 "Yes, run it (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/11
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

## Live test of the schedule write

Dialog 2026-12-21, "Schedule editing (PR #11) is built and in review. The
write command comes from a single third-party project, so before relying on
it I'd like one live test on your robot. It adds a disabled test schedule,
reads it back, changes it, reads it back, deletes it and reads it back. Your
[night-time] schedule is never touched, and the robot doesn't move. OK to run
it?": "Yes, run it (Recommended)". The option read: "An agent runs the 6-step
sequence from the laptop through Bumper. If any step's read-back doesn't
match, it stops and deletes the test schedule."

- It runs after #11's review fixes. The robot's existing schedule is never
  touched ([schedule kept](robot-schedule-kept.md)), and the robot does not
  move.
- Any read-back mismatch stops the test and deletes the test schedule.

## Applied

- Schedule editing merged 2026-12-21 in
  [#11](https://github.com/marvinformatics/bumper-app/pull/11), after its
  fifth review and a manager check of the last diff. Its first
  fresh review asked for changes: rooms tied to the schedule's map, a fix for
  overwriting a stale schedule, the wire format for room plans, error paths,
  and accessibility.
- The live test ran on 2026-12-21 and passed: a disabled test schedule was
  added, changed to a single room, re-timed and deleted. The robot accepted
  every write, and its existing schedule was unchanged after every step; the
  manager verified the final state
  ([schedule kept](robot-schedule-kept.md),
  [master plan](../plan/master-plan.md)).
