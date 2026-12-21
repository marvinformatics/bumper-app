"""The paired phones: `lan` writes phones.json, `api` only reads it and records use in usage.json."""

import fcntl
import hashlib
import hmac
import json
import logging
import os
import secrets
import threading
import time
from contextlib import contextmanager

log = logging.getLogger("hub.phones")

USAGE_EVERY_SECONDS = 60
NAME_LIMIT = 64


def _digest(token):
    return hashlib.sha256(token.encode()).hexdigest()


def _write_atomically(path, data):
    temp = f"{path}.tmp"
    with open(os.open(temp, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600), "w") as f:
        json.dump(data, f)
        f.flush()
        os.fsync(f.fileno())
    os.replace(temp, path)


def _read(path, empty):
    try:
        with open(path) as f:
            return json.load(f)
    except FileNotFoundError:
        return empty
    except (OSError, ValueError):
        log.exception("%s is unreadable, read as empty", path)
        return empty


class Phones:
    """Pairs, lists and revokes phones, and checks their tokens."""

    def __init__(self, directory, clock=time.time):
        self._path = os.path.join(directory, "phones.json")
        self._usage_path = os.path.join(directory, "usage.json")
        self._lock_path = os.path.join(directory, "phones.lock")
        self._clock = clock
        self._seen = None
        self._phones = []
        self._used = _read(self._usage_path, {})
        self._checking = threading.Lock()

    @contextmanager
    def _locked(self):
        with open(self._lock_path, "a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX)
            yield

    def _load(self):
        return _read(self._path, {"phones": []})["phones"]

    def pair(self, name):
        name = name.strip()
        if not name or len(name) > NAME_LIMIT:
            raise ValueError("a phone name has 1 to 64 characters")
        token = secrets.token_urlsafe(32)
        phone = {"id": secrets.token_hex(8), "name": name, "token_sha256": _digest(token), "paired_at": int(self._clock())}
        with self._locked():
            _write_atomically(self._path, {"phones": self._load() + [phone]})
        return phone["id"], token

    def revoke(self, phone_id):
        with self._locked():
            phones = self._load()
            kept = [p for p in phones if phone_id != "all" and p["id"] != phone_id]
            if len(kept) == len(phones):
                return False
            _write_atomically(self._path, {"phones": kept})
        return True

    def listed(self):
        used = _read(self._usage_path, {})
        return [
            {"id": p["id"], "name": p["name"], "paired_at": p["paired_at"], "last_used": used.get(p["id"])}
            for p in self._load()
        ]

    def check(self, token):
        digest = _digest(token)
        with self._checking:
            self._refresh()
            found = None
            for phone in self._phones:
                if hmac.compare_digest(phone["token_sha256"], digest):
                    found = phone["id"]
            if found:
                self._record_use(found)
        return found

    def _refresh(self):
        try:
            stat = os.stat(self._path)
            seen = (stat.st_ino, stat.st_mtime_ns, stat.st_size)
        except FileNotFoundError:
            seen = None
        if seen != self._seen:
            self._phones = self._load()
            self._seen = seen

    def _record_use(self, phone_id):
        now = int(self._clock())
        if now - self._used.get(phone_id, 0) < USAGE_EVERY_SECONDS:
            return
        self._used[phone_id] = now
        try:
            _write_atomically(self._usage_path, self._used)
        except OSError:
            log.exception("could not record a phone's use")
