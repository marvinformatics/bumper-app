---
title: Hub (design)
nav_order: 6
---

# Hub: design

A design. Nothing on this page is built yet.

Today the app talks straight to Bumper, through the basic-auth sidecar that publishes Bumper's web UI and REST API. A separate watcher sends the pushes. This page replaces both with one hub service:

- The app speaks one versioned API, to the hub only.
- The hub drives every robot: the Ecovacs robots through Bumper, and the ROIDMI EVE through miio ([ROIDMI driver](roidmi.md)).
- The hub's public API is the only thing published to the internet. Bumper, its web UI and the ROIDMI stay on the local network.
- A phone pairs once, on the local network only, and gets its own token. The token then works from anywhere.

## Hub service

- **Code.** A Python service in `hub/`, which replaces `watcher/`; the watcher's files move there with `git mv`. It runs as a single StatefulSet, `hub`, with one replica and a volume for its state. It has the watcher's pod hardening: non-root, read-only root filesystem, no capabilities, default seccomp, and no service account token.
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

  It talks to Bumper's REST API and MQTT broker inside the cluster, as the watcher does. The app's Bumper parsing moves to Python with the same behaviour, including the LZMA map pieces, the room and zone subsets, and the schedule wire format. The app's current fixtures become the driver's test fixtures, with made-up values, so the port is checked against what the app already handles.
- **Watcher logic.** The watcher's code moves in with its behaviour unchanged:
  - the clean-end and error detection;
  - the pushes;
  - auto-resume, with two tries, five minutes apart, and no resume on low battery;
  - `state.json`.

  Its tests and `contract/push/` come along. The same rule applies to both robots; see the [ROIDMI driver](roidmi.md#auto-resume) for that robot's details.
- **Threads.** The MQTT client, the ROIDMI poller, the push worker and the two HTTP listeners each run on a thread of their own. As in the watcher, pushes and robot calls run off the listener threads.
- **Health.**
  - `GET /healthz` runs on a third port, `8081`, that no Service exposes. It checks only the hub's own threads, with each heartbeat.
  - The liveness probe restarts the pod only when those threads stop. A robot that is away or asleep never restarts the hub.
  - Robot reachability shows in the API, per robot, as `online` and `read_at`.
- **Config.** It comes from a ConfigMap `hub-config` and a Secret `hub-secret`, both created out-of-band:
  - Bumper's addresses and the CA, as the watcher has today;
  - the ROIDMI's address and token;
  - `TZ` and the FCM key;
  - the LAN listener's certificate;
  - the pairing username and bcrypt password hash, copied from the Bumper basic-auth Secret;
  - `ROIDMI_PUSHES`, off by default (see [Pushes](#pushes)).

  The repo holds no address, hostname, id or secret.

## App API

There are two listeners, on separate ports, each with its own Service:

| Listener | Port | Service | Reached from | Serves |
|:---------|:-----|:--------|:-------------|:-------|
| Public | 8080, HTTP | `hub`, ClusterIP | the tunnel and the in-home Traefik, through the hub's Ingress | `/api/v1/` only, every call with a token |
| LAN | 8443, TLS | `hub-lan`, NodePort | the home network only | pairing and phone management, `/lan/v1/` |

The `/lan/v1/` paths don't exist on the public listener, so no Ingress path or tunnel route can reach them.

### `/api/v1/`

JSON. Every call carries `Authorization: Bearer <token>`. A missing or unknown token gets `401`, and repeated `401`s from one client address get `429`.

| Call | Does |
|:-----|:-----|
| `GET /api/v1/robots` | every robot: `id`, `kind` (`ecovacs`, `roidmi`), name, model, online, and its `capabilities` |
| `GET /api/v1/robots/{id}/status` | activity, battery, charging, errors, the current clean's area and time, when it was read |
| `POST /api/v1/robots/{id}/clean` | `{"mode": "auto" \| "rooms" \| "area" \| "spot", ...}` |
| `POST /api/v1/robots/{id}/{pause,resume,stop,dock,locate}` | the controls |
| `GET`, `PATCH /api/v1/robots/{id}/settings` | fan, water, mode, volume, do not disturb and the robot's own switches; a `PATCH` sends only what changes |
| `GET /api/v1/robots/{id}/consumables`, `POST .../consumables/{name}/reset` | consumables |
| `GET /api/v1/robots/{id}/map` | the [map model](#map-model) |
| `PUT /api/v1/robots/{id}/zones` | the whole no-go list, with the `etag` of the list it was edited from |
| `PUT /api/v1/robots/{id}/rooms/{room}` | a room's name |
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
- **Room names.** Names live in the hub, shared by every phone. Neither robot needs a name written to it; the T9's names are kept on the phone today. At its first pairing, the current app uploads the names it keeps.

### Map model

The hub sends one neutral map, whatever the robot. The T9's live map and the ROIDMI's static map both fit it:

```json
{
  "map": "m-1",
  "cell_mm": 50,
  "origin_mm": [-20000, -20000],
  "width": 4,
  "height": 3,
  "cells": "AAEBAQIDAwEBAgIC",
  "rooms": [{"id": "1", "name": "Room 1", "center_mm": [-19900, -19900]}],
  "zones": [{"id": "z-1", "kind": "no_go", "polygon_mm": [[-20000, -20000], [-19900, -20000], [-19900, -19900], [-20000, -19900]], "editable": true}],
  "dock_mm": [-19950, -19950],
  "robot_mm": null,
  "live": false
}
```

- **Cells.** `cells` is one byte per cell, row by row, in base64:
  - `0` unknown;
  - `1` floor;
  - `2` wall;
  - `3` and up, a room, as its index in `rooms` plus 3.
- **Coordinates.** Every coordinate is in mm, in the robot's own frame. The app draws the map from this and keeps its own geometry code.
- **T9.** For the T9, the hub assembles Bumper's map pieces into these cells, as the app does today.
- **Zone kinds.** `kind` is `no_go`, `no_mop` or `wall`. `editable` is false for a zone the editor can't move or resize, such as a T9 zone that isn't a rectangle.
- **The ROIDMI's map.** Its map is static: `live` is false and `robot_mm` is null.

### Contract

`contract/api/v1/` holds one example of each request and each response, in the style of `contract/push/`:

- **Hub tests:** the hub's tests build each response example exactly from driver fixtures.
- **App tests:** the app's tests parse each one, and send each request example.
- **Breaking changes:** a change on either side breaks a test. A breaking change needs `/api/v2/`.

`contract/push/` stays, with each push gaining a `robot` field.

## Auth

### Pairing

1. At home, on the home Wi-Fi, the phone opens the hub's LAN address. It sends a username, a password and a phone name: `POST /lan/v1/pair`.
2. The hub checks them against the same credentials the Bumper basic-auth sidecar uses today:
   - The username, and the bcrypt hash of the password, come from a copy in `hub-secret`.
   - The hub never stores or logs the plain password.
   - The bcrypt check uses the `bcrypt` package, pinned by hash.
3. The hub answers once with:
   - a new token: 32 random bytes from `secrets`, base64url;
   - a phone id;
   - the public API's URL.
4. The token is never shown again, and never logged.

**Rate limits and lockout.**
- `POST /lan/v1/pair` takes 10 requests a minute per client address, then answers `429`.
- After five failed logins in a row, the hub refuses every login for 15 minutes.
- Each pairing, failed login and revocation is logged with:
  - the username;
  - the phone's name and id;
  - the client address;
  - the time.

  The password and the token are never logged.

### Tokens

- **Storage.** The hub stores, per phone:
  - the SHA-256 of the token (enough for a 256-bit random secret, with no need for a slow hash);
  - the phone's id and name;
  - when it was paired and last used.

  They are kept in `phones.json` on its volume, mode 600, written atomically.
- **Checks.** Each check compares the hashes in constant time.
- **Management.** `GET /lan/v1/phones` lists the phones, and `DELETE /lan/v1/phones/{id}` revokes one at once. Both answer only on the LAN listener, and need the username and password. The app's Settings offers them when the phone is at home.
- **Lost phone.** A lost phone's token works until it is revoked, and revoking works only from home, as the owner decided ("LAN only"). It needs the username and password, not a paired phone, so the owner can revoke from any device at home.
- **No RSA.**
  - Tokens are random bytes, not signed tokens, and the password is checked against a bcrypt hash.
  - The LAN listener's certificate is ECDSA P-256 (see [Network](#network)).
  - FCM sends still sign their Google sign-in with RS256, because Google accepts nothing else for service account JWTs. That is the watcher's existing exception, unchanged.

### On the phone

- **Token.** The token is encrypted with AES-256-GCM, under a key generated in the Android Keystore that can't leave it. Only the ciphertext is kept in the app's preferences. The preferences file is excluded from cloud backup and device transfer, so the token never leaves the phone.
- **Revocation.** A token the hub no longer knows (`401`) sends the app back to pairing.
- **The current app.** It keeps a Bumper URL, user and password. The hub version drops them at the first start, and asks the user to pair once, at home.

## Network

| Service | Today | With the hub |
|:--------|:------|:-------------|
| Bumper REST, MQTT, web UI | REST and web UI public through the basic-auth sidecar, MQTT LAN only | LAN and cluster only; the sidecar and its Ingress are removed; the web UI stays on its LAN port |
| ROIDMI | LAN | LAN; the hub alone speaks miio to it |
| Hub public API | — | the public hostname, through its Ingress and the tunnel |
| Hub LAN listener | — | a NodePort, never in any Ingress |

### Why the LAN listener has no Ingress

The cluster's cloudflared config watcher publishes every Ingress it finds. So the hub's one Ingress points only at the `hub` Service's public port, and the LAN listener is a NodePort:

- **Source addresses.** `externalTrafficPolicy: Local` keeps the client's address. The hub refuses `/lan/v1/` calls from outside the home network range in its config.
- **Address and certificate.**
  - Address: a LAN-only name under the home domain, with the NodePort.
  - Resolution: at home, the router's DNS sends every name under the domain to the cluster node. Outside, the name doesn't resolve, and the tunnel has no route for it.
  - Certificate: the hub serves the existing wildcard certificate from a Secret, so the app trusts it with no pinning.
- **RSA.** The wildcard certificate is RSA 2048 today (cert-manager's default). It moves to ECDSA P-256 (`privateKey.algorithm: ECDSA`), which is a cluster change.
- **Other options:**
  - A Traefik `IngressRoute` for the LAN name would also avoid the watcher, since it isn't an `Ingress`. But Traefik's load balancer replaces the client address, so the hub could not check the source.
  - The node's address with a self-signed certificate would need pinning in the app.

### Cluster changes

These are made outside this repo:

1. The wildcard certificate moves to ECDSA P-256. This is a prerequisite.
2. The hub is deployed, with `hub-config` and `hub-secret`. The watcher's ConfigMap and Secret values move into those. The user and bcrypt hash from `bumper-auth` are copied into `hub-secret`.
3. The public hostname's Ingress swaps from `bumper-web` to the `hub` Service. The basic-auth sidecar and its `bumper-web` Service are removed. `bumper-auth` can go once its values are in `hub-secret`. The Cloudflare CNAME stays. The cloudflared pod is restarted to pick up the change.
4. `hub-lan` is opened as a NodePort with `externalTrafficPolicy: Local`, never in an Ingress. The router doesn't forward that port.
5. The old watcher is removed once the hub sends the pushes.

## App

- **One client.** The app's network layer becomes one hub client, Feign over `/api/v1/`. Today's `Robot`, `BumperClient`, the LZMA map decoding and the Bumper parsing are removed once the hub is at parity. Until then, the app keeps working against Bumper.
- **Capabilities.** The screens follow each robot's capabilities:
  - the Map tab without `map`;
  - the editors without `zones`;
  - the schedule dialog's fields per robot.
- **Pairing.**
  - The connection screen becomes a pairing screen: the LAN address, the username and the password.
  - The password is used once, for pairing, and never kept.
  - The pairing answer gives the public URL, which works both at home and away.
  - Settings gains the paired phones, listable and revocable when at home.
- **Pushes.** See [Pushes](#pushes).
- **Tests.** A fake hub serves the `contract/api/v1/` examples. The journey tests run against it the way they run against `FakeBumper` today.
- **Migration.** One re-pairing, at home. The current app's room names go to the hub at that first pairing.

## Pushes

The hub keeps the existing FCM topic, `bumper-cleaning`. It has no per-phone tokens, since the owner is the only user. Every push gains a `robot` field.

- **The current app.** The current app drops fields it doesn't know. A ROIDMI push on the topic would show there as a T9 push.
- **The gate.** So the hub sends ROIDMI pushes only while `ROIDMI_PUSHES` is `true` in `hub-config`. It is off by default.
- **Turning it on.** The owner turns it on after installing the app version that reads `robot`, then restarts the hub.
- **While it is off.** ROIDMI events are only logged. T9 pushes go out as today.
- **Revoked phones.** A revoked phone still gets topic pushes until the app is uninstalled. Pushes carry no control, only notices.

## Steps

Each step is its own PR, reviewed and merged before the next. The hub ships with both drivers before the app moves to it.

1. **Hub skeleton and auth:**
   - `watcher/` becomes `hub/`, with the watcher's behaviour unchanged;
   - the two listeners, pairing, tokens and phones;
   - `/api/v1/robots`, `contract/api/v1/`, health and the manifests.
2. **Ecovacs driver at parity:** every call the app makes today, through the hub. The watcher's pushes gain `robot`.
3. **ROIDMI driver, basic:** status, the controls, fan, mode and water, and the `finished`, `error` and `low_battery` pushes behind `ROIDMI_PUSHES` ([ROIDMI driver](roidmi.md)).
4. **App switch:** the hub client, pairing, Keystore storage, capabilities, reading `robot` in pushes, and the fake-hub tests.
5. **Bumper-direct removed** from the app. rc.3 is cut when the app uses the hub with both robots, on the owner's word. The owner then turns on `ROIDMI_PUSHES`.
6. **ROIDMI auto-resume:** after one live test of each resume action, with the owner's OK.
7. **ROIDMI static map** with room, zone and spot cleaning. The map download happens here.
8. **ROIDMI no-go zones and walls.**
9. **ROIDMI schedules, do not disturb, consumables and settings.**
10. **Cleaning log:** recorded by the hub for both robots.
11. **ROIDMI lockdown trial**, last.

## Risks

- **The parsing port.** The Bumper parsing moves from Kotlin to Python, and a regression there breaks the T9. The app's fixtures carry over, and the app keeps its Bumper path until the owner has used the hub on the phone (step 5).
- **One point of failure.** With the hub down, the app can't control either robot. The Bumper web UI stays at home for the T9. The ROIDMI has no fallback once it is cut off.
- **Internet-facing code.** The hub's public listener is code from this repo, reachable from the internet. Every call needs a token, a request's size is capped, and Cloudflare sits in front. There is no unauthenticated route.
- **A lost phone.** Its token works until revoked, and revoking needs home.
- **One shared password.** Pairing uses the same username and password as the Bumper web UI used. Anyone who learns them, and is on the home network, can pair. The lockout and the log limit guessing.
- **The source check.** It depends on `externalTrafficPolicy: Local` keeping client addresses. Step 1's deploy verifies that.

## Decisions

- **Pairing:** a username and password, the same ones Bumper's basic auth uses, checked against the bcrypt hash. The owner's words: "Username and password. Can use the same currently used by bumper".
- **LAN listener:** a NodePort under a LAN-only name, serving the wildcard certificate, with the source check.
- **Wildcard certificate:** reissued as ECDSA P-256, as a cluster prerequisite.
- **Pushes:** the existing topic, with ROIDMI pushes gated by `ROIDMI_PUSHES`. The owner's words: "Keep as is for now. I'm the sole user of this".
- **Room names:** kept in the hub.
- **Revoking:** LAN only.
