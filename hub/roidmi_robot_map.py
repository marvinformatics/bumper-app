"""The ROIDMI's map from its own map upload, a tar.gz of its LastRecord folder, decoded into the hub's neutral map model."""

import base64
import io
import json
import logging
import math
import struct
import tarfile
import zlib

from ecovacs_map import zones_etag
from roidmi_map import FIRST_ROOM, FLOOR, ORIGIN_LIMIT_M, ROOM_IDS, UNKNOWN, WALL, MapError, _constant, _int, _list, _number, _zones, grid_origin

log = logging.getLogger("hub.roidmi")

GRID = "LastRecord/Grid.map"
ROOMS = "LastRecord/segMapFram"
AREAS = "LastRecord/AreaSetting"
DOCK = "LastRecord/Charger"
LIMITS = {GRID: 8 << 20, ROOMS: 4 << 20, AREAS: 1 << 20, DOCK: 64}
MEMBERS = 64
SKIP_LIMIT = 16 << 20
INFLATE_LIMIT = sum(LIMITS.values()) + SKIP_LIMIT + (MEMBERS << 10)
CELL_LIMIT = 4 << 20
GRID_MARK = b"This is GridMap2D!"
MARK_WITHIN = 4096
GRID_FRAME = struct.Struct("<2I3f")
ROOM_FRAME = struct.Struct("<20xI4x2I3fI")
ROOM_PREFIX = struct.Struct("<4x2I")
DOCK_POSE = struct.Struct("<B2d")
WALL_BELOW, FLOOR_ABOVE = 64, 192
LONG = 255


def _length(block, i, length):
    if length == 15:
        while True:
            more = block[i]
            i += 1
            length += more
            if more != LONG:
                break
    return length, i


def lz4_block(block, size):
    out, i = bytearray(), 0
    while True:
        token = block[i]
        literals, i = _length(block, i + 1, token >> 4)
        if i + literals > len(block) or len(out) + literals > size:
            raise MapError("the map's compressed cells overrun")
        out += block[i : i + literals]
        i += literals
        if i == len(block):
            break
        offset = block[i] | block[i + 1] << 8
        match, i = _length(block, i + 2, token & 15)
        match += 4
        if not 0 < offset <= len(out) or len(out) + match > size:
            raise MapError("the map's compressed cells point outside them")
        run = out[len(out) - offset : len(out) - offset + match]
        out += (run * (match // len(run) + 1))[:match]
    if len(out) != size:
        raise MapError(f"the map's compressed cells give {len(out)} cells, not {size}")
    return bytes(out)


def _frame(width, height, resolution, x_min, y_min):
    if not width or not height or width * height > CELL_LIMIT:
        raise MapError("the map's size is out of range")
    if not all(map(math.isfinite, (resolution, x_min, y_min))) or not 0.001 <= resolution <= 1 or max(abs(x_min), abs(y_min)) > ORIGIN_LIMIT_M:
        raise MapError("the map's resolution or origin is out of range")
    return width, height, resolution, x_min, y_min


def _grid(data):
    at = data.find(GRID_MARK, 0, MARK_WITHIN)
    end = data.find(b"\0", at)
    if at < GRID_FRAME.size or end < 0 or len(data) < end + 9:
        raise MapError(f"{GRID} has no grid header")
    frame = _frame(*GRID_FRAME.unpack_from(data, at - GRID_FRAME.size))
    start = end + 5
    size = struct.unpack_from("<I", data, end + 1)[0]
    cells = lz4_block(data[start : start + size], frame[0] * frame[1])
    return str(struct.unpack_from("<I", data, len(data) - 4)[0]), frame, cells


def _rooms(data, mid, frame):
    size = ROOM_PREFIX.unpack_from(data)[1]
    if size > CELL_LIMIT + ROOM_FRAME.size:
        raise MapError(f"{ROOMS} is larger than {CELL_LIMIT} cells")
    raw = lz4_block(data[ROOM_PREFIX.size :], size)
    room_map, *room_frame, count = ROOM_FRAME.unpack_from(raw)
    if str(room_map) != mid or tuple(room_frame) != frame or count != frame[0] * frame[1] or len(raw) < ROOM_FRAME.size + count:
        raise MapError(f"{ROOMS} is of map {room_map} {room_frame[:2]}, not of the grid's map {mid} {list(frame[:2])}")
    return raw[ROOM_FRAME.size : ROOM_FRAME.size + count]


def _dock(data):
    if data is None or len(data) < DOCK_POSE.size:
        return None
    found, x, y = DOCK_POSE.unpack_from(data)
    if found != 1 or not all(map(math.isfinite, (x, y))) or max(abs(x), abs(y)) > ORIGIN_LIMIT_M:
        return None
    return [round(x * 1000), round(y * 1000)]


def _inflate(data):
    try:
        inflater = zlib.decompressobj(16 + zlib.MAX_WBITS)
        raw = inflater.decompress(data, INFLATE_LIMIT)
    except zlib.error as e:
        raise MapError(f"the map upload isn't gzip: {e}") from e
    if not inflater.eof:
        raise MapError(f"the map upload is cut off or larger than {INFLATE_LIMIT} bytes inflated")
    return raw


def _members(data):
    found, skipped = {}, 0
    try:
        with tarfile.open(fileobj=io.BytesIO(_inflate(data)), mode="r|") as archive:
            for _ in range(MEMBERS):
                member = archive.next() if len(found) < len(LIMITS) else None
                if member is None:
                    break
                limit = LIMITS.get(member.name)
                if limit is None or not member.isfile() or member.name in found:
                    skipped += member.size
                    if skipped > SKIP_LIMIT:
                        raise MapError(f"the map upload holds more than {SKIP_LIMIT} bytes the hub doesn't read")
                    continue
                if member.size > limit:
                    raise MapError(f"{member.name} is larger than {limit} bytes")
                found[member.name] = archive.extractfile(member).read(limit)
    except (tarfile.TarError, OSError, EOFError) as e:
        raise MapError(f"the map upload can't be read: {type(e).__name__}") from e
    if GRID not in found:
        raise MapError(f"the map upload has no {GRID} file in its first {MEMBERS} members")
    return found


def _areas(data):
    if data is None:
        return {}
    try:
        info = json.loads(data, parse_float=_number, parse_constant=_constant)
    except MapError:
        raise
    except ValueError as e:
        raise MapError(f"{AREAS} isn't JSON: {e}") from e
    return info if isinstance(info, dict) else {}


def decode_upload(data):
    try:
        return _decode(data)
    except MapError:
        raise
    except (struct.error, IndexError, TypeError, ValueError, OverflowError, AttributeError) as e:
        raise MapError(f"the map upload can't be decoded: {type(e).__name__}") from e


def _decode(data):
    found = _members(data)
    mid, frame, grid = _grid(found[GRID])
    try:
        areas = _areas(found.get(AREAS))
    except MapError as e:
        log.info("the map upload's rooms and zones are left out: %s", e)
        areas = {}
    listed = {}
    for area in _list(areas.get("autoAreaValue")):
        room = _int(area.get("id")) if isinstance(area, dict) else None
        if room in ROOM_IDS:
            listed[room] = area.get("name") if isinstance(area.get("name"), str) else ""
    cells = grid.translate(bytes(WALL if b < WALL_BELOW else FLOOR if b >= FLOOR_ABOVE else UNKNOWN for b in range(256)))
    present = []
    if ROOMS in found and listed:
        try:
            segments = _rooms(found[ROOMS], mid, frame)
        except (MapError, struct.error, IndexError) as e:
            log.info("the map upload's rooms are left out: %s", e)
        else:
            present = sorted({s for s, c in zip(segments, cells) if c == FLOOR} & set(listed))
            index = bytes(FIRST_ROOM + present.index(b) if b in present else 0 for b in range(256))
            cells = bytes(r if r and c == FLOOR else c for r, c in zip(segments.translate(index), cells))
    return _model(mid, frame, cells, [(room, listed[room]) for room in present], _zones(areas.get("value")), _dock(found.get(DOCK)))


def _model(mid, frame, cells, rooms, zones, dock):
    width, height, resolution, x_min, y_min = frame
    rows = [cells[y * width : (y + 1) * width] for y in range(height)]
    known = [y for y, row in enumerate(rows) if row.count(UNKNOWN) != width]
    if not known:
        raise MapError("the map upload has no known cells")
    top, bottom = known[0], known[-1] + 1
    left = min(width - len(rows[y].lstrip(b"\0")) for y in known)
    right = max(len(rows[y].rstrip(b"\0")) for y in known)
    cropped = b"".join(row[left:right] for row in rows[top:bottom])
    cell_mm = round(resolution * 1000)
    x0, y0 = grid_origin(x_min, y_min, cell_mm)
    origin = [x0 + left * cell_mm, y0 + top * cell_mm]
    crop_width = right - left
    sums = {FIRST_ROOM + i: [0, 0, 0] for i in range(len(rooms))}
    for i, cell in enumerate(cropped):
        if cell in sums:
            total = sums[cell]
            total[0] += i % crop_width
            total[1] += i // crop_width
            total[2] += 1
    return {
        "map": mid,
        "cell_mm": cell_mm,
        "origin_mm": origin,
        "width": crop_width,
        "height": bottom - top,
        "cells": base64.b64encode(cropped).decode(),
        "rooms": [
            {"id": str(room), "name": name, "center_mm": [round(origin[0] + (sx / n + 0.5) * cell_mm), round(origin[1] + (sy / n + 0.5) * cell_mm)]}
            for (room, name), (sx, sy, n) in zip(rooms, sums.values())
        ],
        "zones": zones,
        "zones_etag": zones_etag(mid, zones),
        "dock_mm": dock,
        "robot_mm": None,
        "live": False,
    }
