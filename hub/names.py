"""Room names, kept by the hub for every phone: rooms.json maps a robot, then its map, then a room id to a name."""

import json
import os
import threading

from phones import _write_atomically

TEXT_LIMIT = 64
ROBOTS = 8
MAPS = 8
ROOMS = 128


class Unreadable(Exception):
    pass


def _text(value):
    return isinstance(value, str) and 0 < len(value) <= TEXT_LIMIT


class RoomNames:
    def __init__(self, directory):
        self._path = os.path.join(directory, "rooms.json")
        self._lock = threading.Lock()

    def _read(self):
        try:
            with open(self._path) as f:
                stored = json.load(f)
        except FileNotFoundError:
            return {}
        except (OSError, ValueError) as e:
            raise Unreadable(f"{self._path} can't be read, left as it is: {e}") from e
        if not isinstance(stored, dict):
            raise Unreadable(f"{self._path} isn't a JSON object, left as it is")
        return stored

    def get(self, robot, mid):
        with self._lock:
            return dict(self._read().get(robot, {}).get(mid, {}))

    def set(self, robot, mid, names, only_missing=False):
        if not _text(mid) or not all(_text(room) and isinstance(name, str) and len(name.strip()) <= TEXT_LIMIT for room, name in names.items()):
            raise ValueError(f"map and room ids, and names, have at most {TEXT_LIMIT} characters")
        with self._lock:
            stored = self._read()
            maps = stored.pop(robot, {})
            rooms = maps.pop(mid, {})
            for room, name in names.items():
                if only_missing and room in rooms:
                    continue
                if name.strip():
                    rooms[room] = name.strip()
                else:
                    rooms.pop(room, None)
            if len(rooms) > ROOMS:
                raise ValueError(f"at most {ROOMS} named rooms on a map")
            maps[mid] = rooms
            stored[robot] = dict(list(maps.items())[-MAPS:])
            _write_atomically(self._path, dict(list(stored.items())[-ROBOTS:]))
            return dict(rooms)
