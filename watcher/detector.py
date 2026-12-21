"""Turns the robot's reports into pushes, and resumes a job that stopped on an error.

What a T9 reports, from a capture of one clean:
  onCleanInfo_V2  state clean, cleanState.motionState working, cleanState.cid: the job started
  onStats         area (m²), time (s), start, about once a minute while cleaning
  onCleanInfo_V2  state goCharging, trigger workComplete: the job finished; idle follows once docked
  onError         code [0] when there is no error
A job ending with any other trigger, such as a stop from the app, gets no push. Asked over REST,
getCleanInfo_V2 names the job cleanState.id instead of cid.

The detector only decides. It returns actions (Push, Check, Resume) that the watcher runs outside
its lock, then reports a Check's reading back through `checked` and a Resume's result through
`resume_done`.
"""

import json
import logging
import os
import tempfile
from dataclasses import dataclass

import push

RESUME_DELAY = 300
MAX_TRIES = 2
JOB_SILENCE = 30 * 60
MIN_BATTERY = 20
NO_ERROR = {0, 100}
LOW_BATTERY = {101, 115}
KNOWN_TRIGGERS = {"app", "sched", "workComplete"}
KNOWN_MOTIONS = {"working", "pause", "goCharging"}
ENDED = {"goCharging", "idle"}
KEPT_JOBS = 20
NO_JOB = "robot"

log = logging.getLogger("watcher.detector")


@dataclass(frozen=True)
class Push:
    message: dict


@dataclass(frozen=True)
class Check:
    """Read the robot's clean state and battery, then call `checked` with them."""

    key: str
    robot: tuple


@dataclass(frozen=True)
class Resume:
    """Send the robot a resume, then call `resume_done` with whether it took it."""

    key: str
    robot: tuple


class Store:
    """The detector's state as one JSON file, replaced whole so a crash never leaves half of it."""

    def __init__(self, path):
        self._path = path

    def load(self):
        try:
            with open(self._path) as f:
                state = json.load(f)
        except FileNotFoundError:
            return {}
        except ValueError:
            log.warning("state file %s is not JSON, starting empty", self._path)
            return {}
        if not isinstance(state, dict):
            log.warning("state file %s holds no object, starting empty", self._path)
            return {}
        return state

    def save(self, state):
        fd, temporary = tempfile.mkstemp(dir=os.path.dirname(self._path) or ".")
        try:
            with os.fdopen(fd, "w") as f:
                json.dump(state, f)
                f.flush()
                os.fsync(f.fileno())
            os.replace(temporary, self._path)
        except BaseException:
            if os.path.exists(temporary):
                os.remove(temporary)
            raise


class Detector:
    """Follows one cleaning job at a time, against `clock` in seconds."""

    def __init__(self, store, clock):
        self._store = store
        self._clock = clock
        state = store.load()
        job = state.get("job")
        self._job = job if isinstance(job, dict) and "key" in job else None
        if self._job is not None and self._job["busy"]:
            self._job["busy"] = False
            self._job["check_at"] = clock() + RESUME_DELAY
        done = state.get("done")
        self._done = done if isinstance(done, list) else []
        loose = state.get("loose_errors")
        self._loose_errors = loose if isinstance(loose, list) else []
        self._last_state = state.get("last_state")
        self._last_key = state.get("last_key") or NO_JOB

    def report(self, event, robot, data):
        handler = {
            "onCleanInfo_V2": self._clean_info,
            "onStats": self._stats,
            "onError": self._error,
        }.get(event)
        if handler is None:
            return []
        actions = handler(list(robot), data)
        self._save()
        return actions

    def tick(self):
        job = self._job
        if job is None or job["busy"]:
            return []
        now = self._now()
        if job["resume_at"] is None and job["check_at"] is None:
            return []
        if self._silent(job):
            log.info("job %s silent for %d s, no resume", job["key"], now - job["seen"])
            job["resume_at"] = None
            job["check_at"] = None
            actions = []
        elif job["resume_at"] is not None and now >= job["resume_at"]:
            job["resume_at"] = None
            actions = self._check(job)
        elif job["check_at"] is not None and now >= job["check_at"]:
            job["check_at"] = None
            actions = []
            if job["errors"]:
                actions = self._check(job) if job["tries"] < MAX_TRIES else self._give_up(job)
        else:
            return []
        self._save()
        return actions

    def checked(self, key, info, battery):
        """The robot's clean state (getCleanInfo_V2 data) and battery level, either None if unread."""
        job = self._job
        if job is None or job["key"] != key:
            return []
        job["busy"] = False
        actions = self._decide(job, info, battery)
        self._save()
        return actions

    def resume_done(self, key, ok):
        job = self._job
        if job is None or job["key"] != key:
            return []
        job["busy"] = False
        job["check_at"] = self._now() + RESUME_DELAY
        self._save()
        if not ok:
            return []
        return [Push(push.resumed(key, job["errors"][0], job["tries"], MAX_TRIES, self._at()))]

    def _decide(self, job, info, battery):
        if not job["errors"] or LOW_BATTERY & set(job["errors"]):
            return []
        if info is None or battery is None:
            log.info("job %s: robot state unread, checked again on the next tick", job["key"])
            job["resume_at"] = self._now()
            return []
        clean = info.get("cleanState") or {}
        running = clean.get("id") or clean.get("cid")
        reading = (
            f"state={info.get('state')} trigger={info.get('trigger')} "
            f"motion={clean.get('motionState')} id={running} battery={battery}"
        )
        if info.get("state") != "clean":
            log.info("job %s: robot is not cleaning, no resume (%s)", job["key"], reading)
            job["no_resume"] = True
            return [Push(push.not_resumed(job["key"], job["errors"][0], self._at()))]
        if not job["id"] and running and running not in self._done:
            job["id"] = running
        if running != job["id"]:
            log.info("job %s: robot runs another job, no resume (%s)", job["key"], reading)
            job["no_resume"] = True
            return []
        if clean.get("motionState") == "working":
            log.info("job %s: robot is working again (%s)", job["key"], reading)
            self._clear_errors(job)
            return []
        if battery < MIN_BATTERY:
            log.info("job %s: battery too low to resume (%s)", job["key"], reading)
            job["no_resume"] = True
            return [Push(push.low_battery(job["key"], job["errors"][0], battery, self._at()))]
        job["tries"] += 1
        job["busy"] = True
        return [Resume(job["key"], tuple(job["robot"]))]

    def _check(self, job):
        if job["no_resume"]:
            return []
        job["busy"] = True
        return [Check(job["key"], tuple(job["robot"]))]

    def _clean_info(self, robot, data):
        state = data.get("state")
        trigger = data.get("trigger")
        clean = data.get("cleanState") or {}
        if trigger is not None and trigger not in KNOWN_TRIGGERS:
            log.info("unknown trigger %s with state %s", trigger, state)
        if state == "clean":
            actions = self._cleaning(robot, clean.get("cid") or clean.get("id"), clean.get("motionState"))
        elif state in ENDED:
            actions = self._ended(trigger)
        else:
            log.info("unknown state %s, nothing done", state)
            actions = []
        if state is not None:
            self._last_state = state
        return actions

    def _cleaning(self, robot, cid, motion):
        job = self._job
        if job is None and cid and cid in self._done:
            log.info("job %s already finished, report ignored", cid)
            return []
        if job is None or (cid and job["id"] and cid != job["id"]):
            if job is not None:
                log.info("job %s replaced by a new one", job["key"])
            job = self._job = self._new_job(robot, cid, None)
        elif cid and not job["id"]:
            job["id"] = cid
        job["seen"] = self._now()
        job["motion"] = motion
        if motion not in KNOWN_MOTIONS:
            log.info("unknown motion state %s", motion)
        if motion == "working" and job["errors"]:
            log.info("job %s is working again", job["key"])
            self._clear_errors(job)
        return []

    def _ended(self, trigger):
        job = self._job
        if job is None:
            return []
        self._job = None
        self._last_key = job["key"]
        if trigger != "workComplete":
            log.info("job %s ended by %s, no push", job["key"], trigger)
            return []
        keys = [k for k in (job["key"], job["id"], self._start_key(job["start"])) if k]
        if any(k in self._done for k in keys):
            return []
        self._done = (self._done + list(dict.fromkeys(keys)))[-KEPT_JOBS:]
        return [Push(push.finished(job["key"], job["area"], job["seconds"], self._at()))]

    def _stats(self, robot, data):
        start = data.get("start")
        if self._job is None:
            if self._last_state in ENDED:
                log.info("stats after the job ended, ignored")
                return []
            if start and self._start_key(start) in self._done:
                return []
            self._job = self._new_job(robot, None, start)
        job = self._job
        job["seen"] = self._now()
        job["area"] = data.get("area", job["area"])
        job["seconds"] = data.get("time", job["seconds"])
        job["start"] = start or job["start"]
        return []

    def _error(self, robot, data):
        raw = data.get("code", [])
        codes = [c for c in (raw if isinstance(raw, list) else [raw]) if c not in NO_ERROR]
        job = self._job
        if job is None:
            return self._loose_error(codes)
        if not codes:
            self._clear_errors(job)
            return []
        new = [c for c in codes if c not in job["errors"]]
        job["errors"] = sorted(set(job["errors"]) | set(codes))
        if not new:
            return []
        if job["tries"] >= MAX_TRIES and not job["gave_up"]:
            return self._give_up(job)
        actions = [Push(push.error(job["key"], code, self._at())) for code in new]
        resumable = not (LOW_BATTERY & set(job["errors"])) and not self._silent(job)
        if resumable and job["tries"] < MAX_TRIES and job["check_at"] is None and not job["busy"]:
            job["resume_at"] = self._now() + RESUME_DELAY
        return actions

    def _loose_error(self, codes):
        if not codes:
            self._loose_errors = []
            return []
        new = [c for c in codes if c not in self._loose_errors]
        self._loose_errors = sorted(set(self._loose_errors) | set(codes))
        if new:
            log.info("error %s with no job running, pushed without a resume", new)
        return [Push(push.error(self._last_key, code, self._at())) for code in new]

    def _give_up(self, job):
        if job["gave_up"]:
            return []
        job["gave_up"] = True
        return [Push(push.gave_up(job["key"], job["errors"][0], MAX_TRIES, self._at()))]

    def _silent(self, job):
        return self._now() - job["seen"] >= JOB_SILENCE

    @staticmethod
    def _clear_errors(job):
        job["errors"] = []
        job["resume_at"] = None
        job["check_at"] = None
        job["gave_up"] = False
        job["no_resume"] = False

    def _new_job(self, robot, cid, start):
        self._loose_errors = []
        return {
            "key": cid or self._start_key(start) or f"seen:{int(self._now())}",
            "id": cid,
            "robot": robot,
            "start": start,
            "area": 0,
            "seconds": 0,
            "motion": None,
            "seen": self._now(),
            "errors": [],
            "tries": 0,
            "resume_at": None,
            "check_at": None,
            "busy": False,
            "gave_up": False,
            "no_resume": False,
        }

    @staticmethod
    def _start_key(start):
        return f"start:{start}" if start else None

    def _now(self):
        return self._clock()

    def _at(self):
        return int(self._now())

    def _save(self):
        self._store.save(
            {
                "job": self._job,
                "done": self._done,
                "loose_errors": self._loose_errors,
                "last_state": self._last_state,
                "last_key": self._last_key,
            }
        )
