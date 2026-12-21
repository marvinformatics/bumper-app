---
type: decision
title: The next pre-release, v0.1.0-rc.2, waits for schedule editing and push
updated: 2026-12-21
sources:
  - owner dialog 2026-12-21 "Wait for schedules"
  - owner dialog 2026-12-21 "Wait for push too"
  - https://github.com/marvinformatics/bumper-app/pull/10
  - https://github.com/marvinformatics/bumper-app/pull/11
  - https://github.com/marvinformatics/bumper-app/pull/12
---

# The next pre-release, v0.1.0-rc.2, waits for schedule editing and push

## Order

Dialog 2026-12-21, "Schedule editing (#11) is merged and main is green at
c36a7cc. Publish pre-release v0.1.0-rc.2 now? It brings the Back fix and
schedule editing. Push notifications are not included: the watcher isn't
merged, and the app's Firebase release secret isn't set, so rc.2 builds with
push off.": "Wait for push too". The option read: "Hold rc.2 until the
watcher merges, is deployed, and the Firebase secret is set, so one update
brings everything."

## Reason

One update on the owner's phone brings everything: the Back fix, schedule
editing and push.

## What it means

- The Back fix from [#10](https://github.com/marvinformatics/bumper-app/pull/10)
  and schedule editing from
  [#11](https://github.com/marvinformatics/bumper-app/pull/11) are not
  released on their own.
- `v0.1.0-rc.2` waits for three things: the watcher merges
  ([#12](https://github.com/marvinformatics/bumper-app/pull/12)), it is
  deployed, and the app's Firebase release secret is set
  ([push notifications](push-notifications.md)). It is cut by the release
  workflow like [rc.1](test-prerelease.md).
- The owner gave the word on 2026-12-21: publish once the deploy is healthy
  and the secret is in ([push rollout](push-rollout.md),
  [signed releases](obtainium-releases.md)).

## Replaced

The owner's earlier answer of 2026-12-21, "Wait for schedules", whose option
read: "Next pre-release comes after schedule editing merges, so fewer updates
on your phone." Schedule editing has merged; the new answer adds push to the
wait.

## Applied

Schedule editing and the watcher merged 2026-12-21 (the watcher as
`92a711b`). Once the deploy was healthy and the secret was in, `v0.1.0-rc.2`
was published as a pre-release the same day: versionCode 10002, same signing
cert, Firebase config included ([master plan](../plan/master-plan.md)).
