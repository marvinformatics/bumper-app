---
type: decision
title: The next pre-release, v0.1.0-rc.3, waits to bundle the no-go editor with the ROIDMI work
updated: 2026-12-24
sources:
  - owner dialog 2026-12-21 "Wait"
  - owner dialog 2026-12-22 "After the ROIDMI test (Recommended)"
  - owner dialog 2026-12-23 "Publish now (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/16
---

# The next pre-release, v0.1.0-rc.3, waits to bundle the no-go editor with the ROIDMI work

## Order

Dialog 2026-12-21, "The no-go zone editor (#16) is merged. Publish
pre-release v0.1.0-rc.3 with it now?": "Wait". The option read: "Bundle it
with the ROIDMI work later."

Dialog 2026-12-22, "rc.3 is the app update that talks to the hub ... Should
I publish it for Obtainium?": "After the ROIDMI test (Recommended)".

Dialog 2026-12-23, "rc.3 is the app update that brings the hub pairing, both
robots in one app, the map picture in stuck/error alerts, the T9 live trail
and the ROIDMI normal/deep switch. You said to publish it after the ROIDMI
test, which passed today. Publish it now for Obtainium?": "Publish now
(Recommended)".

## Reason

One update on the owner's phone brings the no-go editor and the ROIDMI
support together, as with [rc.2](rc2-after-schedules.md).

## What it means

- The [no-go editor](no-go-editor.md) from
  [#16](https://github.com/marvinformatics/bumper-app/pull/16) is not
  released on its own.
- `v0.1.0-rc.3` comes with the [ROIDMI work](roidmi-feasibility.md) and
  follows the ROIDMI live test, which passed 2026-12-23. The manager
  confirmed with the owner once more, as planned, and the owner said "Publish
  now (Recommended)".
- It brings the hub pairing, both robots in one app, the map picture in
  stuck and error alerts, the T9 live trail and the ROIDMI normal or deep
  switch.
- With the phone paired (2026-12-24), hub step 5, retiring the app's direct
  use of Bumper, is unblocked but not started ([hub](single-gateway.md)).

## Replaced

Nothing.

## Applied

Published 2026-12-23 on the owner's word as the pre-release `v0.1.0-rc.3`:
tag at `f201269`, versionCode 10003, signed with the same EC certificate as
rc.1 and rc.2 ([master plan](../plan/master-plan.md)).

On 2026-12-24 Obtainium on the owner's phone lists `v0.1.0-rc.3` for the
app, with no pending update. After the owner uninstalled and reinstalled
it, rc.3 runs on the owner's phone: "I uninstalled and installed it again.
Works." The phone is paired with the hub: the hub's own log shows one phone
paired from the local network on 2026-12-24.
