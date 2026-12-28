"""The ROIDMI EVE driver over miio: status, the controls, fan, mode and water, its map and the map's cleaning, and the poller that finds jobs."""

import json
import logging
import threading
import time

import errors
import push
import roidmi_tracker
from miot import UNKNOWN_OUTCOME, MiioError, NoAnswer
from phones import _read, _write_atomically

log = logging.getLogger("hub.roidmi")

MODEL = "roidmi.vacuum.v60"
PROPERTIES = {
    "firmware": (1, 4),
    "state": (2, 1),
    "error": (2, 2),
    "fan": (2, 4),
    "mode": (2, 8),
    "battery": (3, 1),
    "charging": (3, 2),
    "mop": (8, 1),
    "area": (8, 7),
    "water": (8, 11),
    "seconds": (8, 19),
    "double_clean": (8, 20),
    "memory": (13, 5),
    "task": (14, 1),
}
NEVER_READ = {(8, 8)}
STATUS = ["state", "error", "task", "battery", "charging", "area", "seconds", "memory"]
MAP_CAPABILITIES = ["map", "rooms", "area", "spot"]
ROOMS_TASK, SPOT_TASK = 2, 4
SPOT_MM = 1600
AREA = ("划区", 300, "4", "area")
SPOT = ("定点", 301, "5", "point")
READ_TRIES = 3
SLEEPING, IDLE, PAUSED, CLEANING, RETURNING, CHARGING, FAULT, REMOTE, FULL, OFF, RETURN_PAUSED = range(1, 12)
ACTIVITIES = {
    SLEEPING: "idle",
    IDLE: "idle",
    PAUSED: "paused",
    CLEANING: "cleaning",
    RETURNING: "returning",
    CHARGING: "charging",
    FAULT: "idle",
    FULL: "docked",
    RETURN_PAUSED: "paused",
}
BUSY = {"cleaning", "paused", "returning"}
TASK_MODES = {1: "auto", 9: "auto", 8: "rooms", 2: "area", 4: "spot"}
CHARGING_NOW = 1
FANS = {"off": 0, "quiet": 1, "standard": 2, "max": 3, "max_plus": 4}
MODES = {"sweep": 0, "mop": 1, "sweep_and_mop": 2}
WATERS = {"off": 0, "low": 1, "medium": 2, "high": 3, "ultra": 4}
SETTINGS = {"fan": FANS, "mode": MODES, "water": WATERS}
WHOLE_HOME = 1
SWEEP_MODE, CLEAN_INFO = 1, 2
ACTIONS = {
    "start": ((14, 1), (SWEEP_MODE, CLEAN_INFO), lambda r: r.get("task") not in (None, 0) or r.get("state") == CLEANING),
    "pause": ((8, 8), (), lambda r: r.get("state") in (PAUSED, RETURN_PAUSED)),
    "resume": ((8, 5), (), lambda r: r.get("state") in (CLEANING, RETURNING)),
    "resume_home": ((8, 10), (), lambda r: r.get("state") == RETURNING),
    "stop": ((2, 2), (), lambda r: r.get("task") == 0),
    "dock": ((3, 1), (), lambda r: r.get("state") in (RETURNING, CHARGING, FULL)),
}
CONTROLS = {"pause", "resume", "stop", "dock"}
ENDED = {SLEEPING, IDLE, CHARGING, FULL}
PAUSES = {PAUSED, RETURN_PAUSED}
PAUSE_ENDS = {CLEANING, RETURNING, CHARGING, FULL}
LOW_BATTERY = {1, 2}
FAULTS = range(1, 26)
POLL_SECONDS = 15
ONLINE_SECONDS = 60
NO_JOB = "robot"
RESUME_DELAY = 300
MAX_TRIES = 2
UNREAD_LIMIT = 30 * 60
MIN_BATTERY = 20
UNREACHABLE_SECONDS = 10 * 60
UNREACHABLE_TRIES = 8
RETRY_LIMIT = 3600


def _key(name):
    siid, piid = PROPERTIES[name]
    return f"{siid}.{piid}"


def _choice(table, value):
    return next((k for k, v in table.items() if v == value), None)


def _number(value):
    return isinstance(value, int) and not isinstance(value, bool)


def _owed(entry):
    fields = ("at", "tries", "next_at")
    return isinstance(entry, dict) and isinstance(entry.get("job"), str) and isinstance(entry.get("ended"), bool) and all(_number(entry.get(f)) for f in fields)


def _rooms(rooms, found):
    known = {room["id"] for room in found["rooms"]}
    if not isinstance(rooms, list) or not rooms or len(set(map(str, rooms))) != len(rooms) or not all(isinstance(r, str) and r in known for r in rooms):
        raise errors.bad_request("rooms needs a list of the map's room ids, each once")
    return [int(r) for r in rooms]


def _area(corners):
    if not isinstance(corners, list) or len(corners) != 2 or not all(isinstance(p, list) and len(p) == 2 and all(map(_number, p)) for p in corners):
        raise errors.bad_request("area_mm needs two corners, [[x, y], [x, y]]")
    (x1, y1), (x2, y2) = corners
    if x1 == x2 or y1 == y2:
        raise errors.bad_request("an area has a width and a height")
    return min(x1, x2), min(y1, y2), max(x1, x2), max(y1, y2)


def _spot(point):
    if not isinstance(point, list) or len(point) != 2 or not all(map(_number, point)):
        raise errors.bad_request("spot_mm needs a point, [x, y]")
    x, y = point
    half = SPOT_MM // 2
    return x - half, y - half, x + half, y + half


def _clean_info(info):
    return json.dumps(info, ensure_ascii=False, separators=(",", ":"))


def _extra(kind, box):
    name, area_id, tag, mode = kind
    left, bottom, right, top = box
    corners = [[left, top], [right, top], [right, bottom], [left, bottom]]
    return {"name": name, "id": area_id, "tag": tag, "vertexs": corners, "active": "normal", "mode": mode}


def status_of(reading, now):
    state = reading.get("state")
    activity = ACTIVITIES.get(state, "unknown")
    busy = activity in BUSY
    task = reading.get("task")
    error = reading.get("error")
    return {
        "activity": activity,
        "battery": reading.get("battery"),
        "charging": reading.get("charging") == CHARGING_NOW,
        "errors": [error] if error in FAULTS else [],
        "clean": {
            "mode": TASK_MODES.get(task, "other") if task else None,
            "area_m2": reading.get("area") if busy else None,
            "seconds": reading.get("seconds") if busy else None,
        },
        "read_at": int(now),
    }


class Roidmi:
    """The ROIDMI behind its miio client; every call holds the Gate."""

    def __init__(self, robot_id, name, client, gate, watch, clock=time.time, configured_firmware=None, static_map=None, names=None, map_cleaning=False, tracker=None):
        self.id = robot_id
        self._name = name
        self._client = client
        self._gate = gate
        self._watch = watch
        self._clock = clock
        self.firmware = configured_firmware or None
        self._static_map = static_map
        self._names = names
        self._map_cleaning = map_cleaning
        self._tracker = tracker

    def summary(self):
        return {
            "id": self.id,
            "kind": "roidmi",
            "name": self._name,
            "model": MODEL,
            "online": self._watch.online(),
            "capabilities": self._capabilities(),
            "map": self._map_file(),
        }

    def _capabilities(self):
        found = self._usable_map()
        if not found:
            return []
        return [c for c in MAP_CAPABILITIES if c != "rooms" or found["rooms"]] + (["trace"] if self._tracker else [])

    def _found(self):
        if self._tracker:
            return self._tracker.robot_map()
        found = self._static_map.load() if self._static_map else None
        return (found, self._static_map.saved_at) if found else None

    def _map_file(self):
        found = self._found()
        return {"id": found[0]["map"], "saved_at": found[1]} if found else None

    def _usable_map(self, memory=None):
        found = self._found()
        memory = self._watch.memory if memory is None else memory
        return found[0] if found and memory is True and not self._remapped(found[1]) else None

    def _remapped(self, saved_at):
        remapped_at = self._watch.remapped_at
        return remapped_at is not None and (saved_at or 0) <= remapped_at

    def _map(self, memory=None):
        found = self._usable_map(memory)
        if found:
            return found
        source = "the robot uploads a newer one" if self._tracker else "the file is replaced"
        if self._found():
            if self._watch.memory is True:
                raise errors.unsupported(f"map memory (13.5) went off and on again after the map was saved, so the map isn't used until {source}")
            raise errors.unsupported("map memory (13.5) is off on the robot, or not read yet, so the map isn't used")
        raise errors.unsupported("the tracker has no map upload from the robot yet" if self._tracker else "this robot has no map yet")

    def read(self, names, tries=READ_TRIES):
        keys = [PROPERTIES[n] for n in names]
        if NEVER_READ & set(keys):
            raise ValueError("that property is never read")
        params = [{"did": _key(n), "siid": s, "piid": p} for n, (s, p) in zip(names, keys)]
        for attempt in range(tries):
            try:
                answer = self._client.call("get_properties", params)
                break
            except NoAnswer as e:
                failure = e
            except MiioError as e:
                if e.code != UNKNOWN_OUTCOME:
                    raise errors.refused(f"the robot refused the read: {e.code}") from e
                failure = e
            log.info("read try %d of %d failed: %s", attempt + 1, tries, failure)
        else:
            raise errors.unreachable("the robot didn't answer")
        items = answer if isinstance(answer, list) else []
        values = {i.get("did"): i.get("value") for i in items if isinstance(i, dict) and i.get("code", 0) == 0}
        return {n: values.get(_key(n)) for n in names}

    def read_firmware(self):
        with self._gate.rest():
            reported = self.read(["firmware"])["firmware"]
        if reported:
            self.firmware = reported
        log.info("firmware %s, %s", self.firmware, "reported by the robot" if reported else "from ROIDMI_FIRMWARE")

    def _status(self):
        return status_of(self.read(STATUS), self._clock())

    def status(self):
        with self._gate.rest():
            return self._status()

    def clean(self, request):
        mode = request.get("mode")
        if mode == "auto":
            return self._send("start", [WHOLE_HOME, ""])
        if mode not in ("rooms", "area", "spot"):
            raise errors.bad_request("mode is auto, rooms, area or spot")
        found = self._map()
        mid = int(found["map"])
        if mode == "rooms":
            task, info = ROOMS_TASK, {"mapId": mid, "segmentId": _rooms(request.get("rooms"), found)}
        elif mode == "area":
            task, info = ROOMS_TASK, {"MapId": mid, "ExtraAreas": [_extra(AREA, _area(request.get("area_mm")))]}
        else:
            task, info = SPOT_TASK, {"MapId": mid, "ExtraAreas": _extra(SPOT, _spot(request.get("spot_mm")))}
        if not self._map_cleaning:
            raise errors.refused(f"{mode} cleaning is off until its first live try; ROIDMI_MAP_CLEANING turns it on")
        with self._gate.rest():
            return self._send("start", [task, _clean_info(info)])

    def control(self, action):
        if action not in CONTROLS:
            raise errors.unsupported(f"{action} isn't supported on this robot yet")
        with self._gate.rest():
            status = self._send(action)
            if action in ("stop", "dock"):
                self._watch.stopped_by_app()
        return status

    def resume(self, going_home, wanted):
        with self._gate.rest():
            if not wanted():
                return None
            return self._send("resume_home" if going_home else "resume")

    def _send(self, action, values=()):
        (siid, aiid), piids, took = ACTIONS[action]
        ins = [{"piid": piid, "value": value} for piid, value in zip(piids, values, strict=True)]
        try:
            answer = self._client.call("action", {"did": f"call-{siid}-{aiid}", "siid": siid, "aiid": aiid, "in": ins})
        except (NoAnswer, MiioError) as e:
            if isinstance(e, MiioError) and e.code != UNKNOWN_OUTCOME:
                raise errors.refused(f"the robot refused {action}: {e.code}") from e
            return self._checked(action, took, e)
        code = answer.get("code") if isinstance(answer, dict) else None
        if code != 0:
            raise errors.refused(f"the robot refused {action}: {code}")
        try:
            return self._status()
        except errors.ApiError as e:
            log.warning("%s took, but the status after it wasn't read: %s", action, e.detail)
            return status_of({}, self._clock())

    def _checked(self, action, took, failure):
        log.warning("%s has no answer (%s), reading the state", action, failure)
        try:
            reading = self.read(STATUS)
        except errors.ApiError as e:
            raise errors.unreachable("outcome_unknown") from e
        if not took(reading):
            raise errors.unreachable("outcome_unknown", **status_of(reading, self._clock()))
        return status_of(reading, self._clock())

    def settings(self):
        with self._gate.rest():
            return self._settings()

    def _settings(self):
        reading = self.read(["fan", "mode", "water", "mop", "double_clean"])
        double = reading["double_clean"]
        return {
            "fan": _choice(FANS, reading["fan"]),
            "mode": _choice(MODES, reading["mode"]),
            "water": _choice(WATERS, reading["water"]),
            "mop_attached": reading["mop"] in (1, True),
            "double_clean": double in (1, True) if double in (0, 1) else None,
            "firmware": self.firmware,
        }

    def patch_settings(self, changes):
        writes = []
        for key, value in changes.items():
            if key == "double_clean" and isinstance(value, bool):
                writes.append((key, value))
            elif key not in SETTINGS or isinstance(value, bool) or value not in SETTINGS[key]:
                raise errors.bad_request(f"{key}: not a setting this robot takes, or not a value it takes")
            else:
                writes.append((key, SETTINGS[key][value]))
        with self._gate.rest():
            for key, value in writes:
                self._write(key, value)
            return self._settings()

    def _write(self, name, value):
        siid, piid = PROPERTIES[name]
        params = [{"did": _key(name), "siid": siid, "piid": piid, "value": value}]
        for attempt in range(2):
            try:
                answer = self._client.call("set_properties", params)
            except (NoAnswer, MiioError) as e:
                if isinstance(e, MiioError) and e.code != UNKNOWN_OUTCOME:
                    raise errors.refused(f"the robot refused {name}: {e.code}") from e
                log.warning("writing %s has no answer (%s), reading it back", name, e)
                if self._read_back(name) == value:
                    return
                continue
            code = answer[0].get("code") if isinstance(answer, list) and answer and isinstance(answer[0], dict) else None
            if code != 0:
                raise errors.refused(f"the robot refused {name}: {code}")
            return
        raise errors.unreachable("outcome_unknown")

    def _read_back(self, name):
        try:
            return self.read([name])[name]
        except errors.ApiError:
            return None

    def consumables(self):
        raise errors.unsupported("this robot has no consumables yet")

    def reset_consumable(self, name):
        raise errors.unsupported("this robot has no consumables yet")

    def map(self):
        found = self._map()
        names = self._names.get(self.id, found["map"]) if self._names else {}
        where = self._where()
        rooms = [{**room, "name": names.get(room["id"], room["name"])} for room in found["rooms"]]
        return {**found, "rooms": rooms, "robot_mm": where["robot_mm"] if where else None}

    def _live(self):
        return self._tracker.fresh()[0] if self._tracker else None

    def _where(self):
        return self._tracker.where() if self._tracker else None

    def _cadence(self, live):
        return {"posted_at": live["posted_at"] if live else None, "cadence_s": roidmi_tracker.CADENCE_SECONDS} if self._tracker else {}

    def positions(self):
        found = self._map()
        where = self._where()
        return {"map": found["map"], "robot_mm": where["robot_mm"] if where else None, "dock_mm": found["dock_mm"], **self._cadence(where)}

    def alert_positions(self):
        since = self._watch.out_of_sight_since()
        found = self._map(self._watch.saved_memory if since is not None else None)
        if not self._tracker:
            pose = None
        elif since is None:
            pose = self._tracker.alert_pose()
        else:
            pose = self._tracker.last_pose(since)
        return {"map": found["map"], "robot_mm": pose["robot_mm"] if pose else None, "robot_at": pose["posted_at"] if pose else None, "dock_mm": found["dock_mm"]}

    def trace(self, since, trace=None):
        if not self._tracker:
            raise errors.unsupported("this robot has no trace without the tracker")
        self._map()
        live = self._live()
        if live is None:
            return {"trace": trace if since else None, "start": since, "total": since, "points": [], **self._cadence(live)}
        points = live["points"]
        if since > len(points) or trace not in (None, live["trace"]):
            since = 0
        return {"trace": live["trace"], "start": since, "total": len(points), "points": points[since : since + roidmi_tracker.TRACE_POINTS], **self._cadence(live)}

    def zones(self):
        raise errors.unsupported("this robot has no zones yet")

    def put_zones(self, request):
        raise errors.unsupported("this robot has no zones yet")

    def schedules(self):
        raise errors.unsupported("this robot has no schedules yet")

    def put_schedules(self, request):
        raise errors.unsupported("this robot has no schedules yet")


class Watch:
    """Polls the robot every 15 s, follows jobs, sends the pushes, resumes after an error while `resumes` is on, and counts a post to the `tracker` as hearing from it."""

    def __init__(self, robot_id, path, send, pushes, clock=time.time, resumes=False, tracker=None):
        self._robot = robot_id
        self._path = path
        self._send = send
        self._pushes = pushes
        self._resumes = resumes
        self._clock = clock
        self._tracker = tracker
        self._lock = threading.Lock()
        self._state = self._load()
        self._seen = None
        self._other = 0
        self.memory = None

    def _load(self):
        state = _read(self._path, {})
        empty = {"job": None, "loose": [], "last": NO_JOB, "memory": None, "remapped_at": None, "owed": []}
        if not isinstance(state, dict) or not isinstance(state.get("job") or {}, dict):
            log.error("%s doesn't hold a job, so it starts empty", self._path)
            return empty
        loaded = {**empty, **{k: state[k] for k in empty if k in state}}
        if not isinstance(loaded["memory"], bool):
            loaded["memory"] = None
        if not _number(loaded["remapped_at"]):
            loaded["remapped_at"] = None
        owed = loaded["owed"] if isinstance(loaded["owed"], list) else None
        loaded["owed"] = [o for o in owed or [] if _owed(o)]
        if owed is None or len(loaded["owed"]) != len(owed):
            log.error("%s holds a malformed owed reachable, so it is left out", self._path)
        return loaded

    @property
    def remapped_at(self):
        return self._state["remapped_at"]

    @property
    def saved_memory(self):
        return self._state["memory"]

    def _remember_memory(self, memory):
        with self._lock:
            if memory == self._state["memory"]:
                return
            if self._state["memory"] is False and memory:
                log.info("map memory turned on again, so the map file is left out until it is replaced")
                self._state["remapped_at"] = int(self._clock())
            self._state["memory"] = memory
            self._save()

    def online(self):
        return self._seen is not None and self._clock() - self._seen < ONLINE_SECONDS

    def stopped_by_app(self):
        with self._lock:
            if self._state["job"]:
                self._state["job"]["stopped"] = True
                self._state["job"]["check"] = None
                self._save()

    def _save(self):
        _write_atomically(self._path, self._state)

    def out_of_sight_since(self):
        with self._lock:
            job = self._state["job"]
            lost = job.get("unreachable") if job else None
            return int(job["key"]) - 2 * POLL_SECONDS if lost and not lost["back"] else None

    def _heard(self, job, now):
        posted = self._tracker.last_post() if self._tracker else None
        posted = min(posted, now) if _number(posted) and posted >= int(job["key"]) else None
        return max((t for t in (job.get("answered_at"), posted) if t is not None), default=None)

    def _silent(self):
        now = int(self._clock())
        with self._lock:
            job = self._state["job"]
            lost = job.get("unreachable") if job else None
            if not job or (lost and not lost["back"]):
                return []
            if self._tracker and not self._tracker.tried():
                log.info("job %s: the tracker isn't read yet, so this silence isn't counted", job["key"])
                return []
            job["silent"] = True
            heard = self._heard(job, now)
            quiet = now - (job.setdefault("silent_since", now) if heard is None else heard)
            if quiet < UNREACHABLE_SECONDS:
                self._save()
                return []
            log.warning("job %s: no poll answer and no tracker post for %d s, so the unreachable push goes", job["key"], quiet)
            job["unreachable"] = {"at": now, "last_seen": heard, "sent": False, "back": False, "tries": 0, "next_at": now}
            self._save()
            return [self._unreachable(job)]

    def _unsent(self):
        now = int(self._clock())
        with self._lock:
            owed = [push.reachable(self._robot, o["job"], o["ended"], o["at"]) for o in self._state["owed"] if now >= o["next_at"]]
        if self._tracker and not self._tracker.tried():
            return owed
        with self._lock:
            job = self._state["job"]
            lost = job.get("unreachable") if job else None
            due = lost and not lost["sent"] and not lost["back"] and lost.get("tries", 0) < UNREACHABLE_TRIES and now >= lost.get("next_at", 0)
            return owed + ([self._unreachable(job)] if due else [])

    def _unreachable(self, job):
        lost = job["unreachable"]
        return push.unreachable(self._robot, job["key"], lost["last_seen"], lost["at"])

    def _sent(self, message, delivered):
        data = message["message"]["data"]
        with self._lock:
            if data["type"] == "reachable":
                self._owe(data, delivered)
                return
            job = self._state["job"]
            lost = job.get("unreachable") if job else None
            if data["type"] != "unreachable" or not lost or job["key"] != data["job"]:
                return
            if delivered:
                lost["sent"] = True
            else:
                lost["tries"] = lost.get("tries", 0) + 1
                lost["next_at"] = int(self._clock()) + min(POLL_SECONDS * 2 ** lost["tries"], RETRY_LIMIT)
                if lost["tries"] >= UNREACHABLE_TRIES:
                    log.error("job %s: the unreachable push failed %d times, so it is dropped", job["key"], lost["tries"])
            self._save()

    def _owe(self, data, delivered):
        owed = self._state["owed"]
        tries = next((o["tries"] for o in owed if o["job"] == data["job"] and o["at"] == int(data["at"])), 0) + 1
        owed = [o for o in owed if o["job"] != data["job"]]
        if not delivered and tries < UNREACHABLE_TRIES:
            due = int(self._clock()) + min(POLL_SECONDS * 2**tries, RETRY_LIMIT)
            owed.append({"job": data["job"], "ended": data["ended"] == "true", "at": int(data["at"]), "tries": tries, "next_at": due})
        elif not delivered:
            log.error("job %s: the reachable push failed %d times, so it is dropped", data["job"], tries)
        self._state["owed"] = owed
        self._save()

    def tick(self, driver, gate):
        with gate.poll() as free:
            if not free:
                log.debug("poll skipped, a request is waiting")
                return
            try:
                reading = driver.read(STATUS, tries=1)
            except errors.ApiError as e:
                log.info("poll failed: %s", e.detail)
                reading = None
        messages = self._unsent()
        if reading is None:
            messages += self._silent()
        else:
            self._seen = self._clock()
            if isinstance(reading.get("memory"), bool) and reading["memory"] != self.memory:
                log.info("map memory %s", "on" if reading["memory"] else "off, so the map capabilities are left out")
                self.memory = reading["memory"]
            if isinstance(reading.get("memory"), bool):
                self._remember_memory(reading["memory"])
            messages += self.observe(reading)
        checked, resume = self.check(reading)
        messages += checked
        if resume:
            messages += self._resume(driver, *resume)
        for message in messages:
            self._sent(message, self._deliver(message))

    def check(self, reading):
        now = int(self._clock())
        with self._lock:
            job = self._state["job"]
            pending = job.get("check") if job else None
            if not pending or now < pending["at"]:
                return [], None
            messages, resume = self._decide(job, pending, reading, now)
            if messages and not self._resumes:
                log.info("job %s: ROIDMI_RESUME is off, so %s isn't sent", job["key"], messages[0]["message"]["data"]["type"])
                messages = []
            self._save()
        return messages, resume

    def _decide(self, job, pending, reading, now):
        code = pending["code"]
        values = [(reading or {}).get(k) for k in ("state", "task", "battery", "error")]
        if not all(isinstance(v, int) for v in values):
            pending["unread_since"] = pending.get("unread_since") or now
            if now - pending["unread_since"] < UNREAD_LIMIT:
                log.info("job %s: robot unread, checked again on the next poll", job["key"])
                return [], None
            return self._not_resumed(job, code, f"robot unread for {UNREAD_LIMIT} s", "unread"), None
        pending["unread_since"] = None
        state, task, battery, _ = values
        seen = f"state={state} task={task} battery={battery}"
        if state not in (PAUSED, RETURN_PAUSED) or not task:
            return self._not_resumed(job, code, "robot is not paused in this job", seen), None
        tries = job["tries"].get(str(code), 0)
        if tries >= MAX_TRIES:
            log.info("job %s: still stuck on %s after %d tries (%s)", job["key"], code, tries, seen)
            job["check"] = None
            return [push.gave_up(self._robot, job["key"], code, tries, now)], None
        if battery < MIN_BATTERY:
            log.info("job %s: battery too low to resume (%s)", job["key"], seen)
            job["check"] = None
            return [push.low_battery(self._robot, job["key"], code, battery, now)], None
        going_home = state == RETURN_PAUSED
        if not self._resumes:
            log.info("job %s: would resume%s after error %s (%s)", job["key"], " going home" if going_home else "", code, seen)
            job["check"] = None
            return [], None
        job["tries"][str(code)] = tries + 1
        pending["at"] = now + RESUME_DELAY
        return [], (job["key"], code, tries + 1, going_home)

    def _not_resumed(self, job, code, why, seen):
        log.info("job %s: %s, no resume (%s)", job["key"], why, seen)
        job["check"] = None
        return [push.not_resumed(self._robot, job["key"], code, int(self._clock()))]

    def _resume(self, driver, key, code, attempt, going_home):
        try:
            sent = driver.resume(going_home, lambda: self._wanted(key))
        except errors.ApiError as e:
            log.warning("job %s: resume try %d failed: %s", key, attempt, e.detail)
            return []
        if sent is None:
            log.info("job %s: stopped or recovered before the resume, so it isn't sent", key)
            return []
        build = push.docking if going_home else push.resumed
        return [build(self._robot, key, code, attempt, MAX_TRIES, int(self._clock()))]

    def _wanted(self, key):
        with self._lock:
            job = self._state["job"]
            return bool(job and job["key"] == key and job.get("check"))

    def _arm(self, job, error, state, charging, now):
        if not error or state in (CLEANING, RETURNING, CHARGING, FULL) or charging == CHARGING_NOW:
            job["check"] = None
            job["armed"] = []
        elif error not in job["armed"]:
            job["armed"].append(error)
            if LOW_BATTERY & set(job["armed"]) or job["stopped"]:
                job["check"] = None
            elif not job.get("check"):
                job["check"] = {"code": error, "at": now + RESUME_DELAY, "unread_since": None}

    def observe(self, reading):
        task, state, code = reading.get("task"), reading.get("state"), reading.get("error")
        if not all(isinstance(v, int) for v in (task, state, code)):
            log.info("poll left out: task, state or error unread")
            with self._lock:
                if self._state["job"]:
                    self._state["job"]["answered_at"] = int(self._clock())
                    self._save()
            return []
        error = code if code in FAULTS else 0
        if code != self._other:
            if code and not error:
                log.info("code %s in the error property isn't a fault, so it is ignored", code)
            self._other = code
        now = int(self._clock())
        messages = []
        with self._lock:
            job = self._state["job"]
            slept = job.get("slept") if job else None
            if slept and (task or state in PAUSE_ENDS and self._restarted(reading.get("seconds"), slept["seconds"])):
                messages += self._woke(job, slept["seconds"], reading.get("seconds"), now)
                job = self._state["job"]
            if job is None and task:
                job = self._state["job"] = {"key": str(now), "area": None, "seconds": None, "errors": [], "stopped": False}
                log.info("job %s started", job["key"])
            before = job["seconds"] if job else None
            gap = self._answered(job, now) if job else False
            lost = job.get("unreachable") if job else None
            back = bool(lost and not lost["back"])
            held = bool(job) and not task and not error and not job["stopped"] and self._asleep(job, state)
            ends = bool(job) and not task and state in ENDED and not held
            if held and not job.get("slept"):
                log.info("job %s: the robot fell asleep paused, so the job stays open", job["key"])
                job["slept"] = {"seconds": before}
            if job:
                job["paused"] = state in PAUSES or (bool(job.get("paused")) and state not in PAUSE_ENDS)
                job["faulted"] = state == FAULT or (bool(job.get("faulted")) and state not in PAUSE_ENDS)
            if back:
                lost["back"] = True
                log.info("job %s: the robot answers again%s", job["key"], "" if lost["sent"] else ", before the unreachable push went, so neither goes")
                if lost["sent"] and not ends:
                    messages.append(push.reachable(self._robot, job["key"], False, now))
            if job:
                job.setdefault("tries", {})
                job.setdefault("armed", [])
            if job and not held and (not job.get("slept") or not _number(job["slept"]["seconds"]) or self._restarted(reading.get("seconds"), job["slept"]["seconds"])):
                job["area"] = self._figure(job["area"], reading.get("area"), task)
                job["seconds"] = self._figure(job["seconds"], reading.get("seconds"), task)
            if error and job and error not in job["errors"]:
                job["errors"].append(error)
                messages.append(self._error(job["key"], error, reading, now))
            elif error and back and lost["sent"]:
                log.info("job %s: back still with error %s, so it is sent again", job["key"], error)
                messages.append(self._error(job["key"], error, reading, now))
            if job:
                self._arm(job, error, state, reading.get("charging"), now)
            if error and not job and error not in self._state["loose"]:
                self._state["loose"].append(error)
                messages.append(self._error(self._state["last"], error, reading, now))
            if not error:
                self._state["loose"] = []
            if ends:
                log.info("job %s ended", job["key"])
                unknown = self._unknown_end(back, gap, before, reading.get("seconds"))
                if unknown:
                    log.info("job %s: %s, so no finished (the robot reports %s m² in %s s)", job["key"], unknown, reading.get("area"), reading.get("seconds"))
                    if back and lost["sent"]:
                        messages.append(push.reachable(self._robot, job["key"], True, now))
                elif state == SLEEPING and job["faulted"]:
                    log.info("job %s: the robot fell asleep in its fault state, so no finished", job["key"])
                elif not error and not job["stopped"]:
                    messages.append(push.finished(self._robot, job["key"], job["area"] or 0, job["seconds"] or 0, now))
                self._state["job"] = None
                self._state["last"] = job["key"]
                if error:
                    self._state["loose"] = list(job["errors"])
            self._save()
        return messages

    def _answered(self, job, now):
        job["answered_at"] = now
        job.pop("silent_since", None)
        return job.pop("silent", False)

    @staticmethod
    def _restarted(before, seconds):
        return _number(before) and _number(seconds) and seconds < before

    @staticmethod
    def _figure(kept, read, task):
        if read is None or not task and _number(kept) and _number(read) and read < kept:
            return kept
        return read

    @staticmethod
    def _asleep(job, state):
        return state == SLEEPING and bool(job.get("paused")) or state in (SLEEPING, IDLE) and bool(job.get("slept"))

    def _woke(self, job, before, seconds, now):
        if self._restarted(before, seconds):
            log.info("job %s: a new clean started while it slept paused, so it closes with no finished", job["key"])
            lost = job.get("unreachable")
            self._state["job"] = None
            if lost and lost["sent"] and not lost["back"]:
                return [push.reachable(self._robot, job["key"], True, now)]
        elif not _number(before) or _number(seconds) and seconds > before:
            log.info("job %s: resumed after its sleep", job["key"])
            job["slept"] = None
        return []

    def _unknown_end(self, back, gap, before, seconds):
        if back:
            return f"it ended out of sight, over at least {UNREACHABLE_SECONDS} s unanswered"
        if gap and self._restarted(before, seconds):
            return f"its clean time went back from {before} s to {seconds} s over missed polls"
        return None

    def _error(self, job, code, reading, now):
        if code in LOW_BATTERY:
            return push.low_battery(self._robot, job, code, reading.get("battery") or 0, now)
        return push.error(self._robot, job, code, now)

    def _deliver(self, message):
        kind = message["message"]["data"]["type"]
        if not self._pushes:
            log.info("push %s not sent, ROIDMI_PUSHES is off", kind)
            return True
        try:
            self._send(message)
            log.info("push %s sent", kind)
            return True
        except Exception:
            log.exception("push %s failed", kind)
            return False


def poll_forever(watch, driver, gate, beat, stopping, seconds=POLL_SECONDS):
    while not stopping.is_set():
        try:
            watch.tick(driver, gate)
        except Exception:
            log.exception("poll failed")
        beat()
        stopping.wait(seconds)
