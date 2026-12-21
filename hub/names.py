"""Room names, kept by the hub for every phone: rooms.json maps a robot, then its map, then a room id to a name."""

import os
import threading

from phones import _read, _write_atomically

NAME_LIMIT = 64


class RoomNames:
    def __init__(self, directory):
        self._path = os.path.join(directory, "rooms.json")
        self._lock = threading.Lock()

    def get(self, robot, mid):
        with self._lock:
            return dict(_read(self._path, {}).get(robot, {}).get(mid, {}))

    def set(self, robot, mid, names, only_missing=False):
        for room, name in names.items():
            if not isinstance(room, str) or not room or not isinstance(name, str) or len(name.strip()) > NAME_LIMIT:
                raise ValueError("a room name has at most 64 characters")
        with self._lock:
            stored = _read(self._path, {})
            rooms = stored.setdefault(robot, {}).setdefault(mid, {})
            for room, name in names.items():
                if only_missing and room in rooms:
                    continue
                if name.strip():
                    rooms[room] = name.strip()
                else:
                    rooms.pop(room, None)
            _write_atomically(self._path, stored)
            return dict(rooms)
