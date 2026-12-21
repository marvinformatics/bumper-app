"""Turns the robot's reports into actions (Push, Check, Resume) that the watcher runs outside its lock."""

import json
import logging
import os
import tempfile
from dataclasses import dataclass

import push

RESUME_DELAY = 300
MAX_TRIES = 2
JOB_SILENCE = 30 * 60
UNREAD_LIMIT = 30 * 60
MIN_BATTERY = 20
NO_ERROR = {0, 100}
LOW_BATTERY = {101, 115}
KNOWN_TRIGGERS = {"app", "sched", "workComplete"}
KNOWN_MOTIONS = {"working", "pause", "goCharging"}
ENDED = {"goCharging", "idle"}
KEPT_JOBS = 20
NO_JOB = "robot"
CLEANING = "clean"
DOCKING = "dock"
EXPECTED_STATE = {CLEANING: "clean", DOCKING: "goCharging"}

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
    """Send the robot a clean resume, or a charge order when `dock`, then call `resume_done`."""

    key: str
    robot: tuple
    dock: bool = False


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
    """Follows one job at a time, against `clock` in seconds."""

    def __init__(self, store, clock):
        self._store = store
        self._clock = clock
        state = store.load()
        job = state.get("job")
        self._job = job if isinstance(job, dict) and "key" in job else None
        if self._job is not None:
            if self._job["busy"]:
                self._job["busy"] = False
                self._job["check_at"] = clock() + RESUME_DELAY
        done = state.get("done")
        self._done = done if isinstance(done, list) else []
        loose = state.get("loose_errors")
        self._loose_errors = loose if isinstance(loose, list) else []
        self._last_state = state.get("last_state")
        self._last_key = state.get("last_key") or NO_JOB
        self._last_start = state.get("last_start")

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
            actions = self._check(job) if job["errors"] else []
        else:
            return []
        self._save()
        return actions

    def checked(self, key, info, battery, charging):
        """The robot's clean state (getCleanInfo_V2 data), battery level and whether it is charging,
        each None if unread."""
        job = self._job
        if job is None or job["key"] != key:
            return []
        job["busy"] = False
        actions = self._decide(job, info, battery, charging)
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
        code = job["resume_code"]
        build = push.docking if job["mode"] == DOCKING else push.resumed
        return [Push(build(job["robot"][0], key, code, self._tries(job, code), MAX_TRIES, self._at()))]

    def _decide(self, job, info, battery, charging):
        code = self._retried_code(job)
        given_up = code is None
        if given_up:
            code = next(iter(job["errors"]), None)
        if code is None or LOW_BATTERY & set(job["errors"]):
            return []
        if info is None or battery is None or charging is None:
            if job["unread_since"] is None:
                job["unread_since"] = self._now()
            if self._now() - job["unread_since"] >= UNREAD_LIMIT:
                return self._not_resumed(job, code, f"robot unread for {UNREAD_LIMIT} s", "unread")
            log.info("job %s: robot state unread, checked again on the next tick", job["key"])
            job["resume_at"] = self._now()
            return []
        job["unread_since"] = None
        clean = info.get("cleanState") or {}
        running = clean.get("id") or clean.get("cid")
        motion = clean.get("motionState")
        reading = (
            f"state={info.get('state')} trigger={info.get('trigger')} "
            f"motion={motion} id={running} battery={battery} charging={charging}"
        )
        if charging:
            log.info("job %s: robot is on its charger, left to it (%s)", job["key"], reading)
            self._clear_errors(job)
            return []
        if info.get("state") != EXPECTED_STATE[job["mode"]]:
            why = f"robot is no longer {EXPECTED_STATE[job['mode']]}"
            return self._not_resumed(job, code, why, reading)
        if not job["id"] and running and running not in self._done:
            job["id"] = running
        if running != job["id"] and (running or job["mode"] == CLEANING):
            return self._not_resumed(job, code, "robot runs another job", reading)
        if motion == "working" or (motion == "goCharging" and job["mode"] == CLEANING):
            log.info("job %s: robot is moving again (%s)", job["key"], reading)
            self._clear_errors(job)
            return []
        if motion != "pause":
            return self._not_resumed(job, code, "robot is not paused", reading)
        if given_up:
            return self._not_resumed(job, code, "robot stuck again on a code already given up", reading)
        tries = self._tries(job, code)
        if tries >= MAX_TRIES:
            log.info("job %s: still stuck on %s after %d tries (%s)", job["key"], code, tries, reading)
            return self._give_up(job, code)
        if battery < MIN_BATTERY:
            log.info("job %s: battery too low to retry (%s)", job["key"], reading)
            job["no_resume"] = True
            return [Push(push.low_battery(job["robot"][0], job["key"], code, battery, self._at()))]
        job["tries"][str(code)] = tries + 1
        job["busy"] = True
        job["resume_code"] = code
        return [Resume(job["key"], tuple(job["robot"]), dock=job["mode"] == DOCKING)]

    def _not_resumed(self, job, code, why, reading):
        log.info("job %s: %s, no resume (%s)", job["key"], why, reading)
        job["no_resume"] = True
        job["repushed"] = [c for c in job["repushed"] if c not in job["errors"]]
        return [Push(push.not_resumed(job["robot"][0], job["key"], code, self._at()))]

    def _check(self, job):
        if job["no_resume"]:
            return []
        job["busy"] = True
        return [Check(job["key"], tuple(job["robot"]))]

    def _clean_info(self, robot, data):
        state = data.get("state")
        trigger = data.get("trigger")
        clean = data.get("cleanState") or {}
        cid = clean.get("cid") or clean.get("id")
        if trigger is not None and trigger not in KNOWN_TRIGGERS:
            log.info("unknown trigger %s with state %s", trigger, state)
        if state == "clean":
            actions = self._cleaning(robot, cid, clean.get("motionState"))
        elif state == "goCharging":
            ended = self._job if self._job is not None and self._job["mode"] == CLEANING else None
            actions = self._ended(state, trigger)
            self._docking(robot, cid, ended)
        elif state == "idle":
            actions = self._ended(state, trigger)
        else:
            log.info("unknown state %s, nothing done", state)
            actions = []
        if state is not None:
            self._last_state = state
        return actions

    def _cleaning(self, robot, cid, motion):
        job = self._job
        following = job is not None and job["mode"] == CLEANING
        if not following and cid and cid in self._done:
            log.info("job %s already finished, report ignored", cid)
            return []
        if not following or (cid and job["id"] and cid != job["id"]):
            if job is not None:
                log.info("job %s replaced by a new one", job["key"])
            job = self._job = self._new_job(robot, cid, None, CLEANING)
        elif cid and not job["id"]:
            job["id"] = cid
        job["seen"] = self._now()
        job["motion"] = motion
        if motion not in KNOWN_MOTIONS:
            log.info("unknown motion state %s", motion)
        return []

    def _docking(self, robot, cid, ended):
        job = self._job
        if job is None:
            same = ended is not None and (cid is None or ended["id"] in (None, cid))
            key = ended["key"] if same else cid or self._last_key
            job = self._job = self._new_job(robot, cid, None, DOCKING, key)
            log.info("following job %s back to the dock", key)
        elif cid and not job["id"]:
            job["id"] = cid
        job["seen"] = self._now()

    def _ended(self, state, trigger):
        job = self._job
        if job is None:
            return []
        if job["mode"] == DOCKING:
            if state == "idle":
                log.info("job %s docked", job["key"])
                self._job = None
            return []
        self._job = None
        self._last_key = job["key"]
        self._last_start = self._number(job["start"]) or int(self._now())
        if trigger != "workComplete":
            log.info("job %s ended by %s, no push", job["key"], trigger)
            return []
        keys = [k for k in (job["key"], job["id"], self._start_key(job["start"])) if k]
        if any(k in self._done for k in keys):
            return []
        self._done = (self._done + list(dict.fromkeys(keys)))[-KEPT_JOBS:]
        return [Push(push.finished(job["robot"][0], job["key"], job["area"], job["seconds"], self._at()))]

    def _stats(self, robot, data):
        start = data.get("start")
        job = self._job
        if job is not None and job["mode"] == DOCKING:
            log.info("stats while job %s heads to the dock, ignored", job["key"])
            return []
        if job is None:
            if not self._starts_a_job(start):
                log.info("stats of a job that already ended, ignored")
                return []
            job = self._job = self._new_job(robot, None, start, CLEANING)
        job["seen"] = self._now()
        job["area"] = data.get("area", job["area"])
        job["seconds"] = data.get("time", job["seconds"])
        job["start"] = start or job["start"]
        return []

    def _starts_a_job(self, start):
        if start and self._start_key(start) in self._done:
            return False
        if self._last_state not in ENDED:
            return True
        begun = self._number(start)
        return begun is not None and self._last_start is not None and begun > self._last_start

    def _error(self, robot, data):
        raw = data.get("code", [])
        codes = [c for c in (raw if isinstance(raw, list) else [raw]) if c not in NO_ERROR]
        job = self._job
        if job is None:
            return self._loose_error(robot[0], codes)
        if not codes:
            self._clear_errors(job)
            return []
        new = [c for c in codes if c not in job["errors"]]
        job["errors"] = sorted(set(codes))
        if not new:
            return []
        waiting = job["resume_at"] is not None or job["check_at"] is not None or job["busy"]
        fresh = [c for c in new if c not in job["pushed"]]
        back = [c for c in new if c in job["gave_up"]]
        repush = [c for c in back if c not in job["repushed"]]
        job["pushed"] = job["pushed"] + fresh
        job["repushed"] = job["repushed"] + repush
        actions = [Push(push.error(job["robot"][0], job["key"], code, self._at())) for code in fresh + repush]
        code = self._retried_code(job)
        resumable = not (LOW_BATTERY & set(job["errors"])) and not self._silent(job)
        if resumable and not waiting and (code is not None or back):
            stuck_again = code is not None and self._tries(job, code) >= MAX_TRIES
            job["resume_at"] = self._now() + (0 if stuck_again else RESUME_DELAY)
        return actions

    def _loose_error(self, robot, codes):
        if not codes:
            self._loose_errors = []
            return []
        new = [c for c in codes if c not in self._loose_errors]
        self._loose_errors = sorted(set(self._loose_errors) | set(codes))
        if new:
            log.info("error %s with no job running, pushed without a resume", new)
        return [Push(push.error(robot, self._last_key, code, self._at())) for code in new]

    def _give_up(self, job, code):
        job["gave_up"] = job["gave_up"] + [c for c in job["errors"] if c not in job["gave_up"]]
        return [Push(push.gave_up(job["robot"][0], job["key"], code, self._tries(job, code), self._at()))]

    @staticmethod
    def _retried_code(job):
        return next((c for c in job["errors"] if c not in job["gave_up"]), None)

    @staticmethod
    def _tries(job, code):
        return job["tries"].get(str(code), 0)

    def _silent(self, job):
        return self._now() - job["seen"] >= JOB_SILENCE

    @staticmethod
    def _clear_errors(job):
        job["errors"] = []
        job["resume_at"] = None
        job["check_at"] = None
        job["no_resume"] = False
        job["unread_since"] = None

    def _new_job(self, robot, cid, start, mode, key=None):
        self._loose_errors = []
        return {
            "key": key or cid or self._start_key(start) or f"seen:{int(self._now())}",
            "mode": mode,
            "id": cid,
            "robot": robot,
            "start": start,
            "area": 0,
            "seconds": 0,
            "motion": None,
            "seen": self._now(),
            "errors": [],
            "pushed": [],
            "resume_code": None,
            "tries": {},
            "resume_at": None,
            "check_at": None,
            "busy": False,
            "gave_up": [],
            "repushed": [],
            "unread_since": None,
            "no_resume": False,
        }

    @staticmethod
    def _start_key(start):
        return f"start:{start}" if start else None

    @staticmethod
    def _number(value):
        try:
            return int(value)
        except (TypeError, ValueError):
            return None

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
                "last_start": self._last_start,
            }
        )
