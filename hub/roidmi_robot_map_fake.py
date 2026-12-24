"""A made-up ROIDMI map upload in the robot's own format, 6 by 4 cells around a 4 by 2 room pair, for the tests."""

import io
import json
import struct
import tarfile

from roidmi_map_fake import MAP_ID
from roidmi_robot_map import GRID_MARK

WIDTH, HEIGHT = 6, 4
FRAME = (0.05000000074505806, -1.1, -2.05)
U, O, F = 127, 0, 254
GRID = [
    U, U, U, U, U, U,
    U, O, F, F, F, U,
    U, F, F, F, O, U,
    U, U, U, U, U, U,
]
N = 255
SEGMENTS = [
    N, N, N, N, N, N,
    N, 2, 2, 1, 3, N,
    N, 2, 1, 1, 1, N,
    N, N, N, N, N, N,
]
AREAS = {
    "mapId": -1,
    "autoAreaValue": [{"id": 2, "name": "Room A"}, {"id": 1, "name": "Room B"}, {"id": 9, "name": "Gone"}],
    "value": [
        {"id": 10, "active": "forbid", "forbidType": "all", "vertexs": [[-900, -1900], [-800, -1900], [-800, -1800], [-900, -1800]]},
        {"id": 12, "active": "forbid", "forbidType": "mop", "vertexs": [[-950, -1950], [-850, -1950], [-850, -1850], [-950, -1850]]},
    ],
}
DOCK = (-0.95, -1.95)


def literals(data):
    count, token = len(data), min(len(data), 15) << 4
    extra = b""
    if count >= 15:
        rest = count - 15
        extra = b"\xff" * (rest // 255) + bytes([rest % 255])
    return bytes([token]) + extra + bytes(data)


def grid_map(map_id=MAP_ID, cells=GRID, width=WIDTH, height=HEIGHT, frame=FRAME):
    block = literals(cells)
    second = literals(bytes(4 * len(cells)))
    header = bytes(20) + struct.pack("<2I3f", width, height, *frame) + GRID_MARK + b" (Ver 1.5.0.)\0"
    return header + struct.pack("<I", len(block)) + block + struct.pack("<I", len(second)) + second + struct.pack("<I", map_id)


def seg_map(map_id=MAP_ID, cells=SEGMENTS, width=WIDTH, height=HEIGHT, frame=FRAME):
    raw = bytes(20) + struct.pack("<I4x2I3fI", map_id, width, height, *frame, len(cells)) + bytes(cells) + b"\0"
    block = literals(raw)
    return struct.pack("<3I", 0, len(block) + 4, len(raw)) + block


def charger(x_m=DOCK[0], y_m=DOCK[1], found=1):
    return struct.pack("<B3dB", found, x_m, y_m, -3.0, 0)


def members(map_id=MAP_ID):
    return {
        "LastRecord/LastCleanInfo": bytes(16),
        "LastRecord/path_map": struct.pack("<2I", 1600000000, 0),
        "LastRecord/segMapFram": seg_map(map_id),
        "LastRecord/AreaSetting": json.dumps(AREAS).encode(),
        "LastRecord/Charger": charger(),
        "LastRecord/Grid.map": grid_map(map_id),
    }


def upload(files=None):
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode="w:gz") as archive:
        folder = tarfile.TarInfo("LastRecord")
        folder.type = tarfile.DIRTYPE
        archive.addfile(folder)
        for name, data in (members() if files is None else files).items():
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))
    return out.getvalue()
