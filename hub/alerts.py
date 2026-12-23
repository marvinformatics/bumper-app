"""The pushes that need the owner, kept with where the robot was; the push itself carries only the id."""

import json
import logging
import os
import secrets
import threading
import time

import errors
import push
from phones import _write_atomically

ATTENTION = {"error", "low_battery", "not_resumed", "gave_up"}
KEPT = 50
MAX_AGE = 7 * 24 * 3600

log = logging.getLogger("hub.alerts")


class Alerts:
    def __init__(self, directory, where, clock=time.time, new_id=lambda: secrets.token_urlsafe(12)):
        self._path = os.path.join(directory, "alerts.json")
        self._where = where
        self._clock = clock
        self._new_id = new_id
        self._lock = threading.Lock()

    def sending(self, send):
        def send_with_alert(message):
            data = message["message"]["data"]
            if data.get("type") in ATTENTION:
                message = push.with_alert(message, self.take(data))
            return send(message)

        return send_with_alert

    def take(self, data):
        robot = data.get("robot", "")
        alert = {
            "id": self._new_id(),
            "robot": robot,
            "type": data.get("type"),
            "code": _number(data.get("code")),
            "at": _number(data.get("at")),
            **self._snapshot(robot),
        }
        with self._lock:
            kept = [a for a in self._read() if a.get("at", 0) > self._clock() - MAX_AGE]
            _write_atomically(self._path, (kept + [alert])[-KEPT:])
        return alert["id"]

    def get(self, alert_id):
        with self._lock:
            found = next((a for a in self._read() if a.get("id") == alert_id), None)
        if found is None:
            raise errors.ApiError(404, "unknown_alert", alert_id)
        return found

    def _snapshot(self, robot):
        empty = {"map": None, "robot_mm": None, "dock_mm": None}
        try:
            found = self._where(robot)
        except errors.ApiError as e:
            log.warning("no position for the alert of %s: %s", robot, e.detail)
            return empty
        except Exception:
            log.exception("no position for the alert of %s", robot)
            return empty
        return {key: found.get(key) for key in empty}

    def _read(self):
        try:
            with open(self._path) as f:
                stored = json.load(f)
        except FileNotFoundError:
            return []
        except (OSError, ValueError) as e:
            log.warning("%s unreadable, starting a new list: %s", self._path, e)
            return []
        return [a for a in stored if isinstance(a, dict)] if isinstance(stored, list) else []


def _number(value):
    try:
        return int(value)
    except (TypeError, ValueError):
        return None
