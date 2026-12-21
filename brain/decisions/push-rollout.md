---
type: decision
title: Deploy the push watcher, set the app's Firebase release secret, then publish rc.2
updated: 2026-12-21
sources:
  - owner dialog 2026-12-21 "Deploy now (Recommended)"
  - owner dialog 2026-12-21 "Set it for me (Recommended)"
  - owner dialog 2026-12-21 "Publish after both (Recommended)"
  - https://github.com/marvinformatics/bumper-app/pull/12
---

# Deploy the push watcher, set the app's Firebase release secret, then publish rc.2

## Order

Three dialog answers, 2026-12-21. Private details in the questions are
replaced by bracketed placeholders.

- "The push watcher (#12) is merged and main is green. Deploy it to [the
  owner's cluster] now? It would run [next to Bumper]. Its config and Secret
  are created out-of-band: the FCM service-account key from [a local key file
  outside the repo], Bumper's CA, and [the owner's time zone]. It only listens
  to the robot. It sends commands only for the auto-resume and dock retries
  you approved.": "Deploy now (Recommended)". The option read: "A deploy agent
  applies it, checks /healthz and the MQTT connection, and confirms the
  [night-time] clean tonight sends a 'finished' push."
- "To get pushes, the release APK needs the app's Firebase config
  (BUMPER_GOOGLE_SERVICES_B64). Set that release secret from [a local key file
  outside the repo]? It goes straight from the file to GitHub and never
  through the chat.": "Set it for me (Recommended)". The option read: "An
  agent runs base64 on the file and pipes it into gh secret set in the release
  environment."
- "Once the watcher is running and the secret is set, publish pre-release
  v0.1.0-rc.2? It has the Back fix, schedule editing, and push notifications
  (finished, stuck/error, auto-resume results).": "Publish after both
  (Recommended)". The option read: "Release once deploy is healthy and the
  secret is in. Obtainium offers it as an update."

## Reason

Push only reaches the phone when the watcher runs next to Bumper and the
release APK carries the app's Firebase config; rc.2 then brings everything in
one update.

## What it means

- A deploy agent applies the watcher, checks `/healthz` and its MQTT
  connection, and confirms that tonight's scheduled clean sends a "finished"
  push. Its config and Secret are created out-of-band, never in the repo
  ([push notifications](push-notifications.md)).
- An agent sets `BUMPER_GOOGLE_SERVICES_B64` in the `release` environment by
  piping the base64 of the local file into `gh secret set`; the value never
  goes through the chat.
- `v0.1.0-rc.2` is published once the deploy is healthy and the secret is in.
  The owner has already given the word for it; Obtainium offers it as an
  update ([rc.2](rc2-after-schedules.md)).

## Replaced

Nothing. It adds the owner's word on publishing to the
[rc.2 hold](rc2-after-schedules.md).

## Applied

The watcher merged 2026-12-21 as `92a711b`
([#12](https://github.com/marvinformatics/bumper-app/pull/12)), and main is
green. On 2026-12-21 the watcher was deployed and is healthy, the release
secret was set, and `v0.1.0-rc.2` was published as a pre-release
(versionCode 10002, same signing cert, Firebase config included). The
small watcher follow-up,
[#14](https://github.com/marvinformatics/bumper-app/pull/14), merged as
`ed559f1`; the watcher was redeployed from it and is healthy, and its startup
check sees Bumper's REST API with one robot. The "finished" push from
tonight's clean is still to confirm ([master plan](../plan/master-plan.md)).
