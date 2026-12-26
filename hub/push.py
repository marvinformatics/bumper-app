"""The push messages the watcher sends; contract/push/*.json holds one example of each."""

TOPIC = "bumper-cleaning"


def _message(robot, data):
    return {
        "message": {
            "topic": TOPIC,
            "android": {"priority": "high"},
            "data": {key: str(value) for key, value in {**data, "robot": robot}.items()},
        }
    }


def with_alert(message, alert):
    data = {**message["message"]["data"], "alert": alert}
    return {"message": {**message["message"], "data": data}}


def finished(robot, job, area_m2, seconds, at):
    return _message(robot, {"type": "finished", "job": job, "area_m2": area_m2, "seconds": seconds, "at": at})


def error(robot, job, code, at):
    return _message(robot, {"type": "error", "job": job, "code": code, "at": at})


def resumed(robot, job, code, attempt, tries, at):
    return _message(robot, {"type": "resumed", "job": job, "code": code, "try": attempt, "tries": tries, "at": at})


def docking(robot, job, code, attempt, tries, at):
    return _message(robot, {"type": "docking", "job": job, "code": code, "try": attempt, "tries": tries, "at": at})


def low_battery(robot, job, code, battery, at):
    return _message(robot, {"type": "low_battery", "job": job, "code": code, "battery": battery, "at": at})


def not_resumed(robot, job, code, at):
    return _message(robot, {"type": "not_resumed", "job": job, "code": code, "at": at})


def gave_up(robot, job, code, tries, at):
    return _message(robot, {"type": "gave_up", "job": job, "code": code, "tries": tries, "at": at})


def unreachable(robot, job, last_seen, at):
    seen = {} if last_seen is None else {"last_seen": last_seen}
    return _message(robot, {"type": "unreachable", "job": job, **seen, "at": at})


def reachable(robot, job, ended, at):
    return _message(robot, {"type": "reachable", "job": job, "ended": "true" if ended else "false", "at": at})
