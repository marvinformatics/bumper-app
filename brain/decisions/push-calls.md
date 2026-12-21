---
type: decision
title: Calls the manager made for push notifications and the order of work
updated: 2026-12-21
---

# Calls the manager made for push notifications and the order of work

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
