"""The ROIDMI's position and path from the LAN tracker the robot posts to about every 60 s, read in the background and kept."""

import calendar
import hashlib
import http.client
import io
import json
import logging
import math
import struct
import tarfile
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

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
MAP_MEMBER = "LastRecord/path_map"
NAME_FORMAT = "%Y%m%d-%H%M%S"


class TrackerError(ValueError):
    pass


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
    return {"robot_mm": robot, "trace": str(session), "points": points}


def map_id(data):
    try:
        with tarfile.open(fileobj=io.BytesIO(data), mode="r|gz") as archive:
            member = next((m for m in archive if m.name == MAP_MEMBER), None)
            if member is None or not member.isfile():
                raise TrackerError(f"the map upload has no {MAP_MEMBER} file")
            head = archive.extractfile(member).read(4)
    except (tarfile.TarError, OSError, EOFError) as e:
        raise TrackerError(f"the map upload can't be read: {type(e).__name__}") from e
    if len(head) < 4:
        raise TrackerError(f"{MAP_MEMBER} has no map id")
    return str(struct.unpack("<I", head)[0])


def _posted_at(name):
    try:
        return calendar.timegm(time.strptime(name.split(".", 1)[0], NAME_FORMAT))
    except (AttributeError, ValueError):
        return None


def _newest(listing, kind):
    names = listing.get(kind) if isinstance(listing, dict) else None
    names = [n for n in names if isinstance(n, str) and _posted_at(n) is not None] if isinstance(names, list) else []
    return max(names) if names else None


def _get(url, limit):
    with urllib.request.urlopen(url, timeout=TIMEOUT_SECONDS) as response:
        data = response.read(limit + 1)
    if len(data) > limit:
        raise TrackerError(f"the answer is larger than {limit} bytes")
    return data


def _failure(e):
    if isinstance(e, urllib.error.HTTPError):
        return f"HTTP {e.code}"
    if isinstance(e, urllib.error.URLError):
        return f"unreachable: {type(e.reason).__name__}"
    if isinstance(e, TrackerError):
        return str(e)
    return type(e).__name__


def usable_url(url):
    parts = urllib.parse.urlsplit(url or "")
    return parts.scheme in ("http", "https") and bool(parts.netloc)


class Tracker:
    """The tracker's newest position and map id, refreshed by `run`; requests read only what is kept."""

    def __init__(self, url, get=_get, clock=time.time):
        self._url = url.rstrip("/")
        self._get = get
        self._clock = clock
        self._lock = threading.Lock()
        self._pos_name = None
        self._map_name = None
        self._pos = None
        self._map = None
        self._failing = None

    def latest(self):
        with self._lock:
            return self._pos, self._map

    def fresh(self):
        pos, mid = self.latest()
        if pos is None or self._clock() - pos["posted_at"] > STALE_SECONDS:
            return None, mid
        return pos, mid

    def refresh(self):
        try:
            listing = json.loads(self._get(self._url + "/", LISTING_LIMIT))
            pos_name, map_name = _newest(listing, "pos"), _newest(listing, "maps")
            if pos_name and pos_name != self._pos_name:
                pos = {**decode_pos(self._get(self._url + "/pos/", POS_LIMIT)), "posted_at": _posted_at(pos_name)}
                with self._lock:
                    self._pos, self._pos_name = pos, pos_name
            if map_name and map_name != self._map_name:
                mid = map_id(self._get(self._url + "/map/", MAP_LIMIT))
                with self._lock:
                    if mid != self._map:
                        log.info("tracker map %s", mid)
                    self._map, self._map_name = mid, map_name
        except (OSError, ValueError, http.client.HTTPException) as e:
            failure = _failure(e)
            if failure != self._failing:
                log.warning("tracker not read, the last position is kept: %s", failure)
            self._failing = failure
            return
        if self._failing:
            log.info("tracker read again")
        self._failing = None

    def run(self, stopping, seconds=POLL_SECONDS):
        while not stopping.is_set():
            try:
                self.refresh()
            except Exception:
                log.exception("tracker read failed")
            stopping.wait(seconds)
