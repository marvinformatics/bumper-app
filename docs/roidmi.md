---
title: ROIDMI EVE (design)
nav_order: 6
---

# ROIDMI EVE: design

A design for adding a second robot to the app: a ROIDMI EVE, miio model `roidmi.vacuum.v60`. Nothing on this page is built yet.

The robot isn't an Ecovacs robot, so Bumper can't host it. Instead:
1. A small bridge speaks miio to the robot on the local network.
2. The app shows the robot as a second robot.
3. Once local control is proven in the app, the robot's internet traffic is blocked.

## What is known

### Talking to the robot

- **Protocol.** The robot speaks MIoT properties and actions over miio: UDP port 54321 on the local network, encrypted with its 32-character device token.
- **Read-only status read.** One works from the LAN. It returns the battery, the robot's state and error, the fan level and mode, and the last clean's time and area.
- **What is local.** Every control in the robot's own Mi Home plugin is a MIoT property or action. A study of the plugin, read only and with nothing sent, shows which ones and their formats.
  - Over miio, these should work: status, every setting, cleaning the whole home or chosen rooms, zones and spots, the no-go zone and wall list, room edits, schedules and do not disturb.
  - None of these has been tried locally yet; the read-only status read is the only call made so far.
- **Cloud only.** These live only in Xiaomi's cloud and are lost when the robot is cut off:
  - the map and the cleaning path (the robot uploads them to Xiaomi's file storage);
  - the list of saved maps;
  - the cleaning history;
  - the robot's events: finished, errors, a schedule starting, and the answers to map edits.
- **No interception.** The robot's cloud channel is TLS, pinned to Xiaomi's private root, so it can't be intercepted.

### Quirks

- **Flaky reads.** Some reads fail with `-9999 "user ack timeout"`, and the same read a few seconds later answers. The robot is on Wi-Fi, with 150–280 ms round trips. A failed read is normal, not an outage.
- **Clock.** The robot gets its time over NTP, from the router, which forwards it to a public time server.

### Properties and actions the bridge uses

| What | siid.piid or siid.aiid | Access |
|:-----|:-----------------------|:-------|
| State: sleeping, idle, paused, cleaning, going home, charging, error, remote control, full, off, going home paused | 2.1 | read |
| Error code, 0 means none | 2.2 | read |
| Fan: off (mop only), quiet, standard, strong, max | 2.4 | read, write |
| Mode: sweep, mop, sweep and mop | 2.8 | read, write |
| Battery %, charging state | 3.1, 3.2 | read |
| Mop attached; water level, off or 1–4 | 8.1; 8.11 | read; water also write |
| Current clean area (m²) and time (s) | 8.7, 8.19 | read |
| Totals: time, area, count | 8.13, 8.14, 8.18 | read |
| Schedules | 8.6 | read, write |
| Do not disturb | 8.10 | read, write |
| Carpet boost, double clean, path type, auto-empty frequency | 8.9, 8.20, 13.8, 8.2 | read, write |
| Volume, mute | 9.1, 9.2 | read, write |
| Filter, main brush, side brush, sensors: % and time left | 10, 11, 12, 15 | read; reset with action `.1` of each |
| Current task: idle, whole home, rooms or zones, spot, … | 14.1 | read |
| No-go zones and walls | 13.3 | write only |
| Clean: whole home, rooms, zones, spot | action 14.1 | |
| Stop; dock | actions 2.2; 3.1 | |
| Pause; resume | actions 8.8; 8.5 | |
| Locate | action 8.1 | |
| Room rename; room merge and split | actions 13.4; 13.6 | |

Formats, described here rather than copied:

- **Clean (action 14.1).** It takes a task type and a JSON string:
  - empty for the whole home;
  - the map id and room ids for rooms;
  - up to five four-corner areas for zones;
  - a four-corner area for a spot.
  Coordinates are in mm, in the robot's frame.
- **No-go zones and walls (13.3).** One JSON list replaces the whole set. Each entry is:
  - a kind: no-go, no-mop, or a wall drawn as a thin rectangle;
  - and four corners.
  Newer firmware takes up to 15 entries. The property can't be read back, and the robot confirms a write only through a cloud event.
- **Schedules (8.6).** One JSON document, rewritten in full on every change. It holds a list of entries plus the UTC offset in hours and in seconds. Each entry is:
  - a start, in seconds after local midnight;
  - enabled;
  - fan;
  - mode;
  - the days of the week, Sunday first (an empty list means run once, and the start is then a unix time);
  - water level;
  - room ids (none means the whole home);
  - whether the rooms use their own settings.
  The robot runs the entries itself.
- **Do not disturb (8.10).** One JSON value: start, end, enabled, plus the same UTC offset.
- **The map file** (cloud only):
  - a 16-byte header holding the cell count;
  - one byte per 5 cm cell, which says whether the cell is unknown, floor, wall, or the room it belongs to;
  - a JSON trailer with the size and origin, the rooms and their names, the zones, the dock, the robot's position and the path.

## Bridge

The bridge is a Python service in `watcher/`, next to the watcher, deployed by the same `kubectl apply -k watcher`. It runs as its own StatefulSet, `roidmi-bridge`, with one replica and a volume for its state. It reuses the watcher's `fcm.py` and `push.py`, and has the same pod hardening.

- **miio client.** The bridge has its own small miio client (`miot.py`): the hello handshake, AES-128-CBC keyed from the token, and `get_properties`, `set_properties` and `action`. It needs only `cryptography`, which `watcher/requirements.txt` already pins by hash. python-miio stays the reference, and the test fixtures encode made-up values.
- **One caller at a time.** The bridge is the only program that talks to the robot. A lock runs one request at a time, so every reply matches its request id.
- **What it keeps.** These live on the bridge's volume, because the robot can't give them back once the cloud is gone:
  - the static map, captured before the cutoff;
  - the no-go list, since the robot can't read it back;
  - the cleaning history, recorded from its own polling;
  - `state.json`, for the pushes.
- **Config.** Everything comes from objects created out-of-band, so the repo holds no address, id or token:
  - ConfigMap `roidmi-bridge-config`: `ROBOT_HOST` and `TZ`;
  - Secret `roidmi-bridge-secret`: `token` and the app's `fcm-key.json`.
- **Health.** `GET :8080/healthz` answers 503 when no status read has succeeded for 2 minutes.

### REST API

JSON, shaped after what the app shows, under `/roidmi/`. Every write is followed by a fresh status read, and the response returns that status. The calls marked † come after the basic set; [Steps](#steps) says which PR adds each.

| Call | Does |
|:-----|:-----|
| `GET /roidmi/robots` | the robots the bridge serves: id, name, model, online |
| `GET /roidmi/status` | state, battery, charging, error, fan, mode, water, mop, current task, area and time, when it was read |
| `POST /roidmi/clean` `{"act": "start" \| "pause" \| "resume" \| "stop"}` | clean the whole home, pause, resume, stop |
| `POST /roidmi/dock`, `POST /roidmi/locate` | dock, locate |
| `PUT /roidmi/fan`, `/mode`, `/water` | one setting each |
| `GET /roidmi/map` † | the static map: a PNG plus rooms, zones and the dock, in mm |
| `POST /roidmi/clean` with `rooms`, `zones` or `spot` † | room, zone and spot cleaning |
| `GET`, `PUT /roidmi/no-go` † | the no-go zones and walls, as the bridge last wrote them |
| `PUT /roidmi/rooms/<id>` † | rename a room |
| `GET`, `PUT /roidmi/schedules` † | the schedule document; a `PUT` carries the `etag` it was edited from |
| `GET`, `PUT /roidmi/dnd` † | do not disturb |
| `GET /roidmi/overview` † | consumables, totals and settings |
| `POST /roidmi/consumables/<name>/reset` † | reset the filter, a brush or the sensors |
| `GET /roidmi/history` † | the cleans the bridge recorded |

Errors are JSON `{"error": ...}`:

- `502 unreachable`: the robot didn't answer. For a write, this means the outcome is unknown, and the app says the change may have been made.
- `409 refused`: the robot answered with an error.
- `409 changed`: the schedules changed on the robot since the app read them.
- `400`: bad input.

### Exposure

The bridge sits behind the existing basic-auth sidecar. The sidecar in front of Bumper's web UI and REST API also routes `/roidmi/` to the bridge's ClusterIP Service. The app uses the server URL and password it already has, and the robot works away from home too.

- **No Ingress.** The bridge never gets an Ingress or a NodePort of its own. The tunnel routes straight to Services, so an Ingress would bypass the basic auth.
- **Deploy prerequisite.** The sidecar's config lives with the cluster's manifests, not in this repo. Adding the `/roidmi/` route there is a separate change, made before the app's first ROIDMI step is used.

## App

The Bumper path stays as it is. The ROIDMI is added beside it, and the existing tests keep passing unchanged.

- **Robot list.** The robot list merges Bumper's devices with `GET /roidmi/robots`. When the bridge isn't deployed (404) or doesn't answer, there is simply no ROIDMI, with no error shown. A `Device` gets a `kind`: `ECOVACS` or `ROIDMI`.
- **Two implementations.** The common controls (status, clean, pause, resume, stop, dock, locate, fan) move to an interface. Today's `Robot` implements it over Bumper. A new `RoidmiRobot` implements it over the bridge, with Feign like the rest of the app. Ecovacs-only calls stay on `Robot`.
- **Capabilities.** Each robot has a set of capabilities, and the screens show only what the robot has. Each step turns on the ROIDMI's capabilities as it lands:

  | Capability | Ecovacs | ROIDMI | Step |
  |:-----------|:--------|:-------|:-----|
  | Status, clean, pause, resume, stop, dock, locate | yes | yes | 2 |
  | Fan, mode, water level | yes | yes | 2 |
  | Pushes: finished, stuck, and auto-resume | yes | yes | 1, 3 |
  | Map | live | static, no robot position or path | 4 |
  | Room, zone and spot cleaning | yes | yes | 4 |
  | No-go zones and walls | yes | yes | 5 |
  | Room rename | yes | yes; merge and split stay out | 6 |
  | Schedules, do not disturb, consumables, totals, settings | yes | yes | 6 |
  | Cleaning log | yes | from the bridge's own record | 7 |

- **Screens.**
  - The Map tab leaves the navigation bar when the robot has no map.
  - Home keeps its status card, with the robot's states mapped to the app's activities: cleaning → cleaning, paused and going home paused → paused, going home → returning, charging and full → docked, idle and sleeping → idle, error → error.
  - Settings and the schedule dialog show only the fields the robot has. The ROIDMI's schedule dialog has fan, mode and water level per entry.
- **Errors.** The ROIDMI's error codes get their own strings, apart from the Ecovacs codes.

## Pushes

The robot's own events go only to the cloud, so the bridge polls the status every 15 seconds, reading the properties it needs in one request. A failed read changes nothing: no job ends and no error clears because a read failed.

- **Topic and contract.** Same FCM topic, `bumper-cleaning`, same `type` values. A new `robot` field says which robot a push is about: `"roidmi"` for this robot, absent for the Ecovacs robot, so the existing examples in `contract/push/` stay valid. New examples are added for the ROIDMI's `finished`, `error` and `low_battery` pushes.
- **Job.** A job starts at the first read in the cleaning state. Its id is that read's time.
- **finished.** The job reaches going home, then charging or full, with no error. It carries the clean's area and time, and the bridge adds it to its history.
  - A clean stopped from the app gets no push, as on the Ecovacs robot.
  - The robot's own dock button can't be told apart from a finished clean, so a clean ended that way counts as finished.
- **error.** A non-zero error code, pushed once per code per job, like the watcher. The low-battery codes are sent as `low_battery`.
- **Restarts.** `state.json` keeps the followed job and the pushes already sent, so a restart doesn't repeat a push.

### Auto-resume

The ROIDMI gets the same rule as the T9: two tries, five minutes apart, with no resume on low battery. It sends the same `resumed`, `docking`, `not_resumed` and `gave_up` pushes, with the `robot` field.

- **When.** Five minutes after an error during a job, the bridge reads the robot.
- **Resume.** If the robot is paused in the same job, it gets the resume action, 8.5.
- **Back to the dock.** If it is paused on its way home, it gets the action that resumes going home, 8.10.
- **Battery.** Either action needs the battery at 20% or more.
- **Charging.** A robot that is charging is never resumed or sent home.
- **Same job.** The bridge's own job decides this: a job ends at the first read that is idle, charging or full, so a new start is a new job. Nothing local identifies a job the way the T9's clean info does.
- **Low battery.** The low-battery codes get only the `low_battery` push, never a resume.
- **Counting.** The tries count per error code within a job. After both tries, a robot that is still paused gets `gave_up`; any other state gets `not_resumed`.
- **First live test.** Neither action has been tried on this robot. Each is tried once live, with the owner's OK, before auto-resume is switched on.

## Static map

Without the cloud there is no live map. The map is downloaded once from Xiaomi's cloud before the cutoff (already approved), and the bridge keeps it:

- **What the bridge serves.**
  - A PNG drawn from the cells, coloured by room.
  - The rooms with their names.
  - The zones and the dock, converted to mm with the map's origin and its 5 cm cells.
  - The app reuses its map view and the no-go editor, with no robot position and no path.
- **No-go list.** The no-go list is seeded from the map's zones. After that, the bridge's copy is the truth, because the robot can't read it back. Each save writes the whole list, and the app says that the robot can't confirm it.
- **Stale map.** The map goes stale if the robot remaps, for example after it is moved to another floor or a map reset. Room ids and coordinates are then wrong. So merging and splitting rooms stays out, since it would change the map and could not be downloaded again. Renaming changes only names, which the bridge keeps.
- **Fixtures.** They use a made-up map, rooms and coordinates.

## Robot schedules

The robot stores its schedules itself, in property 8.6, and runs them by its own clock. The robot gets its time over NTP, so the schedules keep running after the cutoff, since the lockdown lets NTP out.

The app edits them through the bridge:

- A save writes the whole document. The bridge reads it again first, and refuses with `409 changed` if it differs from what the app was editing.
- Room ids in an entry are shown by name from the static map.
- The UTC offset is written from the bridge's `TZ`.
- Run-once entries (no weekdays) are kept as stored, and the app shows them read-only.

Until step 6 lands, the existing schedules keep running untouched, and the app doesn't show them.

## Lockdown

Blocking the robot's internet traffic loses Mi Home, the live map, the cloud history, and voice pack downloads. Firmware updates stop too. The block goes on only after local control is proven in the app, and only after the one-time map download is done.

### Rules

The rules live on the router, not in this repo. A small `roidmi-lock on|off|status` script switches them, like the T9's redirect script. They match the robot by its MAC address and carry a comment tag, so `off` removes exactly them:

```sh
iptables -I FORWARD -m mac --mac-source <robot MAC> ! -d <LAN> -j REJECT --reject-with icmp-admin-prohibited -m comment --comment roidmilock
iptables -I FORWARD -m mac --mac-source <robot MAC> ! -d <LAN> -p tcp -j REJECT --reject-with tcp-reset -m comment --comment roidmilock
iptables -I FORWARD -m mac --mac-source <robot MAC> ! -d <LAN> -p udp --dport 123 -j ACCEPT -m comment --comment roidmilock
```

- **REJECT, not DROP.** A refused connection fails at once. A dropped one leaves the robot waiting through long timeouts and backoffs.
- **NTP.** The robot asks the router for the time, and the router forwards that to a public server. That forwarded packet passes through `FORWARD`, so the rules let only UDP 123 out and block everything else.
- **DNS.** The robot asks the router, which is local traffic that isn't forwarded. Its lookups keep working, and the connections that follow are refused.
- **IPv6.** The same rules go into `ip6tables` if the robot has an IPv6 address.
- **Restarts.** The router clears ad-hoc rules when it restarts, so `on` also installs a hook in the router's post-start scripts, and `off` removes it.

### Order

1. Steps 1 to 7 are merged and released. Local control is proven in the app:
   - status, clean, pause, dock, fan and mode, each tried once with the owner's OK;
   - one `finished` push and one `error` push seen.
2. The one-time map download is done.
3. A trial block of 24 hours, covering one scheduled run. It checks that:
   - the bridge keeps reading and controlling the robot;
   - the robot's schedule fires on time;
   - after one power cycle of the robot, still blocked, it rejoins Wi-Fi, gets its time and answers miio.
4. The block stays on.

### Rollback

`roidmi-lock off` removes the tagged rules, the boot hook, and the robot's conntrack entries. During the earlier certificate test, the robot reconnected to the cloud in about a minute. Mi Home works again, because the robot is never unbound or reset.

### Risks

- **Local miio may get worse.** The `-9999 "user ack timeout"` errors show that local requests pass through a relay process on the robot. If local miio gets worse once the cloud is gone, the trial shows it, and the rollback restores the cloud.
- **Map writes can't be confirmed.** The robot's answers to map edits, including no-go writes, go only to the cloud. With the block on, the app can't confirm a no-go write or a rename.

## Decisions

- **Scope: widened.** The basic set comes first, then, built in steps:
  - room, zone and spot cleaning on the static map;
  - no-go zones and walls;
  - room rename;
  - schedule editing;
  - do not disturb;
  - consumables;
  - a cleaning log kept by the bridge.
- **Exposure:** behind the existing basic auth, with the same URL and password.
- **Auto-resume:** the T9's rule from day one: two tries, five minutes apart, no resume on low battery.
- **Release:** the next pre-release waits and ships with the ROIDMI work.
- **Trial:** 24 hours covering a scheduled run and a power cycle, before the block becomes permanent.
- **NTP:** only UDP 123 goes out.

## Steps

Each step is its own PR, reviewed and merged before the next starts. The basic set comes first.

1. **Bridge, basic, with pushes:**
   - the miio client;
   - status, clean, pause, resume, stop, dock, locate, fan, mode and water;
   - the `finished`, `error` and `low_battery` pushes with the `robot` field, and their contract examples;
   - the manifests.
2. **App, basic:**
   - the robot `kind` and the common interface;
   - capabilities, with the Map tab hidden;
   - the Home and Settings rows for the basic set;
   - the error strings.
3. **Auto-resume:** the T9's rule in the bridge. It is switched on only after each resume action has been tried once live, with the owner's OK.
4. **Static map:** the map downloaded once, the bridge's map file parser and `GET /roidmi/map`, and room, zone and spot cleaning in the app.
5. **No-go zones and walls:** the bridge's list, seeded from the map, and the app's editor writing the whole list.
6. **Schedules, do not disturb, consumables and room rename.**
7. **Cleaning log:** recorded by the bridge, and shown in the app.
8. **Lockdown trial:** a release first, on the owner's word, then the router script and the 24-hour trial; see [Order](#order). This step changes nothing in the repo.

Deploy prerequisites, outside this repo, before step 2 is used:

- The basic-auth sidecar routes `/roidmi/` to the `roidmi-bridge` Service. This is a change in the cluster's manifests.
- `roidmi-bridge-config` and `roidmi-bridge-secret` are created.
