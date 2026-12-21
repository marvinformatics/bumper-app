---
type: decision
title: Cleaning-finished notifications through Google push, from a watcher in this repo
updated: 2026-12-21
sources:
  - owner dialog 2026-12-21 "Can't we make Google notification?"
  - owner dialog 2026-12-21 "In the bumper-app repo (Recommended)"
  - owner dialog 2026-12-21 "Yes, try with the key (Recommended)"
---

# Cleaning-finished notifications through Google push, from a watcher in this repo

## Orders

Quotes trimmed where they named another project, the owner's existing
Firebase project, a key path, a cleaning hour or the owner's cluster; each cut
is in brackets.

Dialog 2026-12-21, "How should the phone learn that a clean finished,
including the [night-time] one while the phone sleeps?": "Can't we make Google
notification? We have already set it up for another project".

Dialog 2026-12-21, "Yes, Google push (FCM) works. The plan: a small watcher
next to Bumper [in the owner's cluster], like [a watcher the owner runs
elsewhere], listens to
the robot through Bumper. When a clean ends, it sends an FCM push through your
existing Firebase project [name], so it arrives instantly even at
[night-time]. The app subscribes and shows "Cleaning finished" with the area
and time. Where should the watcher's code live?": "In the bumper-app repo
(Recommended)". The option read: "Like [that watcher] lives in [its own]
repo: the source plus a kustomization in bumper-app (public, no secrets),
deployed with kubectl apply -k. The Secret holding the FCM key is created
out-of-band. The app and the watcher share one push-message format, tested
together."

Dialog 2026-12-21, "The bumper app has to be registered in the [owner's
existing] Firebase project (package com.velo.bumperapp) to get its
google-services.json. May an agent try that with the existing FCM
service-account key?": "Yes, try with the key (Recommended)". The option read:
"Uses the Firebase Management API with [the existing key file]. It only adds
an Android app to the project and changes nothing for [the other project]. If
the key lacks the permission, I give you the 4 console clicks instead."

## Reason

The phone sleeps while the robot cleans, so only a push from a server reaches
it in time. The owner already has a Firebase project with FCM set up.

## What it means

- A small watcher runs next to the Bumper server, listens to the robot
  through Bumper, and sends an FCM push when a cleaning ends.
- The app subscribes and shows "Cleaning finished" with the area and time.
- Pushes go through the owner's existing Firebase project. The app is added to
  it as an Android app, `com.velo.bumperapp`; nothing else in that project
  changes.
- An agent registers the app with the owner's existing FCM service-account
  key through the Firebase Management API. If the key lacks the permission,
  the owner gets the four console clicks instead.
- The watcher's source and its kustomization live in this repo, public, with
  no secrets, deployed with `kubectl apply -k`. The Secret with the FCM key is
  created out-of-band.
- The app and the watcher share one push-message format, tested together.
- The Firebase config and project id stay out of the repo
  ([push and work-order calls](push-calls.md)).
- The root [AGENTS.md](../../AGENTS.md#modules) lists only `app/`; the PR that
  adds the watcher adds it there.

## Replaced

Nothing; it designs the notification part of
[schedule editing and notifications](schedules-and-notifications.md).

## Applied

Not yet ([master plan](../plan/master-plan.md)).
