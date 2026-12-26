"""The ROIDMI's position and path from the LAN tracker the robot posts to, read in the background and kept."""

import calendar
import hashlib
import http.client
import json
import logging
import math
import re
import struct
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

from roidmi_map import MapError
from roidmi_robot_map import decode_upload

log = logging.getLogger("hub.roidmi")

CADENCE_SECONDS = 60
POLL_SECONDS = 20
TIMEOUT_SECONDS = 5
STALE_SECONDS = 5 * CADENCE_SECONDS
LISTING_LIMIT = 64 << 10
POS_LIMIT = 4 << 20
MAP_LIMIT = 8 << 20
POS_HEADER = 24
POS_DIGEST = 33
POINT_BYTES = 8
TRACE_POINTS = 1000
COORDINATE_LIMIT_MM = 1_000_000
FETCH_SECONDS = 15
CHUNK = 64 << 10
NAME_FORMAT = "%Y%m%d-%H%M%S"
POSE_KIND = b"roidmi-pose "
POSE_TAG = POSE_KIND + b"1 "
POSE_LIMIT = 96
POSE_NUMBER = re.compile(rb"-?[0-9]{1,4}(\.[0-9]{1,6})?")
HEADING_LIMIT = 7
ALERT_POSE_SECONDS = 120
ALERT_READ_SECONDS = 3


class TrackerError(ValueError):
    pass


def decode_pose(data):
    if len(data) > POSE_LIMIT or not data.startswith(POSE_TAG) or not data.endswith(b"\n"):
        raise TrackerError("the live pose isn't one roidmi-pose 1 line")
    fields = data[len(POSE_TAG) : -1].split(b" ")
    if len(fields) not in (2, 3) or not all(POSE_NUMBER.fullmatch(f) for f in fields):
        raise TrackerError("the live pose doesn't hold x, y and maybe a heading")
    x, y, *heading = map(float, fields)
    if max(abs(x), abs(y)) * 1000 > COORDINATE_LIMIT_MM or any(abs(h) > HEADING_LIMIT for h in heading):
        raise TrackerError("the live pose is out of range")
    return {"robot_mm": [round(x * 1000), round(y * 1000)]}


def decode_pos(data):
    if len(data) < POS_HEADER + POS_DIGEST or data[-1] != 0:
        raise TrackerError("the position is too short or not closed by its digest")
    body, digest = data[:-POS_DIGEST], data[-POS_DIGEST:-1]
    if hashlib.md5(body).hexdigest().encode() != digest:
        raise TrackerError("the position's digest doesn't match")
    x, y, heading = struct.unpack_from("<3f", body)
    session, count = struct.unpack_from("<2I", body, 12)
    if count * POINT_BYTES != len(body) - POS_HEADER:
        raise TrackerError("the position's point count doesn't fit its size")
    if not all(map(math.isfinite, (x, y, heading))) or max(abs(x), abs(y)) * 1000 > COORDINATE_LIMIT_MM:
        raise TrackerError("the position is out of range")
    robot = [round(x * 1000), round(y * 1000)]
    points = [[px, py, True] for px, py in struct.iter_unpack("<2i", body[POS_HEADER:])]
    if any(abs(p[0]) > COORDINATE_LIMIT_MM or abs(p[1]) > COORDINATE_LIMIT_MM for p in points):
        raise TrackerError("a path point is out of range")
    return {"robot_mm": robot, "session": str(session), "points": points}


def _posted_at(name):
    try:
        return calendar.timegm(time.strptime(name.split(".", 1)[0], NAME_FORMAT))
    except (AttributeError, ValueError):
        return None


def _newest(listing, kind):
    names = listing.get(kind) if isinstance(listing, dict) else None
    names = [n for n in names if isinstance(n, str) and _posted_at(n) is not None] if isinstance(names, list) else []
    return max(names) if names else None


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def _opener():
    return urllib.request.build_opener(urllib.request.ProxyHandler({}), _NoRedirect())


def _get(url, limit, fetch_seconds=FETCH_SECONDS, monotonic=time.monotonic, timeout=TIMEOUT_SECONDS):
    deadline = monotonic() + fetch_seconds
    chunks, size = [], 0
    with _opener().open(url, timeout=timeout) as response:
        while chunk := response.read1(CHUNK):
            size += len(chunk)
            if size > limit:
                raise TrackerError(f"the answer is larger than {limit} bytes")
            if monotonic() > deadline:
                raise TrackerError(f"the answer took longer than {fetch_seconds} s")
            chunks.append(chunk)
    return b"".join(chunks)


def _failure(e):
    if isinstance(e, urllib.error.HTTPError):
        return f"HTTP {e.code}"
    if isinstance(e, urllib.error.URLError):
        return f"unreachable: {type(e.reason).__name__}"
    if isinstance(e, (TrackerError, MapError)):
        return str(e)
    return type(e).__name__


def usable_url(url):
    parts = urllib.parse.urlsplit(url or "")
    return parts.scheme in ("http", "https") and bool(parts.netloc)


class Tracker:
    """The tracker's newest position and the robot's map, refreshed by `run`; requests read only what is kept."""

    def __init__(self, url, get=_get, clock=time.time, monotonic=time.monotonic):
        self._url = url.rstrip("/")
        self._get = get
        self._clock = clock
        self._monotonic = monotonic
        self._lock = threading.Lock()
        self._pos_name = None
        self._map_name = None
        self._pos = None
        self._pose = None
        self._map = None
        self._map_at = None
        self._generation = 0
        self._failing = None
        self._posted = None
        self._tried = False

    def latest(self):
        with self._lock:
            return self._pos, self._map["map"] if self._map else None

    def robot_map(self):
        with self._lock:
            return (self._map, self._map_at) if self._map else None

    def fresh(self):
        pos, mid = self.latest()
        if pos is None or self._clock() - pos["posted_at"] > STALE_SECONDS:
            return None, mid
        return pos, mid

    def where(self):
        with self._lock:
            newest = self._pose or self._pos
        if newest is None or self._clock() - newest["posted_at"] > STALE_SECONDS:
            return None
        return newest

    def alert_pose(self, seconds=ALERT_READ_SECONDS):
        self._refresh_pos(seconds)
        with self._lock:
            pose = self._pose
        if pose is None or self._clock() - pose["posted_at"] > ALERT_POSE_SECONDS:
            return None
        return {"robot_mm": pose["robot_mm"], "posted_at": pose["posted_at"]}

    def last_pose(self, since):
        with self._lock:
            kept = [p for p in (self._pose, self._pos) if p is not None and p["posted_at"] >= since]
        newest = max(kept, key=lambda p: p["posted_at"], default=None)
        return {"robot_mm": newest["robot_mm"], "posted_at": newest["posted_at"]} if newest else None

    def last_post(self):
        with self._lock:
            return self._posted

    def _note_posts(self, *names):
        times = [_posted_at(n) for n in names if n]
        if times:
            with self._lock:
                self._posted = max([self._posted or 0, *times])

    def _refresh_pos(self, seconds):
        deadline = self._monotonic() + seconds

        def get(url, limit):
            left = deadline - self._monotonic()
            if left <= 0:
                raise TrackerError(f"no answer within {seconds} s")
            return self._get(url, limit, fetch_seconds=left, timeout=left)

        listing = self._step(lambda: json.loads(get(self._url + "/", LISTING_LIMIT)))
        name = _newest(listing, "pos") if listing is not None else None
        self._note_posts(name)
        if name and name != self._pos_name:
            self._step(lambda: self._take_pos(name, get))

    def tried(self):
        with self._lock:
            return self._tried

    def refresh(self):
        try:
            self._refresh()
        finally:
            with self._lock:
                self._tried = True

    def _refresh(self):
        listing = self._step(lambda: json.loads(self._get(self._url + "/", LISTING_LIMIT)))
        if listing is None:
            return
        pos_name, map_name = _newest(listing, "pos"), _newest(listing, "maps")
        self._note_posts(pos_name, map_name)
        read = True
        if pos_name and pos_name != self._pos_name:
            read = self._step(lambda: self._take_pos(pos_name)) and read
        if map_name and map_name != self._map_name:
            read = self._step(lambda: self._take_map(map_name)) and read
        if read and self._failing:
            log.info("tracker read again")
            self._failing = None

    def _step(self, read):
        try:
            return read()
        except (OSError, ValueError, http.client.HTTPException) as e:
            failure = _failure(e)
            if failure != self._failing:
                log.warning("tracker not read, the last position and map are kept: %s", failure)
            self._failing = failure
            return None

    def _take_pos(self, name, get=None):
        data = (get or self._get)(self._url + "/pos/", POS_LIMIT)
        try:
            pos = {**(decode_pose if data.startswith(POSE_KIND) else decode_pos)(data), "posted_at": _posted_at(name)}
        except TrackerError:
            self._pos_name = name
            raise
        if "session" not in pos:
            with self._lock:
                self._pose, self._pos_name = pos, name
            return True
        with self._lock:
            old = self._pos
            if old is not None and all(old[k] == pos[k] for k in ("session", "robot_mm", "points")):
                self._pos_name = name
                return True
            self._pose = None
            if old is None or old["session"] != pos["session"]:
                self._generation = 0
            elif pos["points"][: len(old["points"])] != old["points"]:
                self._generation += 1
            pos["trace"] = pos["session"] + (f".{self._generation}" if self._generation else "")
            self._pos, self._pos_name = pos, name
        return True

    def _take_map(self, name):
        data = self._get(self._url + "/map/", MAP_LIMIT)
        try:
            found = decode_upload(data)
        except MapError:
            self._map_name = name
            raise
        with self._lock:
            if found["map"] != (self._map or {}).get("map"):
                log.info("tracker map %s, %d rooms", found["map"], len(found["rooms"]))
            self._map, self._map_at, self._map_name = found, _posted_at(name), name
        return True

    def run(self, stopping, seconds=POLL_SECONDS):
        while not stopping.is_set():
            try:
                self.refresh()
            except Exception:
                log.exception("tracker read failed")
            stopping.wait(seconds)
