"""The Ecovacs driver: every call the app made to Bumper, behind the neutral API."""

import hashlib
import http.client
import json
import logging
import random
import re
import threading
import time
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

import ecovacs_map
import errors

log = logging.getLogger("hub.ecovacs")

TIMEOUT = re.compile(r"time[d ]?\s*out", re.IGNORECASE)
CAPABILITIES = ["map", "rooms", "area", "zones", "schedules", "dnd", "consumables", "trace"]
TRACE_PAGE = 200
TRACE_POINTS = 1000
TRACE_SECONDS = 10
FANS = {"quiet": 1000, "standard": 0, "max": 1, "max_plus": 2}
WATERS = {"low": 1, "medium": 2, "high": 3, "ultra": 4}
CONSUMABLES = {"main_brush": "brush", "side_brush": "sideBrush", "filter": "heap", "unit_care": "unitCare", "fragrance": "dModule"}
SWITCHES = {
    "continuous_cleaning": "setBreakPoint",
    "advanced_mode": "setAdvancedMode",
    "true_detect": "setTrueDetect",
    "auto_empty": "setAutoEmpty",
}
SWITCH_READS = {
    "continuous_cleaning": "getBreakPoint",
    "advanced_mode": "getAdvancedMode",
    "true_detect": "getTrueDetect",
    "auto_empty": "getAutoEmpty",
}
MODES = {"auto": "auto", "spotArea": "rooms", "customArea": "area"}
BUSY = {"cleaning", "paused", "returning"}
CONTROLS = {
    "pause": ("clean_V2", {"act": "pause"}),
    "resume": ("clean_V2", {"act": "resume"}),
    "stop": ("clean_V2", {"act": "stop"}),
    "dock": ("charge", {"act": "go"}),
    "locate": ("playSound", {}),
}
PARALLEL_CALLS = 4
DAYS = 7
REACH_MM = 20000
MIN_MM = 300
ZONE_LIMIT = 20


class Refused(Exception):
    def __init__(self, name, detail):
        super().__init__(f"{name}: {detail}")
        self.name = name
        self.detail = detail


def _http_post(url, body):
    request = urllib.request.Request(url, json.dumps(body).encode(), {"Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=40) as response:
        return json.load(response)


class Link:
    """Bumper's REST API: its device list, and commands relayed to a robot."""

    def __init__(self, base, post=_http_post, clock=time.time, offset=lambda: time.localtime().tm_gmtoff // 60):
        self._base = base.rstrip("/")
        self._post = post
        self._clock = clock
        self._offset = offset

    def _send(self, path, body):
        try:
            answer = self._post(f"{self._base}{path}", body)
        except urllib.error.HTTPError as e:
            raise errors.unreachable(f"Bumper answered HTTP {e.code}") from e
        except (OSError, ValueError, http.client.HTTPException) as e:
            raise errors.unreachable(f"Bumper didn't answer: {e}") from e
        if not isinstance(answer, dict):
            raise errors.unreachable("Bumper answered something other than a JSON object")
        return answer

    def devices(self):
        devices = self._send("/api/appsvr/app.do", {"todo": "GetGlobalDeviceList"}).get("devices")
        if not isinstance(devices, list):
            raise errors.unreachable("Bumper's device list has no devices")
        return [d for d in devices if isinstance(d, dict)]

    def command(self, device, name, data):
        request = {
            "cmdName": name,
            "payload": {
                "header": {"ts": str(int(self._clock() * 1000)), "tzm": self._offset(), "pri": "1", "ver": "0.0.50"},
                "body": {"data": data},
            },
            "toId": device["did"],
            "toRes": device.get("resource", ""),
            "toType": device.get("class", ""),
            "payloadType": "j",
            "td": "q",
        }
        answer = self._send("/api/iot/devmanager.do", request)
        if answer.get("ret") != "ok":
            raise Refused(name, str(answer.get("debug") or answer.get("error") or ""))
        body = (answer.get("resp") or {}).get("body")
        if not isinstance(body, dict):
            raise Refused(name, "empty response")
        if _int(body.get("code")) not in (0, None):
            raise Refused(name, f"{body.get('msg')} ({body.get('code')})")
        return body.get("data")


def _int(value):
    try:
        return int(str(value))
    except ValueError:
        return None


def _flag(value):
    number = _int(value) if value is not None else None
    return None if number is None else number == 1


def _obj(value):
    return value if isinstance(value, dict) else None


def _clock(text):
    parts = [_int(p.strip()) for p in str(text).split(":")]
    if len(parts) != 2 or None in parts or not 0 <= parts[0] <= 23 or not 0 <= parts[1] <= 59:
        return None
    return f"{parts[0]:02d}:{parts[1]:02d}"


def _robot_clock(text):
    hour, minute = text.split(":")
    return f"{int(hour)}:{int(minute)}"


def _bit(on):
    return 1 if on else 0


def status_of(clean, charge, battery, error, stats):
    state = clean.get("state")
    clean_state = _obj(clean.get("cleanState")) or {}
    level = _int((battery or {}).get("value")) if battery else None
    if state == "clean":
        activity = "paused" if clean_state.get("motionState") == "pause" else "cleaning"
    elif state == "goCharging":
        activity = "returning"
    elif state == "idle":
        if charge and _flag(charge.get("isCharging")) and level != 100:
            activity = "charging"
        elif charge and charge.get("mode") == "slot":
            activity = "docked"
        else:
            activity = "idle"
    else:
        activity = "unknown"
    codes = (error or {}).get("code", [])
    busy = activity in BUSY
    clean_type = (_obj(clean_state.get("content")) or {}).get("type")
    return {
        "activity": activity,
        "battery": level,
        "charging": bool(charge and _flag(charge.get("isCharging"))),
        "errors": [c for c in (_int(c) for c in (codes if isinstance(codes, list) else [codes])) if c],
        "clean": {
            "mode": MODES.get(clean_type, "other") if clean_type else None,
            "area_m2": _int(stats.get("area")) if stats and busy else None,
            "seconds": _int(stats.get("time")) if stats and busy else None,
        },
    }


def settings_of(reads):
    speed, water, count, block, volume, network = (
        reads.get(n) for n in ("getSpeed", "getWaterInfo", "getCleanCount", "getBlock", "getVolume", "getNetInfo")
    )
    fan = _int((speed or {}).get("speed"))
    amount = _int((water or {}).get("amount"))
    return {
        "fan": next((k for k, v in FANS.items() if v == fan), None) if speed else None,
        "water": next((k for k, v in WATERS.items() if v == amount), None) if water else None,
        "mop_attached": bool(water and _flag(water.get("enable"))),
        "passes": _int(count.get("count")) if count else None,
        "dnd": {
            "enabled": _flag(block.get("enable")) is True,
            "start": _clock(block.get("start")) or "22:00",
            "end": _clock(block.get("end")) or "08:00",
        }
        if block
        else None,
        "volume": _int(volume.get("volume")) if volume else None,
        "volume_max": (_int(volume.get("total")) if volume else None) or 10,
        "switches": {
            key: _flag(reads[name].get("enable")) for key, name in SWITCH_READS.items() if reads.get(name)
        },
        "network": {key: str(network.get(key, "")) for key in ("ssid", "ip", "mac", "rssi")} if network else None,
    }


def consumables_of(life):
    keys = {v: k for k, v in CONSUMABLES.items()}
    listed = []
    for item in life if isinstance(life, list) else []:
        if isinstance(item, dict) and item.get("type") in keys:
            left, total = _int(item.get("left")) or 0, _int(item.get("total")) or 0
            percent = max(0, min(100, left * 100 // total)) if total > 0 else 0
            listed.append({"name": keys[item["type"]], "left": left, "total": total, "percent": percent})
    return listed


def plan_of(stored):
    text = (_obj(stored.get("content")) or {}).get("jsonStr")
    try:
        plan = json.loads(text) if isinstance(text, str) else None
    except ValueError:
        return None
    return plan if isinstance(plan, dict) else None


def schedule_of(stored):
    content = _obj((plan_of(stored) or {}).get("content")) or {}
    kind = content.get("type", "")
    mode = {"auto": "auto", "spotArea": "rooms"}.get(kind, "other")
    rooms = [r for r in str(content.get("value", "")).split(",") if r.strip()] if mode == "rooms" else []
    return {
        "id": str(stored.get("sid", "")),
        "enabled": _flag(stored.get("enable")) is True,
        "days": str(stored.get("repeat", "")),
        "time": f"{_int(stored.get('hour')) or 0:02d}:{_int(stored.get('minute')) or 0:02d}",
        "mode": mode,
        "rooms": rooms,
        "map": str(stored.get("mid", "")),
    }


def schedules_etag(schedules):
    return hashlib.sha256(json.dumps(sorted(schedules, key=lambda s: s["id"])).encode()).hexdigest()[:16]


def _plan(existing, schedule):
    plan = json.loads(json.dumps(existing)) if existing else {"router": "plan"}
    content = _obj(plan.get("content"))
    if content is None:
        content = plan["content"] = {}
    content["type"] = "auto" if schedule["mode"] == "auto" else "spotArea"
    if schedule["mode"] == "auto":
        for key in ("value", "subtype", "areaName"):
            content.pop(key, None)
    else:
        content["value"] = ",".join(schedule["rooms"])
        content.setdefault("subtype", "0")
        content.setdefault("areaName", "")
    return plan


class Ecovacs:
    """One Ecovacs robot behind Bumper."""

    def __init__(self, link, device, names, pool=None, clock=time.time, new_sid=None, monotonic=time.monotonic):
        self._link = link
        self.device = device
        self._names = names
        self._pool = pool or ThreadPoolExecutor(PARALLEL_CALLS)
        self._clock = clock
        self._monotonic = monotonic
        self._new_sid = new_sid or (lambda: f"{int(clock() * 1000)}{random.randrange(10)}")
        self._writing = threading.Lock()

    @property
    def id(self):
        return self.device["did"]

    def summary(self):
        device = self.device
        return {
            "id": device.get("did", ""),
            "kind": "ecovacs",
            "name": device.get("nick") or device.get("deviceName") or device.get("name", ""),
            "model": device.get("deviceName", ""),
            "online": device.get("status") == 1,
            "capabilities": CAPABILITIES,
        }

    def _call(self, name, data=None):
        try:
            return self._link.command(self.device, name, {} if data is None else data)
        except Refused as e:
            if TIMEOUT.search(e.detail):
                raise errors.unreachable(f"the robot didn't answer {name}: {e.detail}") from e
            raise errors.refused(f"the robot refused {name}: {e.detail}") from e

    def _read(self, name, data=None):
        answer = self._call(name, data)
        if not isinstance(answer, dict):
            raise errors.refused(f"the robot sent no data for {name}")
        return answer

    def _optional(self, name, data=None):
        try:
            return self._link.command(self.device, name, {} if data is None else data)
        except Refused:
            return None

    def _optional_object(self, name, data=None):
        answer = self._optional(name, data)
        return answer if isinstance(answer, dict) else None

    def _all(self, calls):
        futures = [self._pool.submit(call) for call in calls]
        return [f.result() for f in futures]

    def status(self):
        clean, charge, battery, error, stats = self._all(
            [
                lambda: self._read("getCleanInfo_V2"),
                lambda: self._optional_object("getChargeState"),
                lambda: self._optional_object("getBattery"),
                lambda: self._optional_object("getError"),
                lambda: self._optional_object("getStats"),
            ]
        )
        return {**status_of(clean, charge, battery, error, stats), "read_at": int(self._clock())}

    def clean(self, request):
        mode = request.get("mode")
        if mode == "auto":
            content = {"type": "auto"}
        elif mode == "rooms":
            rooms = request.get("rooms")
            if not isinstance(rooms, list) or not rooms or not all(isinstance(r, str) and r for r in rooms):
                raise errors.bad_request("rooms needs a list of room ids")
            content = {"type": "spotArea", "value": ",".join(rooms)}
        elif mode == "area":
            corners = request.get("area_mm")
            if not _points(corners, 2):
                raise errors.bad_request("area_mm needs two corners, [[x, y], [x, y]]")
            (x1, y1), (x2, y2) = corners
            if x1 == x2 or y1 == y2:
                raise errors.bad_request("an area has a width and a height")
            content = {"type": "customArea", "value": f"{min(x1, x2)},{min(y1, y2)},{max(x1, x2)},{max(y1, y2)};"}
        elif mode == "spot":
            raise errors.unsupported("this robot has no spot cleaning")
        else:
            raise errors.bad_request("mode is auto, rooms, area or spot")
        self._call("clean_V2", {"act": "start", "content": content})
        return self.status()

    def control(self, action):
        name, data = CONTROLS[action]
        self._call(name, data)
        return self.status()

    def settings(self):
        names = ["getSpeed", "getWaterInfo", "getCleanCount", "getBlock", "getVolume", "getNetInfo", *SWITCH_READS.values()]
        answers = self._all([lambda n=n: self._optional_object(n) for n in names])
        return settings_of(dict(zip(names, answers)))

    def patch_settings(self, changes):
        writes = []
        for key, value in changes.items():
            if key == "switches" and isinstance(value, dict):
                writes.extend(self._switch(name, on) for name, on in value.items())
            else:
                writes.append(self._setting(key, value))
        for name, data in writes:
            self._call(name, data)
        return self.settings()

    def _setting(self, key, value):
        if key == "fan" and value in FANS:
            return "setSpeed", {"speed": FANS[value]}
        if key == "water" and value in WATERS:
            return "setWaterInfo", {"amount": WATERS[value]}
        if key == "passes" and type(value) is int and value >= 1:
            return "setCleanCount", {"count": value}
        if key == "volume" and type(value) is int and value >= 0:
            return "setVolume", {"volume": value}
        if key == "dnd" and isinstance(value, dict) and set(value) == {"enabled", "start", "end"}:
            start, end = _clock(value["start"]), _clock(value["end"])
            if isinstance(value["enabled"], bool) and start and end:
                return "setBlock", {"enable": _bit(value["enabled"]), "start": _robot_clock(start), "end": _robot_clock(end)}
        raise errors.bad_request(f"{key}: not a setting this robot takes, or not a value it takes")

    @staticmethod
    def _switch(name, on):
        if name in SWITCHES and isinstance(on, bool):
            return SWITCHES[name], {"enable": _bit(on)}
        raise errors.bad_request(f"switches.{name}: not a switch this robot has, or not true or false")

    def consumables(self):
        life = self._optional("getLifeSpan", list(CONSUMABLES.values()))
        totals = self._optional_object("getTotalStats")
        return {
            "consumables": consumables_of(life),
            "totals": {"area_m2": _int(totals.get("area")) or 0, "seconds": _int(totals.get("time")) or 0, "count": _int(totals.get("count")) or 0}
            if totals
            else None,
        }

    def reset_consumable(self, name):
        if name not in CONSUMABLES:
            raise errors.unsupported(f"no consumable named {name}")
        self._call("resetLifeSpan", {"type": CONSUMABLES[name]})
        return self.consumables()

    def map_in_use(self):
        info = self._read("getCachedMapInfo").get("info")
        for item in info if isinstance(info, list) else []:
            if isinstance(item, dict) and _int(item.get("using")) == 1:
                return str(item.get("mid", "")) or None
        return None

    def map(self):
        mid = self.map_in_use()
        if mid is None:
            return None
        rooms, zones, positions = self._rooms(mid), self._zones(mid), self._positions(mid)
        try:
            neutral = ecovacs_map.neutral(mid, self._grid(mid), rooms, zones, positions, self._names.get(self.id, mid))
        except ValueError as e:
            raise errors.unreachable(f"Bumper sent a map the hub can't read: {e}") from e
        return neutral

    def positions(self):
        mid = self.map_in_use()
        if mid is None:
            return {"map": None, "robot_mm": None, "dock_mm": None}
        positions = self._positions(mid)
        return {"map": mid, "robot_mm": positions.get("robot"), "dock_mm": positions.get("dock")}

    def trace(self, since, trace=None):
        deadline = self._monotonic() + TRACE_SECONDS
        page = self._trace_page(since)
        if since and page["trace"] is None:
            return {"trace": trace, "start": since, "total": since, "points": []}
        if since and (since > page["total"] or trace not in (None, page["trace"])):
            since, page = 0, self._trace_page(0)
        first, points, total = page, page["points"], page["total"]
        while page["points"] and since + len(points) < total and len(points) < TRACE_POINTS and self._monotonic() < deadline:
            try:
                page = self._trace_page(since + len(points))
            except errors.ApiError as e:
                log.warning("trace of %s cut short at %d points: %s", self.id, since + len(points), e.detail)
                break
            if page["trace"] != first["trace"]:
                break
            points, total = points + page["points"], page["total"]
        return {"trace": first["trace"], "start": since, "total": total, "points": points}

    def _trace_page(self, start):
        try:
            data = self._call("getMapTrace", {"pointCount": TRACE_PAGE, "traceStart": start})
        except errors.ApiError as e:
            if e.code == "unreachable":
                raise
            data = None
        data = data if isinstance(data, dict) else {}
        value = data.get("traceValue")
        try:
            points = ecovacs_map.trace_points(ecovacs_map.decode(str(value), TRACE_PAGE * ecovacs_map.TRACE_POINT_BYTES)) if value else []
        except ValueError as e:
            raise errors.unreachable(f"Bumper sent a trace the hub can't read: {e}") from e
        trace = data.get("tid")
        return {"trace": str(trace) if trace not in (None, "") else None, "total": max(_int(data.get("totalCount", 0)) or 0, 0), "points": points}

    def _grid(self, mid):
        crcs = str(self._read("getMajorMap", {"mid": mid, "type": "ol"}).get("value", "")).split(",")
        wanted = [i for i, crc in enumerate(crcs) if crc.strip() != ecovacs_map.EMPTY_PIECE]
        pieces = self._all(
            [lambda i=i: self._read("getMinorMap", {"mid": mid, "pieceIndex": i, "type": "ol"}) for i in wanted]
        )
        grid = ecovacs_map.Grid()
        for index, piece in zip(wanted, pieces):
            grid.place(index, ecovacs_map.decode(str(piece.get("pieceValue", ""))))
        return grid

    def _subsets(self, mid, kind):
        listed = self._read("getMapSet", {"mid": mid, "type": kind})
        msid = str(listed.get("msid", "")).strip()
        subsets = listed.get("subsets")
        ids = [str(s.get("mssid", "")) for s in subsets if isinstance(s, dict)] if isinstance(subsets, list) else []

        def one(mssid):
            request = {"mid": mid, "mssid": mssid, "type": kind}
            if msid:
                request["msid"] = msid
            return mssid, self._read("getMapSubSet", request)

        return self._all([lambda m=m: one(m) for m in ids])

    def _rooms(self, mid):
        rooms = []
        for mssid, subset in self._subsets(mid, "ar"):
            raw = str(subset.get("value", ""))
            try:
                text = ecovacs_map.decode(raw, ecovacs_map.ROOM_BYTES).decode() if _int(subset.get("compress")) == 1 else raw
            except (ValueError, UnicodeDecodeError) as e:
                raise errors.unreachable(f"Bumper sent a room the hub can't read: {e}") from e
            polygon = ecovacs_map.parse_points(text)
            center = ecovacs_map.parse_points(str(subset.get("center", "")))
            if len(center) != 1:
                if not polygon:
                    continue
                center = [[sum(p[0] for p in polygon) // len(polygon), sum(p[1] for p in polygon) // len(polygon)]]
            rooms.append((mssid, polygon, center[0]))
        return rooms

    def _zones(self, mid):
        try:
            return [(mssid, ecovacs_map.parse_zone(str(s.get("value", "")))) for mssid, s in self._subsets(mid, "vw")]
        except ValueError as e:
            raise errors.unreachable(f"Bumper sent a no-go zone the hub can't read: {e}") from e

    def _positions(self, mid):
        answer = self._read("getPos_V2", {"mid": mid, "type": ["chargePos", "deebotPos"]})

        def point(p):
            return [_int(p.get("x")) or 0, _int(p.get("y")) or 0] if isinstance(p, dict) and _int(p.get("invalid", 0)) == 0 else None

        dock = answer.get("chargePos")
        return {"robot": point(answer.get("deebotPos")), "dock": point(dock[0] if isinstance(dock, list) and dock else dock)}

    def zones(self):
        mid = self.map_in_use()
        listed = ecovacs_map.neutral_zones(self._zones(mid)) if mid else []
        return {"map": mid, "zones": listed, "etag": ecovacs_map.zones_etag(mid, listed) if mid else None}

    def put_zones(self, request):
        with self._writing:
            return self._put_zones(request)

    def put_schedules(self, request):
        with self._writing:
            return self._put_schedules(request)

    @staticmethod
    def _with_read_back(error, read):
        try:
            error.extra.update(read())
        except errors.ApiError:
            log.warning("no read back after %s", error.detail)
        return error

    def _put_zones(self, request):
        etag, wanted = request.get("etag"), request.get("zones")
        if not isinstance(etag, str) or not isinstance(wanted, list):
            raise errors.bad_request("zones needs an etag and a zones list")
        mid = self.map_in_use()
        if mid is None or etag.rpartition(":")[0] != mid:
            raise errors.changed("map_changed", **self.zones())
        current = ecovacs_map.neutral_zones(self._zones(mid))
        if ecovacs_map.zones_etag(mid, current) != etag:
            raise errors.changed("zones_changed", **self._zones_now(mid))
        writes, deletes = self._zone_changes(current, wanted)
        try:
            for original, rect in writes:
                self._write_zone(mid, original, rect)
            for zone in deletes:
                self._delete_zone(mid, zone["id"])
        except errors.ApiError as e:
            error = errors.unreachable("zones_unknown") if e.code == "unreachable" else e
            raise self._with_read_back(error, lambda: self._zones_now(mid)) from e
        except Exception as e:
            log.exception("a zone write ended with no answer")
            raise self._with_read_back(errors.unreachable("zones_unknown"), lambda: self._zones_now(mid)) from e
        return self._zones_now(mid)

    def _zones_now(self, mid):
        listed = ecovacs_map.neutral_zones(self._zones(mid))
        return {"map": mid, "zones": listed, "etag": ecovacs_map.zones_etag(mid, listed)}

    @staticmethod
    def _zone_changes(current, wanted):
        if len(wanted) > ZONE_LIMIT:
            raise errors.bad_request(f"at most {ZONE_LIMIT} zones")
        by_id = {z["id"]: z for z in current}
        writes, kept = [], set()
        for zone in wanted:
            if not isinstance(zone, dict) or zone.get("kind", "no_go") != "no_go" or not _points(zone.get("polygon_mm"), None):
                raise errors.bad_request(f"each zone needs kind no_go and polygon_mm, a list of [x, y] within {REACH_MM} mm")
            zone_id = _optional_text(zone.get("id"), "a zone's id") or None
            original = by_id.get(zone_id) if zone_id is not None else None
            if zone_id is not None and original is None:
                raise errors.bad_request(f"no zone {zone_id} on the list the etag names")
            if zone_id in kept:
                raise errors.bad_request(f"zone {zone_id} is listed twice")
            rect = ecovacs_map.rectangle(zone["polygon_mm"])
            if original is not None:
                kept.add(zone_id)
                if zone["polygon_mm"] == original["polygon_mm"] or (rect and rect == ecovacs_map.rectangle(original["polygon_mm"])):
                    continue
            if rect is None:
                raise errors.bad_request("a new or changed zone must be an axis-aligned rectangle")
            writes.append((original, _sized(rect, original)))
        return writes, [z for z in current if z["id"] not in kept]

    def _write_zone(self, mid, original, rect):
        value = ecovacs_map.zone_value(rect)
        answer = self._call("setMapSubSet", {"act": "add", "mid": mid, "type": "vw", "value": value})
        if original is None:
            return
        added = str(answer.get("mssid", "")).strip() if isinstance(answer, dict) else ""
        zones = ecovacs_map.neutral_zones(self._zones(mid))
        stored = any((not added or z["id"] == added) and ecovacs_map.rectangle(z["polygon_mm"]) == rect for z in zones)
        if not stored:
            raise errors.refused("zone_not_stored")
        if not any(z["id"] == original["id"] and z["polygon_mm"] == original["polygon_mm"] for z in zones):
            raise errors.changed("zones_changed")
        self._delete_zone(mid, original["id"])

    def _delete_zone(self, mid, mssid):
        self._call("setMapSubSet", {"act": "del", "mid": mid, "type": "vw", "mssid": mssid})

    def schedules(self):
        stored = self._stored_schedules()
        listed = [schedule_of(s) for s in stored]
        return {"schedules": listed, "etag": schedules_etag(listed)}

    def _stored_schedules(self):
        answer = self._call("getSched_V2", {"type": 1})
        if not isinstance(answer, list):
            raise errors.refused("the robot sent no schedules")
        return [s for s in answer if isinstance(s, dict)]

    def _put_schedules(self, request):
        etag, wanted = request.get("etag"), request.get("schedules")
        if not isinstance(etag, str) or not isinstance(wanted, list):
            raise errors.bad_request("schedules needs an etag and a schedules list")
        stored = {str(s.get("sid", "")): s for s in self._stored_schedules()}
        current = {sid: schedule_of(s) for sid, s in stored.items()}
        if schedules_etag(list(current.values())) != etag:
            raise errors.changed("schedules_changed", **self.schedules())
        kept = set()
        writes = []
        for schedule in wanted:
            schedule = _schedule_request(schedule)
            sid = schedule.get("id")
            if schedule["mode"] == "other" and (sid not in current or current[sid]["mode"] != "other"):
                raise errors.bad_request("a schedule can't be set to mode other")
            if sid:
                if sid not in current or sid in kept:
                    raise errors.bad_request(f"no schedule {sid} on the list the etag names, or listed twice")
                kept.add(sid)
                writes.append(("mod", stored[sid], current[sid], schedule))
            else:
                writes.append(("add", None, None, schedule))
        try:
            for kind, raw, before, after in writes:
                if kind == "add":
                    self._add_schedule(after)
                elif before != {**after, "id": before["id"], "map": before["map"]}:
                    self._call("setSched_V2", _edited({**raw, "act": "mod"}, before, after))
            for sid in current:
                if sid not in kept:
                    self._call("setSched_V2", {"act": "del", "sid": sid})
        except errors.ApiError as e:
            raise self._with_read_back(e, self.schedules)
        except Exception as e:
            log.exception("a schedule write ended with no answer")
            raise self._with_read_back(errors.unreachable("schedules_unknown"), self.schedules) from e
        return self.schedules()

    def _add_schedule(self, schedule):
        mid = schedule.get("map") or self.map_in_use()
        if not mid:
            raise errors.refused("no_map")
        data = {
            "act": "add",
            "sid": self._new_sid(),
            "mid": mid,
            "trigger": "app",
            "state": 0,
            "content": {"name": "clean"},
        }
        self._call("setSched_V2", _edited(data, None, schedule))


def _points(value, count):
    if not isinstance(value, list) or (count is not None and len(value) != count) or not value:
        return False
    return all(isinstance(p, list) and len(p) == 2 and all(type(v) is int and abs(v) <= REACH_MM for v in p) for p in value)


def _optional_text(value, what):
    if value is not None and (not isinstance(value, str) or not value):
        raise errors.bad_request(f"{what} is a non-empty string, or left out")
    return value or ""


def _sides(rect):
    left, bottom, right, top = rect
    return right - left, top - bottom


def _sized(rect, original):
    before = ecovacs_map.rectangle(original["polygon_mm"]) if original else None
    was = _sides(before) if before else (MIN_MM, MIN_MM)
    if any(side < MIN_MM and side < old for side, old in zip(_sides(rect), was)):
        raise errors.bad_request(f"a new zone is at least {MIN_MM} mm on each side, and a side can't shrink below that")
    return rect


def _schedule_request(schedule):
    if not isinstance(schedule, dict):
        raise errors.bad_request("each schedule is an object")
    days, at, mode, rooms = schedule.get("days"), _clock(schedule.get("time", "")), schedule.get("mode"), schedule.get("rooms", [])
    if not isinstance(days, str) or len(days) != DAYS or set(days) - {"0", "1"}:
        raise errors.bad_request("days holds 7 flags, Sunday first, such as 0111110")
    if at is None or not isinstance(schedule.get("enabled"), bool) or mode not in ("auto", "rooms", "other"):
        raise errors.bad_request("a schedule needs enabled, time as HH:MM and mode auto or rooms")
    if mode == "rooms" and (not isinstance(rooms, list) or not rooms or not all(isinstance(r, str) and r for r in rooms)):
        raise errors.bad_request("a rooms schedule needs a list of room ids")
    return {
        "id": _optional_text(schedule.get("id"), "a schedule's id"),
        "enabled": schedule["enabled"],
        "days": days,
        "time": at,
        "mode": mode,
        "rooms": rooms if mode == "rooms" else [],
        "map": _optional_text(schedule.get("map"), "a schedule's map"),
    }


def _edited(data, before, after):
    if before is None or before["enabled"] != after["enabled"]:
        data["enable"] = _bit(after["enabled"])
    if before is None or before["days"] != after["days"]:
        data["repeat"] = after["days"]
    if before is None or before["time"] != after["time"]:
        hour, minute = after["time"].split(":")
        data["hour"], data["minute"] = int(hour), int(minute)
    if after["mode"] != "other" and (before is None or before["mode"] != after["mode"] or before["rooms"] != after["rooms"]):
        content = _obj(data.get("content"))
        if content is None:
            content = data["content"] = {"name": "clean"}
        content["jsonStr"] = json.dumps(_plan(plan_of(data), after), separators=(",", ":"))
    return data
