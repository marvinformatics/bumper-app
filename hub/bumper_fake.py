"""A Bumper server in memory for the tests, answering each command from fixtures/ecovacs/."""

import base64
import json
import lzma
import struct
from pathlib import Path

import ecovacs
import ecovacs_map

FIXTURES = Path(__file__).resolve().parent / "fixtures" / "ecovacs"
DEVICE = {"did": "did-1", "class": "cls-1", "resource": "res-1", "name": "SERIAL1", "deviceName": "model-1", "nick": "Robot 1", "status": 1}


def fixture(name):
    return json.loads((FIXTURES / f"{name}.json").read_text())


def blob(data):
    """An Ecovacs LZMA blob: LZMA-alone with its 8-byte size field cut to the 4 bytes Ecovacs sends."""
    alone = lzma.compress(data, lzma.FORMAT_ALONE, filters=[{"id": lzma.FILTER_LZMA1, "dict_size": 1 << 18}])
    return base64.b64encode(alone[:5] + len(data).to_bytes(4, "little") + alone[13:]).decode()


def piece(value):
    return bytes(value(r, c) for r in range(ecovacs_map.PIECE) for c in range(ecovacs_map.PIECE))


def small_piece(row, col):
    if row > 3 or col > 2:
        return 0
    if (row, col) == (2, 2):
        return ecovacs_map.CARPET
    return ecovacs_map.WALL if row == 3 else ecovacs_map.FLOOR


def map_answers(pieces=None):
    pieces = {36: piece(small_piece)} if pieces is None else pieces
    fx = fixture("map")
    crcs = ",".join("42" if i in pieces else ecovacs_map.EMPTY_PIECE for i in range(64))
    return {
        "getCachedMapInfo": fx["getCachedMapInfo"],
        "getMajorMap": {"value": crcs},
        "getMinorMap": lambda d: {"pieceValue": blob(pieces[d["pieceIndex"]])},
        "getMapSet": lambda d: fx["getMapSet"][d["type"]],
        "getMapSubSet": lambda d: fx["getMapSubSet"][d["type"]][d["mssid"]],
        "getPos_V2": fx["getPos_V2"],
    }


def trace_bytes(points):
    return b"".join(struct.pack("<hhB", x, y, 0 if connected else 0x80) for x, y, connected in points)


def trace_answers(points, tid="trace-1"):
    def page(data):
        start, count = data["traceStart"], data["pointCount"]
        found = {"tid": tid, "totalCount": len(points), "traceStart": start, "pointCount": count}
        chosen = points[start : start + count]
        return {**found, "traceValue": blob(trace_bytes(chosen))} if chosen else found

    return {"getMapTrace": page}


class Fail:
    def __init__(self, detail="unsupported", code=None):
        self.detail = detail
        self.code = code


class FakeBumper:
    def __init__(self, *answers, devices=(DEVICE,)):
        self.answers = {}
        for more in answers:
            self.answers.update(more)
        self.devices = list(devices)
        self.requests = []

    def post(self, url, body):
        self.requests.append((url, body))
        if url.endswith("/api/appsvr/app.do"):
            return {"code": 0, "devices": self.devices}
        name, data = body["cmdName"], body["payload"]["body"]["data"]
        answer = self.answers.get(name, Fail())
        if callable(answer):
            answer = answer(data)
        if isinstance(answer, Exception):
            raise answer
        if isinstance(answer, Fail):
            if answer.code is None:
                return {"ret": "fail", "debug": answer.detail}
            return {"ret": "ok", "resp": {"body": {"code": answer.code, "msg": answer.detail}}}
        return {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": answer}}}

    def sent(self, name=None):
        return [b["payload"]["body"]["data"] for _, b in self.requests if b.get("cmdName") and name in (None, b["cmdName"])]

    def names(self):
        return [b["cmdName"] for _, b in self.requests if b.get("cmdName")]

    def link(self):
        return ecovacs.Link("http://bumper.test/", post=lambda url, body: self.post(url, body), clock=lambda: 1_700_000_000, offset=lambda: 330)


class Names:
    def __init__(self, names=None):
        self.names = names or {}

    def get(self, robot, mid):
        return dict(self.names.get((robot, mid), {}))


def robot(fake, names=None, clock=lambda: 1766316000, new_sid=lambda: "17663160000001"):
    return ecovacs.Ecovacs(fake.link(), DEVICE, names or Names(), clock=clock, new_sid=new_sid)
