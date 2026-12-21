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
  - owner dialog 2026-12-21 "This should be safe enough"
  - owner 2026-12-21 "For robot stuck.... Can server resume cleaning in 5 minutes?"
  - owner dialog 2026-12-21 "Any error. 2 tries. 5 minutes interval between tries"
  - owner 2026-12-21 "Do a quick area clean now.. Faster this way"
  - owner dialog 2026-12-21 "Skip low battery (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/12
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

Dialog 2026-12-21, on the listener's logging, answered "This should be safe
enough"; see [conflicts.md](../conflicts.md).

2026-12-21: "For robot stuck.... Can server resume cleaning in 5 minutes?"

Dialog 2026-12-21, "Yes, the watcher can resume a stuck clean after 5
minutes. It would send the resume command itself, so it stops being
read-only. Resuming is harmless for a robot that has freed itself or that you
freed, but repeated retries can grind a tangled brush or a hung wheel. How
careful should it be?", with the options "Stuck only, 2 tries
(Recommended)", "Stuck only, 1 try" and "Any error, unlimited": "Any error. 2
tries. 5 minutes interval between tries". The owner chose this over the
recommendation, after the warning that retries can grind a tangled brush or a
hung wheel.

Dialog 2026-12-21, "You chose auto-resume on any error. The push-watcher
review found one case where that backfires: a low-battery stop. Resuming then
sends a nearly dead robot back out, and it can die mid-floor instead of
reaching the dock. Should the watcher skip the resume for low battery (or
under 20% charge) and just push to tell you?": "Skip low battery
(Recommended)". The option read: "Every other error still gets the 2
resumes, 5 minutes apart. For low battery (or <20%), no resume, just a push.
The robot normally heads to the dock to recharge on its own." This amends
the "any error" answer above ([conflicts](../conflicts.md)).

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
- Before the detection code is written, a temporary listener watches real
  cleans on Bumper, read-only, sending nothing to the robot, and is removed
  afterwards. On the owner's "Do a quick area clean now.. Faster this way"
  (2026-12-21), the manager started a small custom-area clean of about
  2 × 1.5 m of open floor for it to capture, so the capture no longer waits
  for the night clean; the listener stays up for that one too. It logs
  payload values (state, stop reason, area, time, error codes) with location
  and identifiers removed; the owner approved that after first approving
  event names only
  ([conflicts](../conflicts.md)).
- What the first capture showed, and how the watcher detects a finished
  clean, is in [how the T9 reports the end of a clean](../concepts/clean-end-detection.md).
- When the robot hits an error during a job, the watcher sends the resume
  command itself, five minutes apart. If the robot is still in error after the
  second try, it pushes "needs you" (`gave_up`). This makes the watcher send
  commands to the robot; it is no longer read-only.
- Manager decision, not an owner order: the tries and the `gave_up` count per
  error code within a job, two tries each, five minutes apart
  ([manager call](push-calls.md)).
- Manager decision, not an owner order: a `gave_up` ends the retries for every
  code that came in with the same stick; codes that arrive while the robot is
  still paused after both tries belong to that stick
  ([manager call](push-calls.md)).
- Manager decision, not an owner order: a given-up code that clears and comes
  back later in the same job gets its error push again, at most once per
  check cycle, and a `not_resumed` check, with no resume
  ([manager call](push-calls.md)).
- Manager decision, not an owner order: after a `not_resumed`, the no-resume
  latch stays on until the job ends ([manager call](push-calls.md)).
- Manager decision, not an owner order: each `onError` report is taken as the
  robot's current set of codes; this is not yet confirmed on the T9
  ([manager call](push-calls.md)).
- A low-battery stop, or any error with the charge under 20%, gets no resume,
  only a push; the robot normally heads to the dock on its own.
- Manager decision, not an owner order: the watcher reads the charge state
  over REST at each check, and a charging robot gets its push only, with no
  resume or "return to dock". A transport failure counts as unread, a robot
  refusal or a malformed answer as not charging; re-reads after an unread are
  capped at 30 minutes, then `not_resumed` ([manager call](push-calls.md)).
- The watcher pushes on the first error, on each resume, and on the give-up
  ("needs you") ([manager call](push-calls.md)).
- Pushes go through the owner's existing Firebase project. The app is added to
  it as an Android app, `com.velo.bumperapp`; nothing else in that project
  changes.
- An agent registers the app with the owner's existing FCM service-account
  key through the Firebase Management API. If the key lacks the permission,
  the owner gets the four console clicks instead. Done 2026-12-21: the app is
  registered and its config file is saved privately, outside the repo.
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

- The watcher is in
  [#12](https://github.com/marvinformatics/bumper-app/pull/12). Its first
  review asked for changes, chiefly resume safety: resume only a live paused
  or errored job, checked over REST right before sending, and a crash-proof
  state file ([master plan](../plan/master-plan.md)).
- Its third review asked for changes. The main one: resume only when the
  robot reports motion "pause" for the same job; any other state gets a "not
  resumed, needs you" push. Also: read the robot before pushing "gave up",
  ignore errors that flap on and off, and make the health checks honest.
- A robot stuck on its way to the dock gets two "return to dock" tries
  instead ([manager call](push-calls.md)).
- Its fourth review asked for changes, with two must-fix bugs: a successful
  resume could lose its push, and finding another job running at the REST
  check sent nothing.
- The low-battery push goes out when the error arrives: codes 101 and 115 get
  it at once, and errors under 20% charge get `low_battery` at the check.
- At the 5-minute check after a non-battery error, a robot recharging
  mid-clean counts as healthy: no extra "needs you" push and no retry
  ([manager call](push-calls.md), [conflicts](../conflicts.md)).
- Its fifth review asked for changes. The two tries count per error code
  within a job, and a charging robot is never resumed or re-docked, only
  pushed ([manager calls](push-calls.md)).
- Its sixth review asked for the per-code `gave_up`, the end of retries for
  codes from the same stick, the push and `not_resumed` check for a given-up
  code that comes back, codes read from each `onError` report, and the charge
  state read over REST at each check ([manager calls](push-calls.md)).
- Its seventh review asked for changes: a returning given-up code pushed at
  most once per check cycle, the rules for an unread or refused charge read,
  codes during a paused robot joining the same stick, and the no-resume latch
  kept until the job ends ([manager calls](push-calls.md)).
- [#12](https://github.com/marvinformatics/bumper-app/pull/12) merged
  2026-12-21 as `92a711b`, and main is green.
- At deploy, the watcher gets the owner's time zone through its ConfigMap.
  The owner approved the deploy and the app's Firebase release secret
  ([push rollout](push-rollout.md)).
- The owner's "One hub service (Recommended)", 2026-12-21: the hub absorbs
  the watcher and auto-resume, so the separate watcher service goes once the
  hub runs ([hub](single-gateway.md)).
