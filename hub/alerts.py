import json
import logging
import os
import secrets
import threading
import time
from concurrent.futures import ThreadPoolExecutor

import errors
import push
from phones import _write_atomically

ATTENTION = {"error", "low_battery", "not_resumed", "gave_up", "unreachable"}
KEPT = 50
MAX_AGE = 7 * 24 * 3600
WHERE_SECONDS = 5
READERS = 2

log = logging.getLogger("hub.alerts")


class Alerts:
    def __init__(self, directory, where, clock=time.time, new_id=lambda: secrets.token_urlsafe(12), limit=WHERE_SECONDS):
        self._path = os.path.join(directory, "alerts.json")
        self._where = where
        self._clock = clock
        self._new_id = new_id
        self._limit = limit
        self._lock = threading.Lock()
        self._reads = ThreadPoolExecutor(READERS, thread_name_prefix="alert-position")

    def sending(self, send):
        def send_with_alert(message):
            data = message["message"]["data"]
            if data.get("type") in ATTENTION:
                try:
                    message = push.with_alert(message, self.take(data))
                except Exception:
                    log.exception("alert not kept, sending the push without it")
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
            kept = [a for a in self._read() if _recent(a.get("at"), self._clock() - MAX_AGE)]
            _write_atomically(self._path, (kept + [alert])[-KEPT:])
        return alert["id"]

    def get(self, alert_id):
        with self._lock:
            found = next((a for a in self._read() if a.get("id") == alert_id), None)
        if found is None:
            raise errors.ApiError(404, "unknown_alert", alert_id)
        return found

    def _snapshot(self, robot):
        empty = {"map": None, "robot_mm": None, "robot_at": None, "dock_mm": None}
        read = self._reads.submit(self._where, robot)
        try:
            found = read.result(timeout=self._limit)
        except TimeoutError:
            read.cancel()
            log.warning("no position for the alert of %s within %ss", robot, self._limit)
            return empty
        except errors.ApiError as e:
            log.warning("no position for the alert of %s: %s", robot, e.detail)
            return empty
        except Exception:
            log.exception("no position for the alert of %s", robot)
            return empty
        live = int(self._clock()) if found.get("robot_mm") is not None else None
        return {**{key: found.get(key) for key in empty}, "robot_at": found.get("robot_at", live)}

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


def _recent(at, since):
    return isinstance(at, int) and not isinstance(at, bool) and at > since


def _number(value):
    try:
        return int(value)
    except (TypeError, ValueError):
        return None
