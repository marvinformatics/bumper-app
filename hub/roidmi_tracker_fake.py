"""A made-up ROIDMI tracker on a local port, serving its listing, position and map uploads as the real one does, for the tests."""

import hashlib
import io
import json
import struct
import tarfile
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from roidmi_map_fake import MAP_ID

POINTS = [[-900, -1900], [-850, -1900], [-850, -1850]]
SESSION = 1700000100


def path_and_pos(x_m=-0.85, y_m=-1.85, heading=1.5, session=SESSION, points=POINTS):
    body = struct.pack("<3f2I4x", x_m, y_m, heading, session, len(points)) + b"".join(struct.pack("<2i", *p) for p in points)
    return body + hashlib.md5(body).hexdigest().encode() + b"\0"


def map_upload(map_id=MAP_ID, member="LastRecord/path_map"):
    out = io.BytesIO()
    with tarfile.open(fileobj=out, mode="w:gz") as archive:
        for name, data in (("LastRecord/Charger", b"\1"), (member, struct.pack("<2I", map_id, 0))):
            info = tarfile.TarInfo(name)
            info.size = len(data)
            archive.addfile(info, io.BytesIO(data))
    return out.getvalue()


def name_at(seconds, suffix):
    return time.strftime("%Y%m%d-%H%M%S", time.gmtime(seconds)) + suffix


class FakeTracker:
    def __init__(self, posted_at):
        self.listing = {"maps": [name_at(posted_at, ".tar.gz")], "pos": [name_at(posted_at, ".bin")]}
        self.bodies = {"/pos/": path_and_pos(), "/map/": map_upload()}
        self.status = 200
        self.statuses = {}
        self.delay = 0
        self.drip = 0
        self.piece = 1 << 20
        self.headers = {}
        self.requests = []
        tracker = self

        class Handler(BaseHTTPRequestHandler):
            def do_GET(self):
                tracker.requests.append(self.path)
                time.sleep(tracker.delay)
                body = json.dumps(tracker.listing).encode() if self.path == "/" else tracker.bodies.get(self.path, b"")
                try:
                    self.send_response(tracker.statuses.get(self.path, tracker.status))
                    for name, value in tracker.headers.items():
                        self.send_header(name, value)
                    self.send_header("Content-Length", str(len(body)))
                    self.end_headers()
                    for i in range(0, len(body), tracker.piece):
                        self.wfile.write(body[i : i + tracker.piece])
                        self.wfile.flush()
                        time.sleep(tracker.drip)
                except OSError:
                    pass

            def log_message(self, *args):
                pass

        self._server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        self._server.daemon_threads = True
        self.url = f"http://127.0.0.1:{self._server.server_address[1]}/"
        threading.Thread(target=self._server.serve_forever, daemon=True).start()

    def post(self, posted_at, pos=None, upload=None):
        if pos is not None:
            self.listing["pos"].append(name_at(posted_at, ".bin"))
            self.bodies["/pos/"] = pos
        if upload is not None:
            self.listing["maps"].append(name_at(posted_at, ".tar.gz"))
            self.bodies["/map/"] = upload

    def close(self):
        self._server.shutdown()
        self._server.server_close()
