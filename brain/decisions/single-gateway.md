---
type: decision
title: One gateway API for the app, the only service reachable from the internet
updated: 2026-12-21
sources:
  - owner 2026-12-21 "Can we make and adapter between bumper and roidmi"
---

# One gateway API for the app, the only service reachable from the internet

## Order

2026-12-21: "Can we make and adapter between bumper and roidmi.... So the app
talks a single protocol.  That becomes the only thing exposed to the internet
and we make it only possible to authenticate over local network.  Bumper and
roidmi are local only"

## Reason

The app talks one protocol for both robots, and the only thing reachable from
the internet is a service that cannot be paired from outside the home.

## What it means

- A gateway sits between the app and both robots: Bumper for the Ecovacs
  robots, and the ROIDMI bridge. The app talks only to the gateway, over a
  single API.
- The gateway is the only service exposed to the internet.
- Bumper and the ROIDMI bridge become local-network only.
- Authentication, the pairing of a phone, is possible only from the local
  network.
- It changes the T9 path too: the app no longer talks to Bumper directly
  ([scope](scope-ecovacs-via-bumper.md)).
- The details are open: the manager is asking the owner follow-up questions.

## Replaced

The ROIDMI's "Behind existing basic auth (Recommended)", owner 2026-12-21,
and the app reaching Bumper directly. The overlap with the basic-auth answer
is open in [conflicts](../conflicts.md).

## Applied

Not yet; the follow-up questions come first
([master plan](../plan/master-plan.md)).
