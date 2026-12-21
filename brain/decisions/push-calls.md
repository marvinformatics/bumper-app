---
type: decision
title: Calls the manager made for push, schedule writes and the order of work
updated: 2026-12-21
---

# Calls the manager made for push, schedule writes and the order of work

Manager decisions, not owner orders, made on 2026-12-21 while planning
[push notifications](push-notifications.md) and
[schedule editing](schedules-and-notifications.md). The owner can change any
of them; that is a new decision, not a conflict.

## The Firebase config stays out of the public repo

- Call: `google-services.json` and the Firebase project id are never
  committed. The build reads the Firebase config from a local file or a CI
  secret; when it is absent, push is off and the app works without it. PR CI
  builds without it, and `release.yml` supplies it from a `release`
  environment secret.
- Reason: the repo is public, and the config names the owner's existing
  Firebase project, which this repo must not reveal.
- Applied: not yet; the app's push PR.

## The order of work

- Call: PR [#10](https://github.com/marvinformatics/bumper-app/pull/10) (Back)
  first, then schedule editing, then the watcher with the app's push. The
  integration tests against a fake Bumper server come after these; the
  watcher's own tests come with the watcher.
- Reason: the owner's latest requests go first, smallest first; the
  integration tests then cover the finished client.
- Applied: the [master plan](../plan/master-plan.md).

## The first real schedule write needs the owner's OK

- Call: the first test of `setSched_V2` on the real robot waits for the
  owner's OK. It adds a disabled test schedule, then changes and deletes it,
  and never touches the robot's existing schedule
  ([schedule kept](robot-schedule-kept.md)).
- Reason: schedule writes are known from a single third-party source; no
  official library implements them.
- Applied: not yet; the schedule-editing PR.

## The overnight listener logs redacted values

Not settled: it goes beyond what the owner approved, so it waits for the
owner ([conflicts](../conflicts.md)).

- Call: the overnight listener logs payload values with location and
  identifiers redacted, not event names only.
- Reason: detecting the end of a clean needs the state and stop-reason
  values, not only the event names.
- Applied: not until the owner answers.
