---
title: Watcher
nav_order: 5
---

# Watcher

The watcher is a small Python service in `watcher/`, run next to Bumper in Kubernetes. It listens to the robot's reports on Bumper's MQTT broker and sends the app's push notifications through Firebase Cloud Messaging, to the topic `bumper-cleaning`.

## What it sends

`contract/push/` holds one example of each message: `finished`, `error`, `resumed`, `low_battery`, `not_resumed` and `gave_up`. Every value is a string. The watcher's tests build each example exactly, and the app's tests read each one, so a change on either side breaks a test.

- **finished**: a job ended with the trigger `workComplete`, as the robot reports in `onCleanInfo_V2` when it heads home (`goCharging`) or is docked (`idle`). Area and time come from the job's last `onStats`. A job that ends with any other trigger, such as a stop from the app, gets no push, and an unknown trigger or state is logged and changes nothing. `onStats` arriving after a job ended starts no new job.
- **error**: `onError` reports a code other than `0` or `100`, during a job or not. Each code is sent once, until the robot reports no error or works again. An error outside a job, such as one on the way back to the dock, carries the last job's id, or `robot` if there was none, and is never resumed.
- **resumed**: five minutes after an error during a job, the watcher reads `getCleanInfo_V2` and `getBattery` through Bumper's REST API. It sends `clean_V2` `{"act":"resume"}` only when the robot still runs the same job, its state is `clean` and it is not `working`, and its battery is at least 20%.
  - Asked this way, the T9 names its job `cleanState.id`; its `onCleanInfo_V2` reports call the same value `cleanState.cid`. The watcher reads either.
  - A job first seen in its `onStats` takes the id the robot gives, unless that id belongs to a job that already finished.
  - When the robot can't be read, it is read again on the next tick, and that doesn't count as a try.
  - The push goes out once the robot took the resume. Each job gets at most two resumes, five minutes apart.
- **low_battery**: the robot is stuck on an error with its battery under 20%, so it isn't resumed and needs someone. Errors 101 and 115 (low battery) are never resumed either; they get only their error push. A new code after this still gets its error push.
- **not_resumed**: when a resume was due, the robot was no longer cleaning (`idle`, `goCharging` and so on), so it wasn't resumed and needs someone. The whole reading (state, trigger, motion, id, battery) is logged.
- **gave_up**: the robot is still stuck five minutes after the second resume, or sticks again after it. A new error code after that, in the same job, still gets its error push.

The 30-minute limit applies only to resumes. A job the robot hasn't reported on (`onCleanInfo_V2` or `onStats`) for 30 minutes gets no more resumes or reads, so a missed end can't lead to a resume later. The job is still followed, though: its errors are pushed, and its end still gets `finished`. The job being followed, its tries and the last jobs notified are kept in `state.json` on the pod's volume, so a restart neither sends a push twice nor resets the tries. An unreadable `state.json` is logged and replaced with an empty one.

Pushes and REST calls run on a worker thread, away from the MQTT client's thread. A push is sent once more after a `401` with a new token, or after a five-second pause on a `5xx` or a network error such as a timeout or a reset connection. The worker and the five-second tick both beat a heartbeat. `/healthz` also fails when the worker hasn't beaten for 3 minutes or the tick for 1 minute. On `SIGTERM` the watcher stops listening and waits up to 20 seconds for queued pushes to go out.

## Deploying

```sh
kubectl apply -n <namespace> -k watcher
```

The manifests hold no addresses or credentials. Create these first, out-of-band:

- ConfigMap `bumper-watcher-config`:
  - `MQTT_HOST` and `MQTT_PORT`: Bumper's MQTT broker, usually its Service name and `8883`;
  - `BUMPER_API`: Bumper's REST API, for example `http://<bumper service>:8007`.
- Secret `bumper-watcher-secret`:
  - `fcm-key.json`: a service account key of the app's Firebase project, allowed to send messages;
  - `bumper-ca.pem`: Bumper's CA certificate. The broker's certificate is checked against it, but not its name.

The pod runs as a non-root user with a read-only root filesystem, no capabilities and the runtime's default seccomp profile. A headless Service gives the StatefulSet its `serviceName`. The broker accepts the watcher as `bumper-watcher@bumper/watcher` while Bumper's own authentication is off. `GET :8080/healthz` answers 503 once the broker connection has been down for a minute, and the liveness probe restarts the pod after that.

## Tests

```sh
python3 -m unittest discover -s watcher -t watcher
```

They need only the standard library. `watcher/fixtures/finished_clean.json` replays a captured T9 clean with made-up ids and times. The service account sign-in uses RS256, the only algorithm Google accepts for service account JWTs.
