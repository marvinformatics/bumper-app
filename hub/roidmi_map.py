"""The ROIDMI's static map: its once-downloaded map file decoded into the hub's neutral map model."""

import base64
import json
import logging
import os
import struct
import threading
import zlib

from ecovacs_map import zones_etag

log = logging.getLogger("hub.roidmi")

HEADER = 16
SIZE_LIMIT = 8 << 20
UNKNOWN, FLOOR, WALL, FIRST_ROOM = 0, 1, 2, 4
ROOM_IDS = range(1, 63)
ZONE_KINDS = {"all": "no_go"}


class MapError(ValueError):
    pass


def _inflate(data):
    if data[:2] != b"\x1f\x8b":
        return data
    inflater = zlib.decompressobj(16 + zlib.MAX_WBITS)
    raw = inflater.decompress(data, SIZE_LIMIT)
    if not inflater.eof:
        raise MapError(f"the map is cut off or larger than {SIZE_LIMIT} bytes")
    return raw


def _int(value):
    return value if isinstance(value, int) and not isinstance(value, bool) else None


def _point(value):
    if isinstance(value, list) and len(value) == 2 and all(isinstance(v, (int, float)) and not isinstance(v, bool) for v in value):
        return [round(value[0]), round(value[1])]
    return None


def _cell(byte, rooms):
    kind = byte >> 6
    if kind == 1:
        return UNKNOWN
    if kind == 2 or byte == 0:
        return WALL
    return rooms.get(byte, FLOOR)


def decode(data):
    raw = _inflate(data)
    if len(raw) < HEADER:
        raise MapError("the map has no header")
    count = struct.unpack_from("<I", raw)[0]
    try:
        info = json.loads(raw[HEADER + count :])
    except ValueError as e:
        raise MapError(f"the map's trailer isn't JSON: {e}") from e
    if isinstance(info, dict) and isinstance(info.get("data"), dict):
        info = info["data"]
    if not isinstance(info, dict):
        raise MapError("the map's trailer isn't a JSON object")
    width, height, mid = _int(info.get("width")), _int(info.get("height")), _int(info.get("mapId"))
    numbers = [info.get(k) for k in ("x_min", "y_min", "resolution")]
    if not width or not height or width * height != count or mid is None or not all(isinstance(n, (int, float)) for n in numbers):
        raise MapError("the map's size, id, origin or resolution doesn't fit its cells")
    x_min, y_min, resolution = numbers
    cell_mm = round(resolution * 1000)
    if cell_mm <= 0:
        raise MapError("the map's resolution isn't positive")
    cells = raw[HEADER : HEADER + count]
    listed = {}
    for area in info.get("autoAreaValue") or []:
        room = _int(area.get("id")) if isinstance(area, dict) else None
        if room in ROOM_IDS:
            listed[room] = area.get("name") if isinstance(area.get("name"), str) else ""
    present = sorted(set(cells) & set(listed))
    index = {room: FIRST_ROOM + i for i, room in enumerate(present)}
    origin = [round(x_min * 1000), round(y_min * 1000)]
    sums = {room: [0, 0, 0] for room in present}
    for i, byte in enumerate(cells):
        if byte in sums:
            total = sums[byte]
            total[0] += i % width
            total[1] += i // width
            total[2] += 1
    rooms = [
        {
            "id": str(room),
            "name": listed[room],
            "center_mm": [round(origin[0] + (sx / n + 0.5) * cell_mm), round(origin[1] + (sy / n + 0.5) * cell_mm)],
        }
        for room, (sx, sy, n) in sums.items()
    ]
    zones = _zones(info.get("area"))
    return {
        "map": str(mid),
        "cell_mm": cell_mm,
        "origin_mm": origin,
        "width": width,
        "height": height,
        "cells": base64.b64encode(cells.translate(bytes(_cell(b, index) for b in range(256)))).decode(),
        "rooms": rooms,
        "zones": zones,
        "zones_etag": zones_etag(str(mid), zones),
        "dock_mm": _point(info.get("chargeHandlePos")),
        "robot_mm": None,
        "live": False,
    }


def _zones(areas):
    zones = []
    for area in areas if isinstance(areas, list) else []:
        if not isinstance(area, dict) or area.get("active") != "forbid":
            continue
        kind = ZONE_KINDS.get(area.get("forbidType"))
        corners = [_point(v) for v in area.get("vertexs") or []]
        if kind is None or len(corners) != 4 or None in corners:
            log.info("map zone %s left out: kind %s or its corners aren't known", area.get("id"), area.get("forbidType"))
            continue
        zones.append({"id": str(area.get("id")), "kind": kind, "polygon_mm": corners, "editable": False})
    return zones


class StaticMap:
    """The map file at `path`, decoded again whenever the file changes; None while it is missing or unreadable."""

    def __init__(self, path):
        self._path = path
        self._lock = threading.Lock()
        self._seen = None
        self._map = None

    def load(self):
        try:
            stat = os.stat(self._path)
        except OSError:
            return None
        with self._lock:
            seen = (stat.st_mtime_ns, stat.st_size)
            if seen != self._seen:
                self._seen = seen
                try:
                    with open(self._path, "rb") as f:
                        self._map = decode(f.read(SIZE_LIMIT + 1))
                    log.info("static map %s loaded, %d rooms", self._map["map"], len(self._map["rooms"]))
                except (OSError, MapError) as e:
                    log.error("the static map can't be read, so the map is left out: %s", e)
                    self._map = None
            return self._map
