"""The public listener: `/api/v1/`, the only part of the hub the internet reaches."""

import http.server
import json
import logging
import threading

log = logging.getLogger("hub.public")

BODY_LIMIT = 64 * 1024
REQUEST_SECONDS = 10


def robot(device):
    return {
        "id": device.get("did", ""),
        "kind": "ecovacs",
        "name": device.get("nick") or device.get("deviceName", ""),
        "model": device.get("deviceName", ""),
        "online": device.get("status") == 1,
        "capabilities": [],
    }


class Api:
    """Answers `/api/v1/` for a phone that holds a token."""

    def __init__(self, phones, bumper, public_url):
        self._phones = phones
        self._bumper = bumper
        self._public_url = public_url

    def handle(self, method, path, authorization):
        token = authorization[len("Bearer ") :] if authorization.startswith("Bearer ") else ""
        if not token or not self._phones.check(token):
            return 401, {"error": "unauthorized"}
        if method == "GET" and path == "/api/v1/hub":
            return 200, {"public_url": self._public_url}
        if method == "GET" and path == "/api/v1/robots":
            try:
                devices = self._bumper.devices()
            except Exception as e:
                log.warning("Bumper's device list failed: %s", e)
                return 502, {"error": "unreachable", "detail": "Bumper didn't answer"}
            return 200, {"robots": [robot(d) for d in devices]}
        return 404, {"error": "unsupported"}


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
                status, body = api.handle(method, self.path, self.headers.get("Authorization", ""))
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
