"""A made-up ROIDMI map file in the robot's format, 4 by 3 cells, for the tests."""

import gzip
import json
import struct

MAP_ID = 1700000001
CELLS = [0x80, 1, 1, 0xFF, 0, 1, 3, 0xFF, 127, 2, 2, 0x7F]
INFO = {
    "width": 4,
    "height": 3,
    "x_min": -1.0,
    "y_min": -2.0,
    "resolution": 0.05000000074505806,
    "mapId": MAP_ID,
    "autoAreaValue": [{"id": 2, "name": "Room A", "CleanCount": 1}, {"id": 1, "name": "Room B", "CleanCount": 1}, {"id": 9, "name": "Gone", "CleanCount": 0}, {"id": 0, "name": "Walls", "CleanCount": 0}],
    "area": [
        {"id": 10, "active": "forbid", "forbidType": "all", "mode": "default", "name": "", "tag": "", "vertexs": [[-900, -1900], [-800, -1900], [-800, -1800], [-900, -1800]]},
        {"id": 11, "active": "depth", "forbidType": "all", "mode": "autolayer", "name": "", "tag": "Room1", "vertexs": [[-990, -1990], [-890, -1990], [-890, -1890], [-990, -1890]]},
        {"id": 12, "active": "forbid", "forbidType": "mop", "mode": "default", "name": "", "tag": "", "vertexs": [[-950, -1950], [-850, -1950], [-850, -1850], [-950, -1850]]},
    ],
    "chargeHandlePos": [-950, -1950],
    "posX": -900,
    "posY": -1900,
    "posArray": "[[-900,-1900],[-850,-1900]]",
}


def synthetic(info=None, cells=CELLS, compress=True, wrap=False):
    trailer = {**INFO, **(info or {})}
    body = json.dumps({"data": trailer} if wrap else trailer).encode()
    raw = struct.pack("<I", len(cells)) + bytes(12) + bytes(cells) + body
    return gzip.compress(raw) if compress else raw
