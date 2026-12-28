---
title: ROIDMI driver (design)
nav_order: 7
---

# ROIDMI driver: design

Mostly a design. Built so far: the [miio client](#miio-client), [jobs and pushes](#jobs-and-pushes), [auto-resume](#auto-resume) behind `ROIDMI_RESUME`, which is off, the [static map](#static-map) with room, area and spot cleaning behind `ROIDMI_MAP_CLEANING`, which is off, and status, the controls, fan, mode and water, as the [hub service](hub-service.md#roidmi) lists them. None of it has written to the robot yet; see [First writes](#first-writes).

The [hub](hub.md) drives a ROIDMI EVE, miio model `roidmi.vacuum.v60`, through this driver. Bumper can't host the robot, because it isn't an Ecovacs robot. Once local control is proven in the app, the robot's internet traffic is blocked.

## What is known

### What has been seen on the robot

- **Protocol.** The robot speaks MIoT properties and actions over miio: UDP port 54321 on the local network, encrypted with its 32-character device token.
- **Status reads.** Read-only status reads from the LAN have answered with the battery, state, error, fan, mode, and the last clean's time and area.
- **Failed reads.** In two of three read sessions, a read failed with `-9999 "user ack timeout"`, and the same read answered on a later try. How often this happens, and why, is unknown.
- **Wi-Fi delay.** A two-packet ping showed 150–280 ms round trips over the robot's Wi-Fi.
- **NTP.** A 10-minute passive capture showed the robot asking for the time both from the router and from a public NTP server directly. Which DNS resolver it uses was not seen, so it is unknown.
- **The cloud channel.** It is TLS, pinned to Xiaomi's private root, so it can't be intercepted.
- **Map uploads.** The robot's map uploads reach the LAN [tracker](#tracker), and with it set the hub draws the robot's own map from them, with no cloud copy. The [static map](#static-map) stays for a hub without the tracker.

### From a read-only study of the robot's Mi Home plugin

Nothing was sent during the study, and its code is not copied here.

- **Controls.** Every control is a MIoT property or action. They should work over miio locally, but none has been tried yet:
  - cleaning the whole home, rooms, zones or a spot;
  - the no-go zone and wall list;
  - room edits;
  - schedules and do not disturb;
  - every setting.
- **Cloud only.** These are lost when the robot is cut off:
  - the map and the cleaning path;
  - the list of saved maps;
  - the cleaning history;
  - the robot's events: finished, errors, a schedule starting, and the answers to map edits.

### Properties and actions

| What | siid.piid or siid.aiid | Access |
|:-----|:-----------------------|:-------|
| Firmware version | 1.4 | read |
| State: sleeping, idle, paused, cleaning, going home, charging, error, remote control, full, off, going home paused | 2.1 | read |
| Error code, 0 means none | 2.2 | read |
| Fan: off (mop only), quiet, standard, strong, max | 2.4 | read, write |
| Mode: sweep, mop, sweep and mop | 2.8 | read, write |
| Battery %, charging state | 3.1, 3.2 | read |
| Mop attached, 0 or 1; water level, off or 1–4 | 8.1; 8.11 | read; water also write |
| Current clean area (m²) and time (s) | 8.7, 8.19 | read |
| Totals: time, area, count | 8.13, 8.14, 8.18 | read |
| Schedules | 8.6 | read, write |
| Do not disturb | 8.10 | read, write |
| Carpet boost, double clean, path type, auto-empty frequency | 8.9, 8.20, 13.8, 8.2 | read, write |
| Volume, mute | 9.1, 9.2 | read, write |
| Filter, main brush, side brush, sensors: % and time left | 10, 11, 12, 15 | read; reset with action `.1` of each |
| Map memory | 13.5 | read, write |
| Current task: 0 idle, 1 whole home, 9 whole home twice, 8 rooms, 2 area, 4 spot, … | 14.1 | read |
| No-go zones and walls | 13.3 | write only |
| Clean: whole home, rooms, zones, spot | action 14.1 | |
| Stop; dock | actions 2.2; 3.1 | |
| Pause; resume | actions 8.8; 8.5 | |
| Pause and resume going home | actions 8.9; 8.10 | |
| Locate | action 8.1 | |

The driver never reads the property holding the owner's Xiaomi account id, and never logs it or the token.

### Formats

These are described here, not copied from the plugin.

- **Action inputs.** Over local miio, an action's `in` is a list of `{"piid": n, "value": v}`, one per input the spec lists. The robot silently drops an action whose inputs are bare values.
- **Clean (action 14.1).** Its inputs are the task type (piid 1, as 14.1) and a JSON string (piid 2, as 14.2):
  - empty for the whole home, with task 1; with double clean (8.20) on, the robot runs it as task 9;
  - the map id and room ids for rooms;
  - up to five four-corner areas for zones;
  - a four-corner area for a spot.
  Coordinates are in mm, in the robot's frame.
- **No-go zones and walls (13.3).** One JSON list replaces the whole set. Each entry is a kind (no-go, no-mop, or a wall drawn as a thin rectangle) and four corners.
  - The format depends on the firmware. Builds older than a threshold the plugin checks take an older format with fewer entries.
  - The property can't be read back, and the robot confirms a write only through a cloud event.
- **Schedules (8.6).** One JSON document, rewritten in full on every change. It holds a list of entries plus the UTC offset in hours and in seconds. Each entry has:
  - a start, in seconds after local midnight;
  - enabled;
  - fan;
  - mode;
  - the days of the week, Sunday first (an empty list means run once, and the start is then a unix time);
  - water level;
  - room ids (none means the whole home);
  - whether the rooms use their own settings.
  The robot runs the entries itself.
- **Do not disturb (8.10).** One JSON value: start, end, enabled, plus the same UTC offset. The robot's current value has no window set.
- **The map file** (cloud only):
  - a 16-byte header holding the cell count;
  - one byte per 5 cm cell, saying whether it is unknown, floor, wall, or which room it belongs to;
  - a JSON trailer with the size and origin, the rooms, the zones with their kinds, the dock, the robot's position and the path.

## miio client

The hub has its own small client (`miot.py`). It needs only `cryptography`, which is already pinned by hash. python-miio stays the reference, and the fixtures encode made-up values.

- **Handshake and encryption.** The hello handshake, then AES-128-CBC keyed from the token.
- **Calls.** `get_properties`, `set_properties` and `action`.
- **Message ids.** They start at a random value, persisted across restarts so a restarted hub never reuses a recent one. They stay below 9999 and then wrap to 1, as python-miio's do. Each request ends with a null byte, as python-miio sends it. A reply whose id doesn't match the request in flight is dropped. A timeout triggers a fresh handshake before the next request.
- **One request at a time.** A lock serialises the requests. A REST request waits for the lock ahead of the poller, which skips its tick when a request is waiting. A REST request that can't get the lock within 5 s gets `busy`.
- **Timeouts and retries.** Each request has a 2 s timeout.
  - **Reads** are retried twice, so a read takes at most about 6 s.
  - **Whole-value writes** (no-go list, schedules, do not disturb, one setting) are safe to repeat. After a timeout or `-9999`, the driver reads the value back where it can. Otherwise it sends the same value once more. If neither confirms the write, the API says the outcome is unknown.
  - **Actions** (start, pause, resume, stop, dock, locate) are never retried blindly. After a timeout or `-9999`, the driver reads the state. If the state shows the action took, it answers with that state; otherwise it reports the outcome as unknown.

## Jobs and pushes

The robot's events go only to the cloud, so the driver polls every 15 seconds. Each poll reads the state (2.1), the error (2.2), the current task (14.1), the battery, the area and the time in one request. A failed poll changes nothing in the job except its silence, below, and neither does a poll that leaves the state, the error or the task unread: only a task read as 0 counts as idle.

- **Job.** A job starts when the current task leaves idle. It ends when the current task is idle and the state is idle, charging or full. A mid-job recharge keeps a non-idle task, so it doesn't end the job; that matches the T9 call. A missed going-home read doesn't matter, because the end is decided from the task and the state, not from seeing every step.
  - A paused robot falls asleep after 10 minutes, and asleep its task reads idle. Asleep after a pause, with no error showing and no stop from the app, the job stays open, across hub restarts too, and sends no `finished`, also when the robot wakes up idle. It keeps the area and the clean time from before the sleep, also when it ends docked, until a reading shows a higher clean time while cleaning, going home or docked: that one's figures replace them, and the job counts as resumed. Asleep or idle, a higher time keeps the job held. A reading with the task off never lowers the area or the clean time the job already has. Resumed, it is the same job; docked, it ends as above. A clean time read lower than the one from before the sleep means a new clean: the old job closes with no push, or with `reachable` and `ended` true if its `unreachable` went and nothing answered since, and the new one starts. Readings that show no time, or not yet a higher one, are checked again on the next poll. A clean that ends first and then sleeps still ends, as above, and so does one that falls asleep with an error showing, with no `finished`.
  - A sleeping job is still open, so it counts for `unreachable` like any other.
- **finished.** Sent when a job ends with no error, with the clean's area and time. No push for a clean stopped from the app, nor for a robot that falls asleep in its fault state with no clean since, even with the error cleared; one paused in between is held asleep, as above. The robot's own dock button can't be told apart from a finished clean.
- **error.** A fault code from the public spec (1 to 25), once per code per job; one still showing after the job ends isn't sent again. Other codes are logged and ignored, so they don't block `finished`, except when the robot sits in its fault state with one and then falls asleep, as under **finished**. The public MIoT spec's fault list names two low-battery faults: "low battery, find charger" and "low battery and power off". Those are sent as `low_battery`, carrying the battery level. The plugin lists more codes than the spec, and what they mean is unknown.
- **unreachable.** Sent once per silence when, during the job, neither a poll answer nor a [tracker](hub-service.md#roidmi) post has come for 10 minutes. It carries `last_seen`, the last time either came, in Unix seconds, or no `last_seen` when neither is known. A tracker post stamped after the hub's clock counts as heard at the hub's time. Its alert shows the job's newest pose whatever its age, with the pose's time. The robot's Wi-Fi drops often, so short silences are normal:
  - In a day of hub logs, the longest run of failed polls in a job that ended well was 2 min 16 s (9 polls, at the start of a clean), under 3 minutes with no answer. Others were under 70 s, and on the dock no run was longer than 2 polls.
  - Tracker posts came during that run, so it would have counted as heard anyway.
  - 10 minutes is more than 3 times the longest silence seen. It rests on two jobs.
  - The silence is counted from the last answer kept in the job's state file, so a hub restart neither restarts the count nor sends the push again. After a restart, no silence is counted until the tracker has been read once, or failed to be. A job from a state file older than this keeps no last answer: its count starts at the tracker's newest post in the job, or at the first failed poll.
  - A push the hub was stopped in the middle of sending goes out on its next poll. A failed send is tried again 30 s later, then at doubling gaps up to an hour, 8 tries in all. A push still unsent when the robot answers again is dropped, and so is its `reachable`.
- **Back after unreachable.** Any answer after an `unreachable` push, in any state, sends `reachable`, once, with `ended` true or false. A failed send is tried again at the same gaps as `unreachable`, also after its job is gone and across hub restarts. A later `reachable` for the same job gets its own 8 tries. It is no alert. From then on, the job's alerts take only a recent pose again.
  - A robot that answers with a fault still set gets that `error` sent again, once per return, with a fresh alert and picture, so a phone never ends up showing nothing while the robot is stuck. It goes before `reachable` when the job ended in the same answer.
  - A robot that answers again with the job still open, cleaning, paused, asleep after a pause or in its fault state, sends `reachable` with `ended` false and carries on as usual: a later end sends `finished`, and a later silence of 10 minutes sends its own `unreachable`.
  - A robot that comes back with the job already ended sends `reachable` with `ended` true, and gets no `finished`, since nothing on the robot tells a finished clean from one that died: it keeps only lifetime totals and the current or last clean's area and time. The hub logs the area and time the robot reports. The same goes for a job that ends over a shorter silence with its clean time lower than before it, which means the robot's clean record was reset.
- **Delivery.** Pushes carry `robot` and go to the `bumper-cleaning` topic, but only while `ROIDMI_PUSHES` is on. It is off until the app that reads `robot` is installed (see [Hub, Pushes](hub.md#pushes)).

### Auto-resume

The T9's rule applies: two tries, five minutes apart, no resume on low battery, and never on a charging robot. The ROIDMI gets the same `resumed`, `docking`, `not_resumed` and `gave_up` pushes.

- **First, observe.** What state the robot is in after an error is unknown: it may be paused (3), in error (7), or paused on the way home (11). While `ROIDMI_RESUME` is off, the check still runs and logs the state it found and what it would have done, with no action and no push. That records real errors before the rule is switched on.
- **The check.** A fault arms a check five minutes later; a second fault while one waits doesn't move it. At the check, the driver reads the robot on its poll:
  - paused below 20%, whether cleaning or on the way home: `low_battery`, and no resume, as on the T9;
  - paused, still in the same job (current task not idle): resume (8.5), then `resumed`;
  - paused on the way home: resume going home (8.10), then `docking`;
  - any other state: `not_resumed`.
- **Recovery.** A poll that shows the error cleared, the robot moving (4 or 5), or charging (6, 9 or the charging flag) cancels the waiting check and disarms the job's faults, as on the watcher. A fault that comes back afterwards arms a new check.
- **No check** after a low-battery fault until a recovery, or once the app stopped or docked the robot. The app's stop or dock marks the job while it still holds the robot, and the resume checks that mark once it holds the robot, so a stop between the check and the send wins.
- **Unread robot.** A robot that can't be read is read again on the next poll, which doesn't count as a try. A reading missing the state, the task, the battery or the error counts as unread. After 30 minutes of failed reads in a row it gets `not_resumed`, as on the watcher; a good read starts the count again.
- **Second try.** Each try is counted per fault code for the whole job, and checked again five minutes later. A try the robot refused sends no push and still counts. A code still paused after two tries, or back for a third time, gets `gave_up`.
- **Restarts.** A waiting check is kept in the job's state file, so a restart doesn't lose it.
- **First live test.** Neither resume action has been tried on this robot. Each is tried once live, with the owner's OK, before `ROIDMI_RESUME` is switched on.

## Static map

Without the [tracker](#tracker) and the cloud there is no live map. In step 7, the map is downloaded once from Xiaomi's cloud, with the owner approving the sign-in, and the hub keeps it. It is served as the hub's [map model](hub.md#map-model) with `live: false`.

- **The file.** The hub reads the downloaded file from `ROIDMI_MAP_FILE`, or from the state volume, as the [hub service](hub-service.md#roidmi) says, and reads it again when it changes. It decodes the layout under [Formats](#formats): cells are unknown, floor, wall, or a room the map lists, and a room id the map doesn't list counts as floor. The file is inflated to at most 8 MiB.
- **Map memory.** Map memory (13.5) must be on, so the robot keeps the same map and room ids. The poll reads it. While it is off, or not read yet, the hub leaves out the `map`, `rooms`, `area` and `spot` capabilities and refuses map cleaning, and it logs every change.
- **Cleaning.** Action 14.1 takes, as piid/value inputs:
  - for the whole home: task 1 with an empty string, which the robot runs as task 9 while double clean (8.20) is on;
  - for rooms: task 2 with the map id and the room ids;
  - for an area: task 2 with one four-corner area;
  - for a spot: task 4 with a 1.6 m square, the size Mi Home draws.
  The corners go top left, top right, bottom right, bottom left, with y up. Each is a first write, so `ROIDMI_MAP_CLEANING` refuses them until its live try.
- **Unknown map id.** The robot doesn't refuse a map id it doesn't have: a live room clean with one started anyway. No local property gives the robot's current map id. With the [tracker](#tracker) set, its map uploads give it, and the hub draws and cleans the upload's own map, so the id, rooms and coordinates come from the robot together; the hub also lists the map's id and age with the robot. After map memory goes from off to on, the map is left out until an upload posted later is read, or, without the tracker, until the file is replaced with one saved later.
- **Refresh before the block.** The map is downloaded again right before the block (owner's OK), so the hub has the robot's last map.
- **Stale map.** If the robot remaps later, room ids and coordinates go stale. The way back is to lift the block, download again, then block again. Room merge and split stay out, because they change the map.
- **Room names.** Names live in the hub, so a rename writes nothing to the robot, like the T9's names today.
- **Fixtures.** They use a made-up map, rooms and coordinates.

## Tracker

The robot posts its map when any of its map files change, which also happens during a job, and its `PathAndPos` when that changes, which is at the end of a job, to a tracker on the owner's LAN, a small receiver that keeps the uploads. It can also post its live pose, read from its own log, while it moves. The hub reads the newest ones over HTTP from `ROIDMI_TRACKER_URL` and never asks the robot; see the [hub service](hub-service.md#roidmi).

- **Listing.** `GET /` answers `{"maps": [...], "pos": [...]}`, the newest names last, each named for its UTC post time, `YYYYMMDD-HHMMSS.tar.gz` or `.bin`. Live poses and `PathAndPos` uploads share `pos`.
- **Live pose.** One ASCII line, `roidmi-pose 1 <x> <y>` or `roidmi-pose 1 <x> <y> <heading>` and a newline, at most 96 bytes: x and y in metres in the map's frame and the heading in radians, which only some log lines hold, each an optional minus, 1 to 4 digits and at most 6 decimals, separated by single spaces. `1` is the format's version; any other line is refused. The robot posts one only when its pose changed, at most every 5 s, or the same pose again after a minute while its log still reports it. It posts none for 25 s after a `PathAndPos`, so the hub's 20 s read sees that upload before a pose replaces it as the newest.
- **Position.** `GET /pos/` answers the newest post: a live pose or a `PathAndPos` upload, little-endian:
  - bytes 0–11: x and y in metres, then the heading in radians, as 32-bit floats;
  - bytes 12–15: the clean's session id, a 32-bit unsigned integer;
  - bytes 16–19: the number of path points; bytes 20–23 are 0;
  - then each path point as two 32-bit signed integers, x and y in mm, oldest first;
  - then the MD5 of everything before it, as 32 lowercase hex digits and a 0 byte.
  The coordinates are the map's, so the position and the path draw on the map as they are.
- **Map.** `GET /map/` answers the newest map upload, a tar.gz of the robot's `LastRecord` folder, in the robot's own format, not the cloud's map file. The hub reads four of its files; all numbers are little-endian, and every grid runs in rows from its origin, x east and y north, in 5 cm cells:
  - `Grid.map`: a probability table, then the frame, as width and height (32-bit unsigned) and the cell size, x and y origin in metres (32-bit floats), right before the text `This is GridMap2D!` and a 0 byte; then a 32-bit size and that many bytes of an LZ4 block of one byte per cell, below 64 a wall, 192 and up floor, unknown in between. More blocks follow, which the hub doesn't read, and the file ends with the map id, a 32-bit unsigned integer.
  - `segMapFram`: three 32-bit words, 0, the size of the rest plus 4, and the inflated size, then one LZ4 block. Inflated, it holds 20 bytes, the map id, 4 bytes, the same frame as the grid's and the cell count, then one byte per cell, a room id, or 255 for none.
  - `AreaSetting`: JSON, with the rooms' ids and names in `autoAreaValue` and the no-go zones in `value`, corners in mm.
  - `Charger`: a byte, 1 when the dock is known, then its x and y in metres and its heading, as 64-bit floats.
  A room cell counts only on the grid's floor. `path_map`, which starts with a map id too, isn't read: it keeps an older map's id while the robot is on a new one. While map memory is off, the robot uploads a map of its own with a new id, no rooms and no zones.

## No-go zones and walls

Step 8. A wrong first write could wipe every zone and wall, so:

- **Mapping proven first.** The map's zones carry kinds and corners. Before step 8 is built, their mapping to 13.3's kinds is checked against the downloaded map: the list the driver would write must match what Mi Home shows.
- **Seeding.** The hub's list is seeded from the map. Until it is seeded, no-go writes are refused.
- **Empty lists.** The driver never writes an empty list unless the app asks for it explicitly, with a confirmation flag.
- **Firmware.** The driver reads the firmware version (1.4). When the robot answers it empty, the driver uses `ROIDMI_FIRMWARE` from `hub-config`. Below the threshold that changes the format, or when neither gives a version, it refuses no-go writes rather than use the older format.
- **No confirmation.** The robot can't be read back, so after the block the hub's copy is the truth. The app says the robot can't confirm a save.
- **Checked while the cloud is up.** The first writes are made before the block, each checked in Mi Home.

## Schedules, do not disturb, consumables and settings

Step 9. The robot runs its schedules by its own clock, and the lockdown lets NTP out.

- **Saves.** A schedule save writes the whole document, after reading it again. If the document changed since the app read it, the save is refused as `changed`.
- **Rooms.** Room ids are shown by name from the static map.
- **Time zone.** The UTC offset comes from the hub's `TZ`.
- **Run-once entries.** They are kept as stored and shown read-only.
- **Do not disturb and settings.** These go through `PATCH /settings`. Consumable resets use their actions.

## First writes

Every kind of write is tried for the first time live, with the owner's OK, before the block, while Mi Home can still show the result:

- start, pause, resume, stop, dock and locate;
- fan, mode and water;
- room, zone and spot cleaning;
- a no-go write;
- a schedule;
- do not disturb;
- a consumable reset;
- a settings change.

## Lockdown

Blocking the robot's internet traffic loses Mi Home, the live map, the cloud history and voice-pack downloads. It goes on last, after local control is proven in the app, and after the map is refreshed.

### Rules

The rules live on the router, not in this repo, switched by a small `roidmi-lock on|off|status` script, like the T9's redirect script. They go in a dedicated chain, jumped to first from `FORWARD`, so rules added later can't reorder them:

```sh
iptables -N ROIDMI_LOCK
iptables -A ROIDMI_LOCK -d <LAN> -j RETURN
iptables -A ROIDMI_LOCK -p udp --dport 123 -j RETURN
iptables -A ROIDMI_LOCK -p tcp -j REJECT --reject-with tcp-reset
iptables -A ROIDMI_LOCK -j REJECT --reject-with icmp-admin-prohibited
iptables -I FORWARD 1 -m mac --mac-source <robot MAC> -j ROIDMI_LOCK
```

- **REJECT, not DROP.** A refused connection fails at once. A dropped one leaves the robot waiting through long timeouts.
- **NTP.** The robot asks both the router and a public server for the time. UDP 123 out is the one exception, so both paths keep working. The trial checks that the time stays right with only this open.
- **DNS.** Which resolver the robot uses is unknown. If it is the router, its lookups keep working. If it is a public resolver, they fail, and only NTP by address keeps working; the trial shows which.
- **IPv6.** Before the trial, the router's neighbour table is checked for an IPv6 address on the robot. If it has one, the same chain goes into `ip6tables`.
- **Restarts.** The router clears ad-hoc rules when it restarts, so `on` installs a hook in its post-start scripts, and `off` removes it.

### Trial

A 24-hour trial covering one scheduled run. It checks that:

- the hub keeps reading and controlling the robot;
- the robot's clock stays right with only UDP 123 open;
- the schedule fires on time;
- after one power cycle of the robot, still blocked, it rejoins Wi-Fi, gets its time and answers miio;
- the failures don't get slower or worse after the first day.

### Rollback

`roidmi-lock off` removes the chain, the jump, the boot hook and the robot's conntrack entries. During the earlier certificate test, the robot reconnected to the cloud in about a minute. Mi Home works again, because the robot is never unbound or reset.

### Risks

- **Local miio may get worse.** The `-9999` errors might mean local requests pass through a part of the robot that also talks to the cloud. If so, local control could suffer once the cloud is gone; the trial shows it.
- **A factory reset.** It needs the cloud to pair the robot again. The rollback is the way back.
- **Firmware frozen.** Firmware updates stop.
- **Map writes can't be confirmed.** The robot's answers to map edits go only to the cloud.

## Release

There is no release for this work without the owner's word. For rc.3, the owner said "Wait".
