---
title: Hub (design)
nav_order: 6
---

# Hub: design

A design. Nothing on this page is built yet.

Today the app talks straight to Bumper, through the basic-auth sidecar that publishes Bumper's web UI and REST API, and a separate watcher sends the pushes. This page replaces both with one hub service:

- The app speaks one versioned API, to the hub only.
- The hub drives every robot: the Ecovacs robots through Bumper, and the ROIDMI EVE through miio ([ROIDMI driver](roidmi.md)).
- The hub's public API is the only thing published to the internet. Bumper, its web UI and the ROIDMI stay on the local network.
- A phone pairs once, on the local network only, and gets its own token. The token then works from anywhere.

## Hub service

- **Code and pod.** A Python service in `hub/`, which replaces `watcher/`; the watcher's files move there with `git mv`. It runs as a StatefulSet, `hub`, with one replica, a volume for its state, and two containers built from the same code:
  - `api` runs the drivers, the pushes and the public listener.
  - `lan` runs only the LAN listener: pairing and phone management. It is the only container that mounts the TLS certificate, so the wildcard key never sits in the internet-facing process.
  - The two share `phones.json` through the volume: `lan` writes it, and `api` only reads it.

  Both containers have the watcher's hardening: non-root, read-only root filesystem, no capabilities, the default seccomp profile, and no service account token.
- **Placement.** A `nodeSelector` on a node label pins the pod to the node that receives the LAN listener's traffic, the same node Traefik and Bumper run on. The cluster puts that label on the node out-of-band, so the repo names no node.
- **Drivers.** Each driver sits behind one robot interface:
  - `robots()`, `status()`, `capabilities()`;
  - `clean(...)`, `pause()`, `resume()`, `stop()`, `dock()`, `locate()`;
  - `settings()`, `set(...)`, `map()`, `zones()`, `set_zones(...)`, `schedules()`, `set_schedules(...)`.

  A driver raises `Unsupported` for anything outside its capabilities.
- **Ecovacs driver.** It does everything the app does through Bumper today:
  - status, and every clean mode: auto, rooms, custom area;
  - rooms and the map;
  - no-go editing, with the add, verify, then delete order, and the stale and map-changed checks;
  - schedules, settings, consumables and the controls.

  It talks to Bumper's REST API and MQTT broker inside the cluster, as the watcher does. The app's Bumper parsing moves to Python with the same behaviour: the LZMA map pieces, the room and zone subsets, and the schedule wire format. The app's current fixtures become the driver's test fixtures, with made-up values, so the port is checked against what the app already handles.
- **Watcher logic.** The watcher's code moves in with its behaviour unchanged:
  - the clean-end and error detection;
  - the pushes;
  - auto-resume: two tries, five minutes apart, no resume on low battery;
  - `state.json`.

  Its tests and `contract/push/` come along. The same rule applies to both robots; see the [ROIDMI driver](roidmi.md#auto-resume) for that robot's details.
- **Never both.** The watcher and the hub never run at the same time. Two would mean duplicate pushes, two auto-resumers, and a clash on the MQTT client id. The deploy that first starts the hub stops the watcher first; see [Rollout](#rollout).
- **Threads.** In `api`, the MQTT client, the ROIDMI poller, the push worker and the listener each run on a thread of their own. As in the watcher, pushes and robot calls run off the listener thread.
- **Health.**
  - Each container's `GET /healthz` runs on its own port that no Service exposes. It checks only that container's threads.
  - The liveness probe restarts a container only when those threads stop. A robot that is away or asleep never restarts the hub.
  - Robot reachability shows in the API, per robot, as `online` and `read_at`.
- **Manifests.** They are in the repo (`hub/`, applied with `kubectl apply -k hub`), with no address, hostname or secret:
  - the StatefulSet;
  - the `hub` and `hub-lan` Services, with `hub-lan`'s fixed `nodePort: 30843`.

  These are created out-of-band:
  - the ConfigMap `hub-config` and the Secret `hub-secret`;
  - the node label;
  - the Ingresses, which carry hostnames.

  `hub-config` and `hub-secret` hold:
  - Bumper's addresses and the CA, as the watcher has today;
  - the ROIDMI's address and token;
  - `TZ`, the FCM key, and `PUBLIC_URL`;
  - the LAN listener's address rules;
  - the pairing username and bcrypt password hash, copied from the Bumper basic-auth Secret;
  - `ROIDMI_PUSHES`, off by default (see [Pushes](#pushes)).

## App API

There are two listeners, each in its own container with its own Service:

| Listener | Container, port | Service | Reached from | Serves |
|:---------|:----------------|:--------|:-------------|:-------|
| Public | `api`, 8080, HTTP | `hub`, ClusterIP | the tunnel and the in-home Traefik, through the hub's Ingress | `/api/v1/` only, every call with a token |
| LAN | `lan`, 8443, TLS | `hub-lan`, NodePort 30843 | the home network only | pairing and phone management, `/lan/v1/` |

The `/lan/v1/` paths don't exist in the `api` container, so no Ingress path or tunnel route can reach them.

### `/api/v1/`

JSON. Every call carries `Authorization: Bearer <token>`.

- **No token, or an unknown one.** The call gets `401`. Every tunnel request reaches the hub from cloudflared's address, so a per-address limit would let anyone lock the owner out. There is no throttle on `401`s, and a valid token is never throttled. Guessing a 256-bit token is not a practical attack.
- **Revocation.** `api` checks `phones.json` for changes before each call, so a revocation takes effect at once.

| Call | Does |
|:-----|:-----|
| `GET /api/v1/hub` | the hub's `public_url`; the app follows it when it changes |
| `GET /api/v1/robots` | every robot: `id`, `kind` (`ecovacs`, `roidmi`), name, model, online, and its `capabilities` |
| `GET /api/v1/robots/{id}/status` | activity, battery, charging, errors, the current clean's area and time, when it was read |
| `POST /api/v1/robots/{id}/clean` | `{"mode": "auto" \| "rooms" \| "area" \| "spot", ...}` |
| `POST /api/v1/robots/{id}/{pause,resume,stop,dock,locate}` | the controls |
| `GET`, `PATCH /api/v1/robots/{id}/settings` | fan, water, mode, volume, do not disturb and the robot's own switches; a `PATCH` sends only what changes |
| `GET /api/v1/robots/{id}/consumables`, `POST .../consumables/{name}/reset` | consumables |
| `GET /api/v1/robots/{id}/map` | the [map model](#map-model) |
| `GET /api/v1/robots/{id}/positions` | the robot and the dock, for polling while the robot works |
| `GET`, `PUT /api/v1/robots/{id}/zones` | the whole no-go list, with the `etag` of the list it was edited from |
| `PUT /api/v1/robots/{id}/rooms/{room}` | a room's name |
| `POST /api/v1/robots/{id}/room-names` | the one-time upload of the names a phone kept, see [Migration](#app) |
| `GET`, `PUT /api/v1/robots/{id}/schedules` | schedules, with an `etag` |
| `GET /api/v1/robots/{id}/history` | the cleaning log |

- **Capabilities.** A capability is a name from a fixed list, such as `map`, `rooms`, `area`, `spot`, `zones`, `walls`, `schedules`, `dnd`, `consumables` or `history`. The app shows only what a robot lists.
- **Writes.** Each write answers with the robot's state read back afterwards.
- **Errors.** Errors are `{"error": "<code>", "detail": ...}`:
  - `unreachable` (`502`): the outcome of a write is unknown, and the app says it may have been made;
  - `refused` (`409`): the robot answered with an error;
  - `changed` (`409`): the robot's list changed since the app read it;
  - `busy` (`503`);
  - `unsupported` (`404`).
- **Room names.** Names live in the hub, shared by every phone, and neither robot has a name written to it.

### Map model

The hub sends one neutral map, whatever the robot. The T9's live map and the ROIDMI's static map both fit it:

```json
{
  "map": "m-1",
  "cell_mm": 50,
  "origin_mm": [-20000, -20000],
  "width": 4,
  "height": 3,
  "cells": "AAEBAQIEBAEBAgMC",
  "rooms": [{"id": "1", "name": "Room 1", "center_mm": [-19900, -19900]}],
  "zones": [{"id": "z-1", "kind": "no_go", "polygon_mm": [[-20000, -20000], [-19900, -20000], [-19900, -19900], [-20000, -19900]], "editable": true}],
  "zones_etag": "m-1:3f2a9c0d1e4b5a67",
  "dock_mm": [-19950, -19950],
  "robot_mm": null,
  "live": false
}
```

- **Cells.** `cells` is one byte per cell, row by row, in base64:
  - `0` unknown;
  - `1` floor;
  - `2` wall;
  - `3` carpet, which stays carpet inside a room. The ROIDMI never sends it;
  - `4` and up, a room's floor, as its index in `rooms` plus 4.
- **Coordinates.** Every coordinate is in mm, in the robot's own frame. The app draws the map from this and keeps its own geometry code.
- **Cell lines.** `origin_mm` is always a multiple of `cell_mm`, since the app lays every map on one grid of cells from 0. The T9's map is already on it. The ROIDMI's corner can sit a few mm off, so the hub moves it to the nearest line, at most half a cell. Room centres follow the moved cells; the robot, the dock, the trail and the zones stay as measured.
- **T9.** For the T9, the hub assembles Bumper's map pieces into these cells, as the app does today. Row 0 is the lowest y, and the frame is cropped to the cells the robot has seen.
- **Zones etag.** `zones_etag` is the `etag` a `PUT .../zones` needs.
- **Zone kinds.** `kind` is `no_go`, `no_mop` or `wall`. `editable` is false for a zone the editor can't move or resize, such as a T9 zone that isn't a rectangle.
- **The ROIDMI's map.** Its map is static: `live` is false and `robot_mm` is null.

### Contract

`contract/api/v1/` holds one example of each request and each response, in the style of `contract/push/`:

- **Hub tests:** the hub's tests build each response example exactly from driver fixtures.
- **App tests:** the app's tests parse each one, and send each request example.
- **Breaking changes:** a change on either side breaks a test. A breaking change needs `/api/v2/`.

`contract/push/` stays, with each push gaining a `robot` field.

## Auth

The username and password are the control. Reaching the LAN listener only from home is defence in depth.

### Pairing

1. At home, the phone opens `https://<lan-name>:30843`, where `<lan-name>` is a LAN-only name under the home domain. It is never a bare IP, so the certificate's hostname check works.
2. It sends a username, a password and a phone name: `POST /lan/v1/pair`.
3. The hub checks them against the same credentials the Bumper basic-auth sidecar uses today:
   - The username and the bcrypt hash of the password come from a copy in `hub-secret`. The hub never stores or logs the plain password.
   - The check uses the `bcrypt` package, pinned by hash. At cost 14 a check takes about a second, so checks run on a pool of two worker threads, off the listener thread. A request that waits more than 5 s for a worker gets `503`.
4. The hub answers once with:
   - a new token: 32 random bytes from `secrets`, base64url;
   - a phone id;
   - the public URL.
5. The token is never shown again, and never logged.

### Limits and logging

- **Backoff.** Failed logins are counted per client address. From the third failure in a row, that address must wait before its next try: 1 s, doubling, up to 15 minutes. A success resets it. The backoff answers `429` with `Retry-After`.
- **Shared limiter.** Pairing, listing phones and revoking share the same limiter. Other addresses keep working, so nobody can lock the owner out with a global lock.
- **Logging.** Each pairing, failed login, listing and revocation is logged with:
  - the username if it matches, otherwise `unknown`;
  - the phone's name and id;
  - the client address;
  - the time.

  The password and the token are never logged.

### Source check

The `lan` container answers only clients inside the client subnet set in `hub-config`, the home Wi-Fi and LAN. Even inside that subnet, it refuses:
- the nodes' own addresses;
- the cluster's pod and service ranges.

`externalTrafficPolicy: Local` keeps the client's address, and the pinned node is the one the traffic arrives on.

### Tokens

- **Storage.** The hub stores, per phone:
  - the SHA-256 of the token (enough for a 256-bit random secret, with no need for a slow hash);
  - the phone's id and name;
  - when it was paired.

  They are kept in `phones.json` on the shared volume, mode 600, written atomically by `lan`. `api` keeps "last used" in a file of its own, so only one container writes each file.
- **Checks.** Each check compares the hashes in constant time.
- **Management.** On the LAN listener only, with the username and password:
  - `GET /lan/v1/phones` lists the phones;
  - `DELETE /lan/v1/phones/{id}` revokes one at once.

  The app's Settings offers both when the phone is at home.
- **Lost phone.** A lost phone's token works until it is revoked, and revoking works only from home, as decided ("LAN only"). It needs the username and password, not a paired phone, so any device at home can do it.
- **Break-glass.** `kubectl exec hub-0 -c lan -- python /app/hub.py phones` lists the phones, and `... revoke <id|all>` revokes, without the password or the network.
- **No RSA.**
  - Tokens are random bytes, not signed tokens, and the password is checked against a bcrypt hash.
  - The LAN listener's certificate is ECDSA P-256 (see [Network](#network)).
  - FCM sends still sign their Google sign-in with RS256, because Google accepts nothing else for service account JWTs. That is the watcher's existing exception, unchanged.

### On the phone

- **Token storage.** The token is encrypted with AES-256-GCM, under a key generated in the Android Keystore that can't leave it. Only the ciphertext is kept in the app's preferences. The preferences file is excluded from cloud backup and device transfer, so the token never leaves the phone.
- **Back to pairing.** The app goes back to pairing on either of these, after dropping the stored ciphertext:
  - a token the hub no longer knows: a `401` with the hub's own `{"error": "unauthorized"}` body, so a `401` from anything in front of the hub never unpairs;
  - a Keystore key that is gone or invalidated, or a stored token that isn't valid ciphertext, for example after a restore.

  Any other Keystore failure keeps the ciphertext, says so, and tries again at the next start.
- **The current app.** It keeps a Bumper URL, user and password. The hub version keeps them until the phone pairs, so an update installed away from home never cuts the app off; pairing drops them, and picking a Bumper robot drops the pairing.

## Network

| Service | Today | With the hub |
|:--------|:------|:-------------|
| Bumper REST, MQTT, web UI | REST and web UI public through the basic-auth sidecar, MQTT LAN only | LAN and cluster only; the sidecar and its Ingress are removed at step 5; the web UI stays on its LAN port |
| ROIDMI | LAN | LAN; the hub alone speaks miio to it |
| Hub public API | — | a second hostname from step 1; the public hostname from step 5 |
| Hub LAN listener | — | NodePort 30843, never in any Ingress |

### Why the LAN listener has no Ingress

The cluster's cloudflared config watcher publishes every Ingress it finds. So the hub's Ingresses point only at the `hub` Service, and the LAN listener is a NodePort.

- **Name resolution.** At home, the router's DNS sends every name under the domain to the node. Outside, `<lan-name>` doesn't resolve, and the tunnel has no route for it.
- **Certificate.** The `lan` container mounts the cert-manager Secret of the wildcard certificate directly; it holds no copy. It reloads its TLS context when the mounted files change, which the kubelet does on renewal. The app trusts the certificate with no pinning.
- **RSA.** The wildcard certificate is RSA 2048 today (cert-manager's default). It moves to ECDSA P-256 (`privateKey.algorithm: ECDSA`) as a prerequisite.
- **Other options.**
  - A Traefik `IngressRoute` would also avoid the watcher, since it isn't an `Ingress`. But Traefik's load balancer replaces the client address, so there would be no source check.
  - A bare node address with a self-signed certificate would need pinning in the app.

## Rollout

Every cluster change is tied to a step. Bumper's public route stays as it is until the app no longer needs it, so the current app keeps working until step 5.

| Step | Cluster changes, made outside this repo |
|:-----|:----------------------------------------|
| Before 1 | The wildcard certificate is reissued as ECDSA P-256. |
| 1 | In order: stop and delete the `bumper-watcher` StatefulSet; copy its `state.json` to the hub's volume; then apply the hub. Also:<br>- create `hub-config` and `hub-secret`, with the watcher's values plus the user and bcrypt hash from `bumper-auth`;<br>- label the node;<br>- open the NodePort;<br>- add an Ingress for a second hostname, with its Cloudflare CNAME, pointing at the `hub` Service;<br>- set `PUBLIC_URL` to that hostname;<br>- restart the cloudflared pod. |
| 3 | The ROIDMI's address and token are added to `hub-config` and `hub-secret`. |
| 5 | Once the new app is installed and paired:<br>- the public hostname's Ingress swaps from `bumper-web` to the `hub` Service, and the CNAME stays;<br>- the basic-auth sidecar, the `bumper-web` Service and `bumper-auth` are removed;<br>- `PUBLIC_URL` moves to the public hostname, and the cloudflared pod is restarted;<br>- the owner turns on `ROIDMI_PUSHES`. |
| After 5 | Once the app shows that it has followed `public_url`, the second hostname's Ingress and CNAME are removed. |

The hub runs under its second hostname from step 1. That choice means the owner can try the hub app away from home before Bumper's route goes away, and the current app is never cut off.

## App

- **One client.** The app's network layer becomes one hub client, Feign over `/api/v1/`. Today's `Robot`, `BumperClient`, the LZMA map decoding and the Bumper parsing are removed at step 5. Until then, the app keeps working against Bumper.
- **Capabilities.** The screens follow each robot's capabilities:
  - the Map tab without `map`;
  - the editors without `zones`;
  - the schedule dialog's fields per robot.
- **Pairing.**
  - The connection screen becomes a pairing screen: the LAN address `https://<lan-name>:30843`, the username and the password.
  - The password is used once, for pairing, and never kept.
  - The pairing answer gives the public URL, which works both at home and away. The app also follows `GET /api/v1/hub` when it changes. It takes a public URL only if it is `https`, has no user info, and its host is under the parent domain of the LAN address, whose certificate TLS verified; otherwise pairing fails, after a best-effort delete of the phone entry the hub just made, and a running app keeps the URL it has.
  - Settings gains the paired phones, listable and revocable when at home.
- **Pushes.** See [Pushes](#pushes).
- **Tests.** A fake hub serves the `contract/api/v1/` examples. The journey tests run against it the way they run against `FakeBumper` today.
- **Migration.** One re-pairing, at home. Right after it, the app sends the locally kept room names of each robot's current map with `POST /api/v1/robots/{id}/room-names`. Only the current map's, since the hub keeps eight maps per robot and older uploads would push out newer ones.
  - The hub keeps any name it already has, and adds only the rooms it has no name for.
  - The app deletes its local names only after that call succeeds. Until then, it retries at each start.

## Pushes

The hub keeps the existing FCM topic, `bumper-cleaning`. It has no per-phone tokens, since the owner is the only user. Every push gains a `robot` field.

- **The current app.** The current app drops fields it doesn't know, so a ROIDMI push on the topic would show there as a T9 push.
- **The gate.** So the hub sends ROIDMI pushes only while `ROIDMI_PUSHES` is `true` in `hub-config`. It is off by default.
- **Turning it on.** The owner turns it on after installing the app version that reads `robot`, then restarts the hub.
- **While it is off.** ROIDMI events are only logged. T9 pushes go out as today.
- **Revoked phones.** A revoked phone still gets topic pushes until the app is uninstalled. Pushes carry only notices, no control.

## Steps

Each step is its own PR, reviewed and merged before the next. The hub ships with both drivers before the app moves to it. Each step's cluster changes are in [Rollout](#rollout).

1. **Hub skeleton and auth:**
   - `watcher/` becomes `hub/`, with the watcher's behaviour unchanged;
   - the `api` and `lan` containers, pairing, tokens and phones;
   - `/api/v1/hub`, `/api/v1/robots`, `contract/api/v1/`, health and the manifests.
2. **Ecovacs driver at parity:** every call the app makes today, through the hub. The watcher's pushes gain `robot`.
3. **ROIDMI driver, basic:** status, the controls, fan, mode and water, and the `finished`, `error` and `low_battery` pushes behind `ROIDMI_PUSHES` ([ROIDMI driver](roidmi.md)).
4. **App switch:** the hub client, pairing, Keystore storage, capabilities, reading `robot` in pushes, the room-name upload, and the fake-hub tests.
5. **Bumper-direct removed** from the app, and the public hostname swapped. rc.3 is cut when the app uses the hub with both robots, on the owner's word.
6. **ROIDMI auto-resume:** built behind `ROIDMI_RESUME`, off by default. It is switched on after one live test of each resume action, with the owner's OK.
7. **ROIDMI static map** with room, zone and spot cleaning. The map download happens here. The cleaning is built behind `ROIDMI_MAP_CLEANING`, off by default, and switched on after each kind's live try, with the owner's OK.
8. **ROIDMI no-go zones and walls.**
9. **ROIDMI schedules, do not disturb, consumables and settings.**
10. **Cleaning log:** recorded by the hub for both robots.
11. **ROIDMI lockdown trial**, last.

## Risks

- **The parsing port.** The Bumper parsing moves from Kotlin to Python, and a regression there breaks the T9. The app's fixtures carry over, and the app keeps its Bumper path until the owner has used the hub on the phone (step 5).
- **One point of failure.** With the hub down, the app can't control either robot. The Bumper web UI stays at home for the T9. The ROIDMI has no fallback once it is cut off.
- **Internet-facing code.** The hub's public listener is code from this repo, reachable from the internet. Every call needs a token, a request's size is capped, and Cloudflare sits in front. There is no unauthenticated route.
- **A lost phone.** Its token works until it is revoked, and revoking needs home or `kubectl`.
- **One shared password.** Pairing uses the same username and password as the Bumper web UI. Anyone who knows them and is on the home network can pair. The backoff and the log limit guessing.
- **Two hostnames for a while.** Between steps 1 and 5, both Bumper's route and the hub's second hostname are public.
- **The source check.** It depends on `externalTrafficPolicy: Local` keeping client addresses. Step 1's deploy verifies that.

## Decisions

- **Pairing:** a username and password, the same ones Bumper's basic auth uses, checked against the bcrypt hash. The owner's words: "Username and password. Can use the same currently used by bumper".
- **LAN listener:** a NodePort under a LAN-only name, serving the wildcard certificate, with the source check.
- **Wildcard certificate:** reissued as ECDSA P-256, as a cluster prerequisite.
- **Pushes:** the existing topic, with ROIDMI pushes gated by `ROIDMI_PUSHES`. The owner's words: "Keep as is for now. I'm the sole user of this".
- **Room names:** kept in the hub.
- **Revoking:** LAN only, plus `kubectl` as a break-glass.
- **Before step 5:** the hub runs under a second hostname. Bumper's public route is swapped only at step 5.
