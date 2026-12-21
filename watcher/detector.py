"""Turns the robot's reports into pushes, and resumes a job that stopped on an error.

What a T9 reports, from a capture of one clean:
  onCleanInfo_V2  state clean, cleanState.motionState working, cleanState.cid: the job started
  onStats         area (m²), time (s), start, about once a minute while cleaning
  onCleanInfo_V2  state goCharging, trigger workComplete: the job finished; idle follows once docked
  onError         code [0] when there is no error
A job ending with any other trigger, such as a stop from the app, gets no push.
"""

import json
import logging
import os
import tempfile

import push

RESUME_DELAY = 300
MAX_TRIES = 2
KNOWN_TRIGGERS = {"app", "sched", "workComplete"}
KNOWN_MOTIONS = {"working", "pause", "goCharging"}
ENDED = {"goCharging", "idle"}
KEPT_JOBS = 20

log = logging.getLogger("watcher.detector")


class Store:
    """The detector's state as one JSON file, replaced whole so a crash never leaves half of it."""

    def __init__(self, path):
        self._path = path

    def load(self):
        try:
            with open(self._path) as f:
                return json.load(f)
        except FileNotFoundError:
            return {}

    def save(self, state):
        fd, temporary = tempfile.mkstemp(dir=os.path.dirname(self._path) or ".")
        with os.fdopen(fd, "w") as f:
            json.dump(state, f)
        os.replace(temporary, self._path)


class Detector:
    """Follows one cleaning job at a time; `send` takes a push message, `resume` a robot."""

    def __init__(self, store, send, resume, clock):
        self._store = store
        self._send = send
        self._resume = resume
        self._clock = clock
        state = store.load()
        self._job = state.get("job")
        self._done = state.get("done", [])

    def report(self, event, robot, data):
        handler = {
            "onCleanInfo_V2": self._clean_info,
            "onStats": self._stats,
            "onError": self._error,
        }.get(event)
        if handler is not None:
            handler(list(robot), data)
            self._save()

    def tick(self):
        job = self._job
        if job is None:
            return
        now = self._now()
        if job["resume_at"] is not None and now >= job["resume_at"]:
            job["resume_at"] = None
            self._try_resume()
        elif job["check_at"] is not None and now >= job["check_at"]:
            job["check_at"] = None
            if job["errors"]:
                self._try_resume() if job["tries"] < MAX_TRIES else self._give_up()
        else:
            return
        self._save()

    def _clean_info(self, robot, data):
        state = data.get("state")
        trigger = data.get("trigger")
        clean = data.get("cleanState") or {}
        if trigger is not None and trigger not in KNOWN_TRIGGERS:
            log.info("unknown trigger %s with state %s", trigger, state)
        if state == "clean":
            self._cleaning(robot, clean.get("cid"), clean.get("motionState"))
        elif state in ENDED:
            self._ended(trigger)
        else:
            log.info("unknown state %s, nothing done", state)

    def _cleaning(self, robot, cid, motion):
        job = self._job
        if job is None or (cid and job["id"] and cid != job["id"]):
            if job is not None:
                log.info("job %s replaced by a new one", job["id"])
            job = self._job = self._new_job(robot, cid)
        elif cid and not job["id"]:
            job["id"] = cid
        if motion not in KNOWN_MOTIONS:
            log.info("unknown motion state %s", motion)
        if motion == "working" and job["errors"]:
            log.info("job %s is working again", self._key(job))
            self._clear_errors(job)

    def _ended(self, trigger):
        job = self._job
        if job is None:
            return
        self._job = None
        if trigger != "workComplete":
            log.info("job %s ended by %s, no push", self._key(job), trigger)
            return
        keys = [k for k in (job["id"], self._start_key(job)) if k]
        if any(k in self._done for k in keys):
            return
        self._done = (self._done + keys)[-KEPT_JOBS:]
        self._push(push.finished(self._key(job), job["area"], job["seconds"], int(self._now())))

    def _stats(self, robot, data):
        start = data.get("start")
        if self._job is None:
            if start and f"start:{start}" in self._done:
                return
            self._job = self._new_job(robot, None)
        job = self._job
        job["area"] = data.get("area", job["area"])
        job["seconds"] = data.get("time", job["seconds"])
        job["start"] = start or job["start"]

    def _error(self, robot, data):
        raw = data.get("code", [])
        codes = [c for c in (raw if isinstance(raw, list) else [raw]) if c]
        job = self._job
        if job is None:
            if codes:
                log.info("error %s with no job running, no push", codes)
            return
        if not codes:
            self._clear_errors(job)
            return
        new = [c for c in codes if c not in job["errors"]]
        job["errors"] = sorted(set(job["errors"]) | set(codes))
        for code in new:
            if job["tries"] >= MAX_TRIES:
                self._give_up()
            else:
                self._push(push.error(self._key(job), code, int(self._now())))
        if new and job["tries"] < MAX_TRIES and job["check_at"] is None:
            job["resume_at"] = self._now() + RESUME_DELAY

    def _try_resume(self):
        job = self._job
        if not job["errors"]:
            return
        job["tries"] += 1
        try:
            self._resume(job["robot"])
        except Exception:
            log.exception("resume of job %s failed", self._key(job))
        job["check_at"] = self._now() + RESUME_DELAY
        self._push(
            push.resumed(self._key(job), job["errors"][0], job["tries"], MAX_TRIES, int(self._now()))
        )

    def _give_up(self):
        job = self._job
        if job["gave_up"]:
            return
        job["gave_up"] = True
        self._push(push.gave_up(self._key(job), job["errors"][0], MAX_TRIES, int(self._now())))

    @staticmethod
    def _clear_errors(job):
        job["errors"] = []
        job["resume_at"] = None
        job["check_at"] = None

    @staticmethod
    def _new_job(robot, cid):
        return {
            "id": cid,
            "robot": robot,
            "start": None,
            "area": 0,
            "seconds": 0,
            "errors": [],
            "tries": 0,
            "resume_at": None,
            "check_at": None,
            "gave_up": False,
        }

    @staticmethod
    def _start_key(job):
        return f"start:{job['start']}" if job["start"] else None

    def _key(self, job):
        return job["id"] or self._start_key(job) or "unknown"

    def _push(self, message):
        try:
            self._send(message)
            log.info("push %s sent", message["message"]["data"]["type"])
        except Exception:
            log.exception("push %s failed", message["message"]["data"]["type"])

    def _now(self):
        return self._clock()

    def _save(self):
        self._store.save({"job": self._job, "done": self._done})
