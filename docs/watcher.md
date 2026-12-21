---
title: Watcher
nav_order: 5
---

# Watcher

The watcher is a small Python service in `watcher/`, run next to Bumper in Kubernetes. It listens to the robot's reports on Bumper's MQTT broker and sends the app's push notifications through Firebase Cloud Messaging, to the topic `bumper-cleaning`.

## What it sends

`contract/push/` holds one example of each message: `finished`, `error`, `resumed`, `docking`, `low_battery`, `not_resumed` and `gave_up`. Every value is a string. The watcher's tests build each example exactly, and the app's tests read each one, so a change on either side breaks a test.

A job is followed from its first `clean` report, or from its first `onStats` when that report was missed, until it ends. When the robot heads home (`goCharging`, after `workComplete` or an order from the app), the job is followed back to the dock until `idle`.

- **finished**: a job ended with the trigger `workComplete`, as the robot reports in `onCleanInfo_V2` when it heads home (`goCharging`) or is docked (`idle`). Area and time come from the job's last `onStats`. A job that ends with any other trigger, such as a stop from the app, gets no push, and an unknown trigger or state is logged and changes nothing.
  - `onStats` while the robot heads home starts no job.
  - After a job ends, `onStats` starts a new job only when its `start` is newer than the last job's (or than its end, when it had none). Otherwise it belongs to the job that ended, and is ignored.
  - On the phone, the finish clears that job's problem notification.
- **error**: `onError` reports a code other than `0` or `100`, during a job, on the way back to the dock, or with nothing followed. Each code is sent once per job, even if it clears and comes back, so a flapping error is one push. The one exception is a code already given up: when it comes back after clearing, its error goes out again and the robot is read five minutes later; if it is still on the same job and paused, `not_resumed` goes out, with no resume. Its error goes out again only once until that `not_resumed`: a flapping code reads as `working` at its checks, so however often it comes back it is one more push, and each return is still checked. Each `onError` is taken as the robot's whole current set of codes, so a code missing from it is no longer held. That is the manager's reading, not confirmed on the T9: it is on the next capture's question list. With nothing followed, a code is sent once until the robot reports no error; it carries the last job's id, or `robot` if there was none, and is never retried.
- **resumed**: five minutes after an error during a job, the watcher reads `getCleanInfo_V2`, `getBattery` and `getChargeState` through Bumper's REST API. It sends `clean_V2` `{"act":"resume"}` only when the robot still runs the same job, its state is `clean`, its motion is `pause`, and its battery is at least 20%.
  - A `working` reading means the robot moved on: the error is over. A `working` report over MQTT changes nothing by itself; the reading decides.
  - A `goCharging` motion while the state is still `clean` is a recharge in the middle of the job: the robot moved on by itself, so the error is over too, with no push and no try used. This is the manager's call, not an order from the owner.
  - Any other motion (none, or one the watcher doesn't know) gets `not_resumed`, and so does a robot running another job than the one that stopped.
  - Asked this way, the T9 names its job `cleanState.id`; its `onCleanInfo_V2` reports call the same value `cleanState.cid`. The watcher reads either.
  - A job first seen in its `onStats` takes the id the robot gives, unless that id belongs to a job that already finished.
  - When the robot can't be read, it is read again on the next tick, and that doesn't count as a try. After 30 minutes of failed reads, counted from the first one since the last good reading or cleared error, `not_resumed` goes out instead. The battery is read only after the clean state was, and the charge state only after the battery.
  - The push goes out once the robot took the resume, and names the code that was retried, even when the robot's errors change before Bumper answers. Each error code gets at most two resumes in a job, five minutes apart, so a second, different error in the same job gets its own two. When several codes are active at once, the lowest one not given up is the one retried and named.
  - A robot whose `getChargeState` reads `isCharging: 1` is on its charger and left to it: the error is over, with no push, no try used, and never a resume or a charge order, so the watcher can't pull it off the charger mid-recharge. The charge state is read at each check rather than kept from `onChargeState` reports, so a missed report can't hold the robot on its charger. No `getChargeState` answer was captured; the watcher expects the shape of the `onChargeState` report, with `isCharging` as an integer, a boolean or a numeric string. A request that fails (Bumper unreachable, a timeout) leaves the robot unread. A robot refusing the command, or an answer without such an `isCharging`, counts as not charging, logged once per check, so an odd answer can't stop every retry. This is the manager's call.
- **docking**: the same retry on the way back to the dock. Five minutes after an error there, the robot is read. When its state is `goCharging` and its motion is `pause`, it gets `charge` `{"act":"go"}` instead of a resume, under the same rules: two tries, five minutes apart, the battery at least 20%, and `gave_up` after that.
  - Any other reading gets `not_resumed`, except a `working` motion, which means it is moving home again.
  - No REST answer on the way home was captured. The watcher expects the same shape as the `goCharging` report: `cleanState` with the job's id and its motion.
  - This retry is the manager's reading of the owner's "Any error" answer, not an order from the owner.
- **low_battery**: the robot is stuck on an error with its battery under 20%, so it isn't retried and needs someone. Errors 101 and 115 (low battery) are never retried either; they get only their error push. A new code after this still gets its error push.
- **not_resumed**: when a retry was due, the robot wasn't in the state the retry needs (`clean` and paused, or `goCharging` and paused, on the same job), so it wasn't retried and needs someone. The whole reading (state, trigger, motion, id, battery, charging) is logged, and the job gets no more readings, resumes or charge orders until its errors clear, even for a new code that comes meanwhile: after a `not_resumed` the robot is left to the owner, so the watcher sends it as few commands as it can. This is the manager's call.
- **gave_up**: after both tries, the robot is read once more. When it is still in the same state and paused, `gave_up` goes out. When it is `working`, the error is over; when it is in another state, `not_resumed` goes out instead. A robot that sticks again after both tries is read at once. Each code gets at most one `gave_up` in a job, naming the code and its tries. It ends the retries for every code that came in the same stick, which are not retried after it. A code that arrives while the robot is still paused after both tries, before the last reading, belongs to that stick too; a new code after it gets its error push and its own two tries. This is the manager's call.

The watcher follows one robot: one job at a time, whichever robot reports it. Following a job per robot is left for when a second Ecovacs robot joins Bumper.

The 30-minute limit applies only to retries. A job the robot hasn't reported on (`onCleanInfo_V2` or `onStats`) for 30 minutes gets no more resumes or reads, so a missed end can't lead to a resume later. The job is still followed, though: its errors are pushed, and its end still gets `finished`. The job being followed, its tries and the last jobs notified are kept in `state.json` on the pod's volume, so a restart neither sends a push twice nor resets the tries. An unreadable `state.json` is logged and replaced with an empty one.

Pushes and REST calls run on a worker thread, away from the MQTT client's thread. A push is sent once more after a `401` with a new token, or after a five-second pause on a `5xx` or a network error such as a timeout or a reset connection. A REST call that keeps failing logs a traceback the first time and one line each time after, until it works again. Commands carry the pod's time-zone offset in minutes (`tzm`), from the host's local time. The worker and the five-second tick both beat a heartbeat. `/healthz` also fails when the worker hasn't beaten for 3 minutes or the tick for 1 minute. On `SIGTERM` the watcher stops listening and waits up to 20 seconds for queued pushes to go out.

## Deploying

```sh
kubectl apply -n <namespace> -k watcher
```

The manifests hold no addresses or credentials. Create these first, out-of-band:

- ConfigMap `bumper-watcher-config`:
  - `MQTT_HOST` and `MQTT_PORT`: Bumper's MQTT broker, usually its Service name and `8883`;
  - `BUMPER_API`: Bumper's REST API, for example `http://<bumper service>:8007`;
  - `TZ`, optional: the robot's time zone, such as `Europe/Lisbon`, for the `tzm` the commands carry. Without it the pod runs on UTC.
- Secret `bumper-watcher-secret`:
  - `fcm-key.json`: a service account key of the app's Firebase project, allowed to send messages;
  - `bumper-ca.pem`: Bumper's CA certificate, its `ca.crt`, which holds that single certificate. Never `ca.pem`, which is a bundle, and never a `*.key` file. The broker's certificate is checked against it, but not its name.

The pod runs as a non-root user with a read-only root filesystem, no capabilities and the runtime's default seccomp profile. It mounts no service account token and gets no service environment variables. A headless Service gives the StatefulSet its `serviceName`. The broker accepts the watcher as `bumper-watcher@bumper/watcher` while Bumper's own authentication is off. `GET :8080/healthz` answers 503 once the broker connection has been down for a minute, counted from the moment it was lost (or from the start, if the broker never accepted the watcher), however often the reconnects are refused. A broker that is down when the watcher starts is retried like a lost one; the process doesn't exit. The liveness probe restarts the pod after that.

At start the watcher logs the broker's host and port and `BUMPER_API`, then asks the REST API for Bumper's device list once, on a thread of its own, so a slow answer never delays the broker connection or a stop. It logs how many robots answer, or a warning when the API doesn't answer; either way it goes on, since a robot read that fails later is retried anyway.

## Tests

```sh
python3 -m unittest discover -s watcher -t watcher
```

They need only the standard library. `watcher/fixtures/finished_clean.json` replays a captured T9 clean with made-up ids and times. The service account sign-in uses RS256, the only algorithm Google accepts for service account JWTs.
