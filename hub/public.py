"""The public listener: `/api/v1/`, the only part of the hub the internet reaches."""

import http.server
import json
import logging
import re
import threading
import urllib.parse

import ecovacs
import errors

log = logging.getLogger("hub.public")

BODY_LIMIT = 64 * 1024
REQUEST_SECONDS = 10


ROBOT = re.compile(r"/api/v1/robots/([^/]+)/(.+)")
ALERT = re.compile(r"/api/v1/alerts/([A-Za-z0-9_-]{1,64})")


def _json(body):
    try:
        value = json.loads(body or b"{}")
    except ValueError as e:
        raise errors.bad_request(f"the body is not JSON: {e}") from e
    if not isinstance(value, dict):
        raise errors.bad_request("the body is a JSON object")
    return value


def _trace_query(query):
    try:
        asked = urllib.parse.parse_qs(query, max_num_fields=4)
    except ValueError as e:
        raise errors.bad_request(str(e)) from e
    since = (asked.get("since") or ["0"])[-1]
    if not since.isascii() or not since.isdigit() or len(since) > 9:
        raise errors.bad_request("since is a count of points, 0 or more")
    trace = (asked.get("trace") or [None])[-1]
    return int(since), trace


def _names_request(request):
    mid, names = request.get("map"), request.get("names")
    if not isinstance(mid, str) or not mid or not isinstance(names, dict):
        raise errors.bad_request("room names need a map id and a names object")
    return mid, names


class Robots:
    """Every robot the drivers know, by id; Bumper's list is read again when an id is missing."""

    def __init__(self, link, make, others=()):
        self._link = link
        self._make = make
        self._others = {r.id: r for r in others}
        self._lock = threading.Lock()
        self._known = {}

    def list(self):
        try:
            devices = [d for d in self._link.devices() if isinstance(d.get("did"), str) and d["did"]]
        except errors.ApiError as e:
            if not self._others:
                raise
            log.warning("Bumper's robots left out: %s", e.detail)
            return list(self._others.values())
        with self._lock:
            known = {}
            for device in devices:
                robot = known[device["did"]] = self._known.get(device["did"]) or self._make(device)
                robot.device = device
            self._known = known
            return list(known.values()) + list(self._others.values())

    def get(self, robot_id):
        with self._lock:
            found = self._others.get(robot_id) or self._known.get(robot_id)
        if found is None:
            found = next((r for r in self.list() if r.id == robot_id), None)
        if found is None:
            raise errors.unknown_robot(robot_id)
        return found


class Api:
    """Answers `/api/v1/` for a phone that holds a token."""

    def __init__(self, phones, robots, names, public_url, alerts=None):
        self._phones = phones
        self._robots = robots
        self._names = names
        self._public_url = public_url
        self._alerts = alerts

    def handle(self, method, path, authorization, body=b""):
        token = authorization[len("Bearer ") :] if authorization.startswith("Bearer ") else ""
        if not token or not self._phones.check(token):
            return 401, {"error": "unauthorized"}
        try:
            return 200, self._route(method, path, body)
        except errors.ApiError as e:
            if e.status >= 500:
                log.warning("%s %s: %s", method, path, e)
            return e.status, e.body()
        except Exception:
            log.exception("%s %s failed", method, path)
            return 500, {"error": "internal", "detail": None}

    def _route(self, method, target, body):
        path, _, query = target.partition("?")
        if method == "GET" and path == "/api/v1/hub":
            return {"public_url": self._public_url}
        if method == "GET" and path == "/api/v1/robots":
            return {"robots": [r.summary() for r in self._robots.list()]}
        alert = ALERT.fullmatch(path)
        if method == "GET" and alert and self._alerts:
            return self._alerts.get(alert.group(1))
        match = ROBOT.fullmatch(path)
        if not match:
            raise errors.unsupported()
        robot_id, rest = match.groups()
        call = (method, rest)
        if call == ("GET", "status"):
            return self._robots.get(robot_id).status()
        if call == ("POST", "clean"):
            return self._robots.get(robot_id).clean(_json(body))
        if method == "POST" and rest in ecovacs.CONTROLS:
            return self._robots.get(robot_id).control(rest)
        if call == ("GET", "settings"):
            return self._robots.get(robot_id).settings()
        if call == ("PATCH", "settings"):
            return self._robots.get(robot_id).patch_settings(_json(body))
        if call == ("GET", "consumables"):
            return self._robots.get(robot_id).consumables()
        reset = re.fullmatch(r"consumables/([^/]+)/reset", rest)
        if method == "POST" and reset:
            return self._robots.get(robot_id).reset_consumable(reset.group(1))
        if call == ("GET", "map"):
            found = self._robots.get(robot_id).map()
            if found is None:
                raise errors.ApiError(404, "no_map", "the robot hasn't built a map yet")
            return found
        if call == ("GET", "positions"):
            return self._robots.get(robot_id).positions()
        if call == ("GET", "trace"):
            since, trace = _trace_query(query)
            return self._robots.get(robot_id).trace(since, trace)
        if call == ("GET", "zones"):
            return self._robots.get(robot_id).zones()
        if call == ("PUT", "zones"):
            return self._robots.get(robot_id).put_zones(_json(body))
        if call == ("GET", "schedules"):
            return self._robots.get(robot_id).schedules()
        if call == ("PUT", "schedules"):
            return self._robots.get(robot_id).put_schedules(_json(body))
        room = re.fullmatch(r"rooms/([^/]+)", rest)
        if method == "PUT" and room:
            request = _json(body)
            return self._name_rooms(robot_id, {"map": request.get("map"), "names": {room.group(1): request.get("name")}})
        if call == ("POST", "room-names"):
            return self._name_rooms(robot_id, _json(body), only_missing=True)
        raise errors.unsupported()

    def _name_rooms(self, robot_id, request, only_missing=False):
        robot = self._robots.get(robot_id)
        if "rooms" not in robot.summary()["capabilities"]:
            raise errors.unsupported("this robot has no rooms yet")
        mid, names = _names_request(request)
        try:
            return {"map": mid, "names": self._names.set(robot.id, mid, names, only_missing)}
        except ValueError as e:
            raise errors.bad_request(str(e)) from e


def body_length(headers):
    text = (headers.get("Content-Length") or "0").strip()
    return int(text) if text.isascii() and text.isdigit() else None


def serve(api, port, beat=lambda: None):
    class Server(http.server.ThreadingHTTPServer):
        daemon_threads = True

        def service_actions(self):
            beat()

    class Handler(http.server.BaseHTTPRequestHandler):
        timeout = REQUEST_SECONDS

        def _answer(self, method):
            length = body_length(self.headers)
            if length is None:
                status, body = 400, {"error": "bad_request"}
            elif length > BODY_LIMIT:
                status, body = 413, {"error": "too_large"}
            else:
                sent = self.rfile.read(length) if length else b""
                status, body = api.handle(method, self.path, self.headers.get("Authorization", ""), sent)
            data = json.dumps(body).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            self._answer("GET")

        def do_POST(self):
            self._answer("POST")

        def do_PUT(self):
            self._answer("PUT")

        def do_PATCH(self):
            self._answer("PATCH")

        def do_DELETE(self):
            self._answer("DELETE")

        def log_message(self, *args):
            pass

    server = Server(("", port), Handler)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    return server
