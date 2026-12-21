---
type: decision
title: Cleaning-finished notifications through Google push, from a watcher in this repo
updated: 2026-12-21
sources:
  - owner dialog 2026-12-21 "Can't we make Google notification?"
  - owner dialog 2026-12-21 "In the bumper-app repo (Recommended)"
  - owner dialog 2026-12-21 "Yes, try with the key (Recommended)"
  - owner dialog 2026-12-21 "Tonight's [night-time] clean (Recommended)"
  - owner dialog 2026-12-21 "Cleaning finished (Recommended)", "Robot stuck or error (Recommended)"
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

Dialog 2026-12-21, "For the cleaning-finished push, the T9 may not report the
end of a clean the way the libraries expect. Before writing the detection
code, the coding agent wants to watch one real clean on Bumper, read-only: it
would log event names only, with no values, and send nothing to the robot.
How should it get that clean?": "Tonight's [night-time] clean
(Recommended)". The option read: "A temporary listener pod runs [in the
owner's cluster] overnight and is removed after. No robot commands. Results
tomorrow morning."

Dialog 2026-12-21, "Which events should send a push to your phone?": "Cleaning
finished (Recommended)", whose option read "The job ended on its own,
including 'finished with warnings'. Shows area and time.", and "Robot stuck
or error (Recommended)", whose option read "e.g. stuck under a table, brush
tangled, wheel lifted, so you can rescue it. Uses the robot's error events.".
Not chosen: "Stopped by you".

## Reason

The phone sleeps while the robot cleans, so only a push from a server reaches
it in time. The owner already has a Firebase project with FCM set up.

## What it means

- A small watcher runs next to the Bumper server, listens to the robot
  through Bumper, and sends an FCM push when a cleaning ends.
- Two events send a push: a cleaning that finished on its own, including
  "finished with warnings", shown with the area and time; and the robot stuck
  or in error, from the robot's error events, so the owner can rescue it. A
  cleaning the owner stopped sends nothing.
- Before the detection code is written, a temporary listener watches one real
  scheduled clean on Bumper overnight, read-only, sending nothing to the
  robot, and is removed afterwards. The owner approved logging event names
  only; logging values is an open question
  ([conflicts](../conflicts.md)).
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
