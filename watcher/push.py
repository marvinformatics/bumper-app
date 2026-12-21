"""The push messages the watcher sends; contract/push/*.json holds one example of each."""

TOPIC = "bumper-cleaning"


def _message(data):
    return {
        "message": {
            "topic": TOPIC,
            "android": {"priority": "high"},
            "data": {key: str(value) for key, value in data.items()},
        }
    }


def finished(job, area_m2, seconds, at):
    return _message({"type": "finished", "job": job, "area_m2": area_m2, "seconds": seconds, "at": at})


def error(job, code, at):
    return _message({"type": "error", "job": job, "code": code, "at": at})


def resumed(job, code, attempt, tries, at):
    return _message({"type": "resumed", "job": job, "code": code, "try": attempt, "tries": tries, "at": at})


def docking(job, code, attempt, tries, at):
    return _message({"type": "docking", "job": job, "code": code, "try": attempt, "tries": tries, "at": at})


def low_battery(job, code, battery, at):
    return _message({"type": "low_battery", "job": job, "code": code, "battery": battery, "at": at})


def not_resumed(job, code, at):
    return _message({"type": "not_resumed", "job": job, "code": code, "at": at})


def gave_up(job, code, tries, at):
    return _message({"type": "gave_up", "job": job, "code": code, "tries": tries, "at": at})
