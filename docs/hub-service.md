---
title: Hub service
nav_order: 8
---

# Hub service

The hub is the Python service in `hub/`, run next to Bumper in Kubernetes. It replaces the watcher's own deploy; the watcher is now its Ecovacs part. This page covers what runs today, after step 3 of the [design](hub.md#steps): the two containers, pairing, tokens, and the public API with the Ecovacs driver and the basic ROIDMI driver.

## Containers

One StatefulSet, `hub`, runs two containers from the same code, `hub/hub.py`:

| Container | Runs | Listens on | Service | Health |
|:----------|:-----|:-----------|:--------|:-------|
| `api` | the [watcher](watcher.md) and the public API, `/api/v1/` | 8080, plain HTTP | `hub`, ClusterIP | `GET :8081/healthz` |
| `lan` | pairing and phone management, `/lan/v1/` | 8443, TLS | `hub-lan`, NodePort `30843`, `externalTrafficPolicy: Local` | `GET :8082/healthz` |

No Service exposes a health port. Each `/healthz` answers 503 only when one of that container's own threads stops beating: in `api` the MQTT loop, the watcher's worker and tick, the ROIDMI poller and the listener; in `lan` its listener. Each container's liveness probe restarts only that container. A broker or a Bumper that is down never fails it, so a Bumper restart doesn't take the public API down: `api`'s answer reports the broker in its body instead, as `connected`, `connecting`, or `down` once it has been unreachable for a minute.

`lan` holds at most 16 connections, and at most 4 from one address, so one device can't lock the others out. Each is cut 20 s after it opened, whatever it is doing; a client over either limit is closed at once. A `Content-Length` that isn't a plain number gets `400` on both listeners, and the public listener drops a connection idle for 10 s.

Both mount the state volume: `lan` writes `phones.json`, and `api` only reads it, again whenever it changed, before each call. `api` records each phone's last use in `usage.json`, at most once a minute per phone.

## Public API

Every call needs `Authorization: Bearer <token>`. A missing, unknown or revoked token gets `401` before anything else, whatever the path. `contract/api/v1/` holds the answers the hub's tests build exactly and the app's tests will read.

- `GET /api/v1/hub`: `{"public_url": ...}`.
- `GET /api/v1/robots`: Bumper's robots, then the ROIDMI when one is configured, each with `id`, `kind` (`ecovacs`, `roidmi`), `name`, `model`, `online` and `capabilities`: `map`, `rooms`, `area`, `spot`, `zones`, `schedules`, `dnd`, `consumables`. The ROIDMI lists `map`, `rooms`, `area` and `spot` only while it has [its map](#roidmi) and map memory is on. When Bumper doesn't answer, `502` with `unreachable`.
- `GET /api/v1/alerts/{id}`: an alert's snapshot, `alert.json`, or `404` with `unknown_alert`. See [Alerts](#alerts).
- Any other path: `404` with `unsupported`. A body over 64 KB gets `413`.

### Robots

Each call below is under `/api/v1/robots/{id}/`, and the hub makes the same Bumper calls the app makes today. An id Bumper doesn't list gets `404` with `unknown_robot`. Each file named is in `contract/api/v1/`.

| Call | Body | Answer |
|:-----|:-----|:-------|
| `GET status` | | `status.json`; `clean.mode` is `auto`, `rooms`, `area` or `other` |
| `POST clean` | `clean_auto_request.json`, `clean_rooms_request.json`, `clean_area_request.json` | the status; `spot` gets `404` |
| `POST pause`, `resume`, `stop`, `dock`, `locate` | | the status |
| `GET settings`, `PATCH settings` | `settings_request.json`, only the keys that change | `settings.json` |
| `GET consumables`, `POST consumables/{name}/reset` | | `consumables.json` |
| `GET map` | | `map.json`, or `404` with `no_map` |
| `GET positions` | | `positions.json`, for polling while the robot works |
| `GET trace?since=n&trace=id` | | `trace.json`, the job's path from point `n` on; see Trace below |
| `GET zones`, `PUT zones` | `zones_request.json` | `zones.json` |
| `GET schedules`, `PUT schedules` | `schedules_request.json` | `schedules.json` |
| `PUT rooms/{room}` | `room_name_request.json`; a blank name removes it | the map's names |
| `POST room-names` | `room_names_request.json`; sets only rooms with no name yet | `room_names.json` |

- **Errors.** A robot that answers with an error gets `409` with `refused`. Bumper down, Bumper failing, or the robot timing out gets `502` with `unreachable`. A bad body gets `400` with `bad_request`.
- **Zones.** The `etag` holds the map id. When the map in use is another one, `409` `changed` with `map_changed`; when the list changed, `zones_changed`.
  - A changed zone is added first and read back. Only then is the old one deleted, if it is still there; zones left out are deleted last.
  - A zone that isn't stored gets `409` `refused` with `zone_not_stored`. A write with an unknown outcome gets `502` with `zones_unknown`.
  - Every zone error carries the list read back and its new `etag`.
  - Only rectangles can be added or changed; other shapes can be kept or deleted. Corners can sit anywhere, since the robot's own zones aren't on the 50 mm cell lines.
  - A new zone is at least 300 mm on each side. A changed zone may keep a side under 300 mm, so a small zone can still move, but no side may shrink below it.
  - A list holds at most 20 zones, and every coordinate is within 20000 mm of the origin. An area to clean has a width and a height, within the same bounds. Each request is checked whole before the first write.
- **Schedules.** The list is sent whole, with the `etag` it was read with, and a stale `etag` gets `409` `changed` with `schedules_changed`.
  - A changed schedule is sent as the robot's own copy with only the changed fields, so the keys the hub doesn't know stay.
  - A new one goes on the map in use, and with no map it gets `409` `refused` with `no_map`.
  - A write with an unknown outcome gets `502` with `schedules_unknown`, carrying the list read back.
- **Trace.** The T9's path in the current job, read from the robot in pages of 200 points, at most 1000 points an answer.
  - Each point is `[x_mm, y_mm, connected]`. `connected` is false where the path breaks off before the point.
  - `start` is the index of the first point sent and `total` the count the robot has. Ask again from `start` plus the points received until it reaches `total`.
  - `trace` is the job's path id. When the robot sends another id, or `since` is past the `total` of the same id, the answer starts again from 0.
  - After point 0, a robot that refuses the read or sends no id gives no new points at the same `since`, so a hiccup never resets the path. A robot that doesn't answer gets `502` with `unreachable`. One answer spends at most 10 s reading pages and sends what it has.
  - With no path, `points` is empty and `trace` is `null`. A bad `since` gets `400`. Only robots listing the `trace` capability have one; the ROIDMI's comes from its [tracker](#roidmi), and without it gets `404` with `unsupported`.
- **Settings.** `network` (SSID, IP, MAC and signal) is read-only, as are `mop_attached` and `volume_max`.
- **Room names.** Names are kept in `rooms.json` on the state volume, by robot, map and room: at most 8 maps a robot, the oldest dropped first, and 128 named rooms a map, with ids and names of at most 64 characters. When `rooms.json` can't be read, the hub answers `500` and leaves the file as it is.

The watcher's pushes carry `robot`, the robot's id.

### Alerts

The pushes that need the owner (`error`, `low_battery`, `not_resumed`, `gave_up` and the ROIDMI's `unreachable`) are alerts. `finished`, `resumed` and `docking` stay as they are.

- **Snapshot.** Before an alert goes out, the hub reads the robot's position as `GET positions` does and keeps it, with the map id, the type, the code and the time, in `alerts.json` on the state volume. `robot_at` is when the robot was at that position, in Unix seconds: the pose's post time for the ROIDMI, the alert's own time for a robot read live, and `null` with no position. It keeps the newest 50 for at most a week. A position it can't read within 5 s is kept as `null`, and the push still goes out. When the alert can't be kept at all, for example on a read-only volume, the push goes out without `alert`.
- **Push.** The push gains only `alert`, the snapshot's random id (`contract/push/error_alert.json`). The floor plan and the position never go through FCM, and no image URL is sent for Google to fetch.
- **Phone.** The app shows the text at once. It then reads the snapshot and the robot's map over this API, draws about 4 × 4 m around the robot, and posts the same notification again, silently, with the picture, the room and square, and `robot_at` as the phone's local time, for example `Kitchen · B10 · at 14:26`. Squares are 1 m, with A1 at the south-west corner of the rooms. When the hub can't answer within 15 s, the position is `null`, or the map changed since, the text stays.
- **ROIDMI.** Its alerts take the same path. The position is the robot's last live pose from the [tracker](#roidmi), read once more when the alert is taken, within 3 s, and only when that pose is the tracker's newest position post and at most 2 minutes old. Otherwise it is `null` and the alert stays text: a `PathAndPos` marks the end of a job, so its position, or a pose from before it, is never shown as where the robot is now. A `PathAndPos` that repeats the last one, with the same session, position and path, is the robot posting it again during the job; it keeps the live pose. After a hub restart there is no last one to compare with, so the first `PathAndPos` still ends the job.
  - An [`unreachable`](roidmi.md#jobs-and-pushes) alert is the exception. Its position is the newest pose posted during the job, whatever its age, since the robot has been silent for at least 10 minutes by then. Its `robot_at` says how old it is. Once the robot answers again, the job's later alerts take only a pose at most 2 minutes old again. After a hub restart, the map's use rests on the map memory last read from the robot.
  - The robot's log holds its pose on several kinds of line, some only while cleaning. Read from all of them, 13 measured minutes of a room clean gave a post every 5 s at the median, with 90% of the gaps 14 s or less and the longest 43 s. 2 minutes covers that with room for the hub's read. The alert says nothing about the pose's age, so the robot can have driven on for up to that long from where the picture rings it.

### ROIDMI

The hub speaks miio to the ROIDMI itself, as the [ROIDMI driver](roidmi.md#miio-client) describes. Calls it doesn't cover yet get `404` with `unsupported`. Those include the map routes and the room-name routes while the map capabilities are off.

| Call | Body | Answer |
|:-----|:-----|:-------|
| `GET status` | | `roidmi_status.json`; `clean.mode` is `auto` (task 1, or 9 for a double clean), `rooms` (8), `area` (2), `spot` (4) or `other` |
| `POST clean` | `clean_auto_request.json`, `clean_rooms_request.json`, `clean_area_request.json`, or `{"mode": "spot", "spot_mm": [x, y]}` | the status |
| `POST pause`, `resume`, `stop`, `dock` | | the status |
| `GET settings`, `PATCH settings` | `roidmi_settings_request.json`, only the keys that change | `roidmi_settings.json` |
| `GET map` | | the [map model](hub.md#map-model) from the robot's newest map upload, or from the static map without the tracker, `live` false; `robot_mm` from the tracker |
| `GET positions` | | `roidmi_positions.json`: the dock from the map and the robot from the tracker, below |
| `GET trace?since=n&trace=id` | | `roidmi_trace.json`, the path the tracker last got, paged as for the T9 |
| `PUT rooms/{room}`, `POST room-names` | as for the T9 | the map's names, kept in the hub only |

- **The robot's map.** With the [tracker](#roidmi) set, the map is the robot's own, from its newest map upload, and the map file isn't read; [roidmi.md](roidmi.md#tracker) gives the format. `GET /api/v1/robots` gives the ROIDMI a `map` of the upload's `id` and `saved_at`, its post time in Unix seconds, or null until an upload is read. The grid is cut to its known cells. Rooms are the robot's room cells on its floor, named as below, its no-go zones are listed read-only, and the dock is its charger's pose. Rooms of another map id or frame than the grid's, and the rooms and zones of an `AreaSetting` that can't be read, are left out and logged. An upload is inflated to at most about 30 MiB before its tar is read. A map without rooms, such as one the robot starts while map memory is off, lists no `rooms` capability, and a room clean gets `400`, with nothing sent; whole-home cleans need no map.
- **Static map.** Without the tracker, the hub reads the map file once downloaded from the cloud, at `ROIDMI_MAP_FILE`, or `roidmi-map.gz` on the state volume, and reads it again when it changes. `GET /api/v1/robots` gives the ROIDMI a `map` of the file's `id` and `saved_at` (its modified time, in Unix seconds), or null without a readable file, so a stale file can be seen: the robot can't be asked which map it holds, and only the tracker's uploads tell. Rooms are the map's room cells, drawn as cells 4 and up. A room's name is the hub's, or the map's own until the hub has one. The map's no-go zones are listed read-only, with `editable` false. Its deep-clean areas, and no-go kinds whose mapping isn't proven, are left out.
- **Map memory.** The poll reads map memory (13.5). While it is off, or not read yet, the map capabilities are left out, and the map routes and map cleaning get `404` `unsupported`. The same holds after it goes from off to on, since the robot may have started a new map: until the tracker reads a map upload posted later, or, without the tracker, until the map file is replaced with one saved later. The hub keeps that change in its state, so a restart doesn't forget it.
- **Tracker.** With `ROIDMI_TRACKER_URL` set, the hub reads the robot's newest uploads from the LAN tracker it posts to, as [roidmi.md](roidmi.md#tracker) describes. It never asks the robot.
  - A background thread reads the tracker's listing every 20 s, and fetches a position or map upload only when the listing names a newer one. Each read has a 5 s timeout and at most 15 s in all, follows no redirect and uses no proxy. Requests read only what it kept, so a slow or down tracker never holds one up; the last position and map stay until new ones are read. An upload that can't be decoded is logged and skipped until a newer one is posted.
  - `positions` and `trace` carry `posted_at`, when the robot posted the position, in Unix seconds, and `cadence_s`, 60: without live poses the robot moves on the map in steps of up to a minute, with them in steps of about 5 s, and the hub doesn't smooth them. A position older than 5 minutes is left out, as `null`, with no trail.
  - The position is the newest post, a live pose or a `PathAndPos`. A live pose moves the robot only: the trail and its `trace` stay those of the last `PathAndPos`, and with only live poses there is no trail.
  - The trail is the upload's path, all `connected`, with its clean's session id as `trace`. When an upload of the same clean doesn't continue the last one's path, `trace` gets a suffix, such as `1700000100.1`, so the app starts the trail again. The ROIDMI lists `trace` while the tracker is set.
  - Each map upload carries the robot's map id, at the end of its `Grid.map`, and map cleans send that id with the upload's rooms. Until an upload is read, after the hub starts, the map capabilities are left out and the map routes and map cleans get `404` `unsupported`, with nothing sent.
  - Alerts carry only a recent live pose, as [Alerts](#alerts) says; without one, the push stays text.
- **Map cleaning.** `rooms` cleans the map's rooms in the order given. `area` cleans one rectangle. `spot` cleans a 1.6 m square around the point. Each goes to action 14.1 with the map's id. Until `ROIDMI_MAP_CLEANING` is `true`, each gets `409` `refused` and nothing is sent; see [First writes](roidmi.md#first-writes).

- **Values.** `fan` is `off` (mop only), `quiet`, `standard`, `max` or `max_plus`; `mode` is `sweep`, `mop` or `sweep_and_mop`; `water` is `off`, `low`, `medium`, `high` or `ultra`. `double_clean` (8.20) is `true` or `false`, or `null` while unread; with it on, the robot runs a whole-home clean as a double clean, though the hub always starts it as task 1. `mop_attached` and `firmware` are read-only.
- **Errors.** `refused` and `unreachable` as above. An action or a write whose outcome the robot never confirmed gets `502` `unreachable` with the detail `outcome_unknown`; after an action it carries the status read back, when there is one. An action the robot accepted, whose status can't be read after it, answers `200` with `activity` `unknown` and no readings, so the app doesn't send it again. A call that waits more than 5 s behind another gets `503` with `busy`.
- **Faults.** Only the public spec's fault codes, 1 to 25, count as errors, in `errors` and in pushes. Other codes the robot reports there are logged and ignored.
- **Listing.** When Bumper doesn't answer, `GET /api/v1/robots` still lists the ROIDMI, and leaves the Ecovacs robots out.
- **Online.** The robot is online while its last poll answered within a minute.
- **Pushes.** `finished`, `error` and `low_battery` carry `robot` and go out only while `ROIDMI_PUSHES` is `true`; otherwise each is only logged.
- **Auto-resume.** Five minutes after an error the hub checks the robot, as the [ROIDMI driver](roidmi.md#auto-resume) describes. While `ROIDMI_RESUME` is off, the hub only logs what it would have done and sends no action or push.

## Pairing and phones

On `https://<lan-name>:30843`, every call carries the pairing username and password as HTTP Basic auth. `contract/lan/v1/` holds the examples.

- `POST /lan/v1/pair` with `{"phone": "<name>"}` (1 to 64 characters) answers `201` with `token`, `phone_id` and `public_url`. The token is 32 random bytes, base64url; the hub keeps only its SHA-256.
- `GET /lan/v1/phones` lists each phone's id, name, pairing time and last use.
- `DELETE /lan/v1/phones/<id>` revokes one phone: `204`, or `404` for an unknown id.

The checks, in order:

1. **Source.** A client outside `LAN_CLIENTS`, or inside `LAN_DENY`, is closed before TLS. With `LAN_CLIENTS` empty, everyone is.
2. **Backoff.** Per client address, before any password check: from the third failed login in a row, `429` with `Retry-After`, 1 s and doubling up to 15 minutes. A success starts the count over. Pairing, listing and revoking share it. An address with a check already running gets `429` too, so one address holds at most one check.
3. **Password.** bcrypt runs on two threads, for every login, even with a wrong username. A login that waits more than 5 s for one gets `503`, which doesn't count as a failure.

Each pairing, failed login, listing and revocation is logged with the address and the username, or `unknown` when it doesn't match. The password and the token never are.

**Break-glass**, without the password or the network:

```sh
kubectl exec hub-0 -c lan -- python /app/hub.py phones
kubectl exec hub-0 -c lan -- python /app/hub.py revoke <phone id|all>
```

## Deploying

```sh
kubectl apply -n <namespace> -k hub
```

The manifests hold no addresses, hostnames or credentials. Create these first, out-of-band:

- ConfigMap `hub-config`:
  - `MQTT_HOST` and `MQTT_PORT`: Bumper's MQTT broker, usually its Service name and `8883`;
  - `BUMPER_API`: Bumper's REST API, for example `http://<bumper service>:8007`;
  - `PUBLIC_URL`: the public API's address, given to each phone when it pairs;
  - `LAN_CLIENTS`: the home subnets, comma-separated CIDRs;
  - `LAN_DENY`: the nodes' addresses and the cluster's pod and service ranges, comma-separated CIDRs;
  - `ROIDMI_HOST`, optional: the ROIDMI's LAN address. Without it, or without its token, the hub runs without the ROIDMI;
  - `ROIDMI_ID` and `ROIDMI_NAME`, optional: its id in the API, `roidmi` by default, and its name;
  - `ROIDMI_PUSHES`: `true` to send its pushes; anything else, or unset, only logs them;
  - `ROIDMI_RESUME`: `true` to let the hub resume the ROIDMI after an error; anything else, or unset, only logs the check. It stays off until each resume action has passed its live test;
  - `ROIDMI_MAP_CLEANING`: `true` to send room, area and spot cleaning to the ROIDMI; anything else, or unset, refuses them. It stays off until each has passed its live try;
  - `ROIDMI_MAP_FILE`, optional: where the ROIDMI's downloaded map file is, for example a mounted Secret or ConfigMap; `roidmi-map.gz` on the state volume by default. The file is the owner's floor plan, so it is never committed;
  - `ROIDMI_FIRMWARE`, optional: the firmware version to use when the robot answers its firmware property (1.4) empty, as some units do. A version the robot reports always wins;
  - `TZ`, required: the robot's time zone, such as `Europe/Lisbon`, for the `tzm` every command carries; `api` gets it through `envFrom`. Without it the pod runs on UTC, and the robot reads its schedules and do not disturb an offset off.
- Secret `hub-secret`:
  - `fcm-key.json`: a service account key of the app's Firebase project, allowed to send messages;
  - `bumper-ca.pem`: Bumper's CA certificate, its `ca.crt`, which holds that single certificate. Never `ca.pem`, which is a bundle, and never a `*.key` file. The broker's certificate is checked against it, but not its name;
  - `pair-user` and `pair-hash`: the pairing username and its bcrypt hash;
  - `roidmi-token`, optional: the ROIDMI's 32-hex-digit miio token. The hub never logs it.
- Secret `hub-roidmi-tracker`, optional: `url`, the ROIDMI tracker's address as the cluster reaches it, such as `http://<tracker service>.<namespace>.svc:<port>/`. `api` gets it as `ROIDMI_TRACKER_URL`. Without it the ROIDMI has no position and no trace. The hub never logs it.
- A TLS Secret, `tls.crt` and `tls.key`, whose certificate covers `<lan-name>`. The manifest names it `hub-tls`. The owner points it at the existing wildcard certificate's Secret, by patching the `tls` volume's `secretName` in their deploy overlay as the [example](#overlay) does, so no second certificate is issued. `lan` is the only container that mounts it, without `subPath`, so the kubelet's update on renewal reaches the container, and `lan` loads the new files at the next connection.
- The node label `bumper-app/hub=true`, on the node that receives the LAN traffic.

`api` mounts only `fcm-key.json`, `bumper-ca.pem` and `roidmi-token`; `lan` gets only the pairing username and hash, and the certificate. Both run as a non-root user with a read-only root filesystem, no capabilities and the runtime's default seccomp profile, with no service account token and no service environment variables.

### Overlay

`deploy/hub-example/` is a kustomize overlay on `hub/`, which adds what the base leaves to each home:

- `kustomization.yaml`: the namespace, `hub-example`;
- `ingress.yaml`: an Ingress for the public listener only, `/api/` on the `hub` Service. The LAN listener never goes in an Ingress;
- `tls-secret.yaml`: points the `tls` volume at an existing TLS Secret, such as a wildcard certificate's, in place of `hub-tls`.

To use it, copy the folder into your own deploy repo and fill in the placeholders:

- the namespace;
- the hostname, `hub.example.com`, twice in `ingress.yaml`;
- the TLS Secret, `example-tls`, in both files;
- the Ingress class, if it isn't `traefik`.

Then point its first resource at this repo, pinned to a commit, so no code is copied:

```yaml
resources:
  - https://github.com/marvinformatics/bumper-app//hub?ref=<commit sha>
  - ingress.yaml
```

Apply it with `kubectl apply -k <your folder>`. CI builds both `hub/` and the example with `kubectl kustomize`.

The watcher and the hub never run together: delete the `bumper-watcher` StatefulSet first, and copy its `state.json` to the hub's volume.

## Tests

```sh
python3 -m venv <venv>
<venv>/bin/pip install --require-hashes -r hub/requirements.txt
<venv>/bin/python -m unittest discover -s hub -t hub
```

The TLS tests make throwaway EC certificates with the `openssl` command, and connect from `127.0.0.2` as a refused source.
