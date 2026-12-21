---
title: Watcher
nav_order: 5
---

# Watcher

The watcher is a small Python service in `watcher/`, run next to Bumper in Kubernetes. It listens to the robot's reports on Bumper's MQTT broker and sends the app's push notifications through Firebase Cloud Messaging, to the topic `bumper-cleaning`.

## What it sends

`contract/push/` holds one example of each message: `finished`, `error`, `resumed`, `low_battery` and `gave_up`. Every value is a string. The watcher's tests build each example exactly, and the app's tests read each one, so a change on either side breaks a test.

- **finished**: a job ended with the trigger `workComplete`, as the robot reports in `onCleanInfo_V2` when it heads home (`goCharging`) or is docked (`idle`). Area and time come from the job's last `onStats`. A job that ends with any other trigger, such as a stop from the app, gets no push, and an unknown trigger or state is logged and changes nothing. `onStats` arriving after a job ended starts no new job.
- **error**: `onError` reports a code other than `0` or `100` during a job. Each code is sent once per job, until the robot reports no error or works again.
- **resumed**: five minutes after an error the watcher reads `getCleanInfo_V2` and `getBattery` through Bumper's REST API. It sends `clean_V2` `{"act":"resume"}` only when the robot still runs the same job (`cleanState.cid`), its state is `clean` and it is not `working`, and its battery is at least 20%. The push goes out once the robot took the resume. Each job gets at most two resumes, five minutes apart.
- **low_battery**: the robot stopped on an error with its battery under 20%. It isn't resumed, since it normally heads to the dock to recharge. Errors 101 and 115 (low battery) are never resumed either; they get only their error push.
- **gave_up**: the robot is still stuck five minutes after the second resume, or sticks again after it. A new error code after that, in the same job, still gets its error push.

A job the robot hasn't reported on for 30 minutes is dropped, so a missed end can't lead to a resume later. The job being followed, its tries and the last jobs notified are kept in `state.json` on the pod's volume, so a restart neither sends a push twice nor resets the tries. An unreadable `state.json` is logged and replaced with an empty one.

Pushes and REST calls run on a worker thread, away from the MQTT client's thread. A push is sent once more after a `401` with a new token, or after a five-second pause on a `5xx` or a lost connection.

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
