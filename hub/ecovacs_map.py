"""The T9's map in the neutral model: Bumper's LZMA pieces assembled into cells, rooms drawn into them."""

import base64
import binascii
import hashlib
import json
import lzma
import re
import struct

SIZE = 800
TRACE_POINT_BYTES = 5
TRACE_MM = 10
PIECES = 8
PIECE = 100
CELL_MM = 50
ORIGIN = 400
EMPTY_PIECE = "1295764014"
ROOM_BYTES = 1 << 20
MEMORY_LIMIT = 4 << 20
FLOOR, WALL, CARPET = 1, 2, 3
UNKNOWN_CELL, NEUTRAL_FLOOR, NEUTRAL_WALL, NEUTRAL_CARPET, FIRST_ROOM = 0, 1, 2, 3, 4
NUMBER = re.compile(r"-?\d+")


def decode(text, limit=PIECE * PIECE):
    try:
        raw = base64.b64decode(text)
    except (binascii.Error, ValueError) as e:
        raise ValueError(f"LZMA blob is not base64: {e}") from e
    if len(raw) < 9:
        raise ValueError(f"LZMA blob of {len(raw)} bytes has no header")
    stream = raw[:9] + bytes(4) + raw[9:]
    try:
        out = lzma.LZMADecompressor(lzma.FORMAT_ALONE, memlimit=MEMORY_LIMIT).decompress(stream, limit + 1)
    except lzma.LZMAError as e:
        raise ValueError(f"LZMA blob doesn't decode: {e}") from e
    if len(out) > limit:
        raise ValueError(f"LZMA blob decodes to more than {limit} bytes")
    return out


class Grid:
    def __init__(self):
        self.cells = bytearray(SIZE * SIZE)

    def place(self, index, piece):
        if not 0 <= index < PIECES * PIECES:
            raise ValueError(f"piece index {index} outside the 8x8 grid")
        if len(piece) != PIECE * PIECE:
            raise ValueError(f"piece {index} has {len(piece)} cells, not {PIECE * PIECE}")
        row0, col0 = index // PIECES * PIECE, index % PIECES * PIECE
        for r in range(PIECE):
            start = (row0 + r) * SIZE + col0
            self.cells[start : start + PIECE] = piece[r * PIECE : (r + 1) * PIECE]

    def frame(self):
        rows = [r for r in range(SIZE) if any(self.cells[r * SIZE : (r + 1) * SIZE])]
        if not rows:
            return None
        cols = [c for c in range(SIZE) if any(self.cells[r * SIZE + c] for r in rows)]
        return rows[0], rows[-1], cols[0], cols[-1]


def trace_points(raw):
    points = []
    for i in range(0, len(raw) - TRACE_POINT_BYTES + 1, TRACE_POINT_BYTES):
        x, y, flags = struct.unpack_from("<hhB", raw, i)
        points.append([x * TRACE_MM, y * TRACE_MM, not flags & 0x80])
    return points


def parse_points(text):
    points = []
    for pair in text.split(";"):
        try:
            x, y = (int(v) for v in pair.split(","))
        except ValueError:
            continue
        points.append([x, y])
    return points


def parse_zone(text):
    numbers = [int(n) for n in NUMBER.findall(text)]
    if len(numbers) % 2:
        raise ValueError(f"no-go zone has an odd number of coordinates: {text}")
    return [numbers[i : i + 2] for i in range(0, len(numbers), 2)]


def rectangle(polygon):
    if len(polygon) != 4:
        return None
    xs, ys = sorted({p[0] for p in polygon}), sorted({p[1] for p in polygon})
    if len(xs) != 2 or len(ys) != 2:
        return None
    corners = {(x, y) for x in xs for y in ys}
    return (xs[0], ys[0], xs[1], ys[1]) if {tuple(p) for p in polygon} == corners else None


def zone_value(rect):
    left, bottom, right, top = rect
    return f"[{left},{bottom},{left},{top},{right},{top},{right},{bottom}]"


def zones_etag(mid, zones):
    listed = sorted((z["id"], z["polygon_mm"]) for z in zones)
    digest = hashlib.sha256(json.dumps([mid, listed]).encode()).hexdigest()[:16]
    return f"{mid}:{digest}"


def neutral_zones(subsets):
    return [
        {"id": mssid, "kind": "no_go", "polygon_mm": polygon, "editable": rectangle(polygon) is not None}
        for mssid, polygon in subsets
    ]


def _fill(cells, width, height, origin, polygon, value):
    edges = list(zip(polygon, polygon[1:] + polygon[:1]))
    for r in range(height):
        y = origin[1] + r * CELL_MM + CELL_MM / 2
        crossings = sorted(
            a[0] + (y - a[1]) * (b[0] - a[0]) / (b[1] - a[1]) for a, b in edges if (a[1] > y) != (b[1] > y)
        )
        for start, end in zip(crossings[::2], crossings[1::2]):
            first = max(0, int((start - origin[0] - CELL_MM / 2) // CELL_MM) + 1)
            last = min(width - 1, int((end - origin[0] - CELL_MM / 2) // CELL_MM))
            for c in range(first, last + 1):
                if cells[r * width + c] == NEUTRAL_FLOOR:
                    cells[r * width + c] = value


def neutral(mid, grid, rooms, zones, positions, names):
    """`rooms` are (mssid, polygon, center) and `zones` (mssid, polygon), all in mm."""
    frame = grid.frame()
    if frame is None:
        return None
    row_min, row_max, col_min, col_max = frame
    width, height = row_max - row_min + 1, col_max - col_min + 1
    origin = [(row_min - ORIGIN) * CELL_MM, (col_min - ORIGIN) * CELL_MM]
    kinds = {FLOOR: NEUTRAL_FLOOR, CARPET: NEUTRAL_CARPET, WALL: NEUTRAL_WALL}
    cells = bytearray(width * height)
    for r in range(height):
        for c in range(width):
            cells[r * width + c] = kinds.get(grid.cells[(row_min + c) * SIZE + col_min + r], UNKNOWN_CELL)
    for index, (_, polygon, _) in enumerate(rooms[: 256 - FIRST_ROOM]):
        if len(polygon) >= 3:
            _fill(cells, width, height, origin, polygon, FIRST_ROOM + index)
    listed = neutral_zones(zones)
    return {
        "map": mid,
        "cell_mm": CELL_MM,
        "origin_mm": origin,
        "width": width,
        "height": height,
        "cells": base64.b64encode(bytes(cells)).decode(),
        "rooms": [{"id": m, "name": names.get(m, ""), "center_mm": center} for m, _, center in rooms],
        "zones": listed,
        "zones_etag": zones_etag(mid, listed),
        "dock_mm": positions.get("dock"),
        "robot_mm": positions.get("robot"),
        "live": True,
    }
