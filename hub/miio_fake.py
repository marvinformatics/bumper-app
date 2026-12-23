"""A ROIDMI in memory for the tests: a real UDP miio endpoint with the real encryption and scripted replies.

Time is the fake's own clock, shared with the client: a dropped request moves it past any deadline, so no test
waits on the wall clock. Reply bodies take `_advance` (seconds), `_hold` (sent just before the next request's
replies), `_corrupt` (a bad checksum) and `_id`; `None` is the robot's own answer.
"""

import hashlib
import json
import socket
import struct
import threading

from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

TOKEN = "00112233445566778899aabbccddeeff"
DEVICE = 0x0A0B0C0D
STAMP = 5000
DROP = 3600


class Clock:
    def __init__(self):
        self.now = 1000.0

    def __call__(self):
        return self.now

    def advance(self, seconds):
        self.now += seconds


def drop(request):
    return [{"_advance": DROP}]


def late(request):
    return [{"_hold": True}, {"_advance": DROP}]


def error(code, message="user ack timeout"):
    return lambda request: [{"error": {"code": code, "message": message}}]


def stale(request):
    return [{"_id": request["id"] - 1, "result": "stale"}, None]


class FakeRoidmi:
    def __init__(self, props=None, token=TOKEN):
        self.token = bytes.fromhex(token)
        key = hashlib.md5(self.token).digest()
        self._cipher = Cipher(algorithms.AES(key), modes.CBC(hashlib.md5(key + self.token).digest()))
        self.clock = Clock()
        self.props = dict(props or {})
        self.effects = {}
        self.script = []
        self.requests = []
        self.plaintexts = []
        self.held = []
        self.hellos = 0
        self.drop_hellos = 0
        self.rejected = 0
        self.socket = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.socket.bind(("127.0.0.1", 0))
        self.port = self.socket.getsockname()[1]
        self._stopping = False
        self._thread = threading.Thread(target=self._serve, daemon=True)
        self._thread.start()

    def close(self):
        self._stopping = True
        try:
            self.socket.shutdown(socket.SHUT_RDWR)
        except OSError:
            pass
        self.socket.close()
        self._thread.join(5)

    def _encrypt(self, data):
        padder = padding.PKCS7(128).padder()
        encryptor = self._cipher.encryptor()
        return encryptor.update(padder.update(data) + padder.finalize()) + encryptor.finalize()

    def _decrypt(self, data):
        decryptor = self._cipher.decryptor()
        unpadder = padding.PKCS7(128).unpadder()
        return unpadder.update(decryptor.update(data) + decryptor.finalize()) + unpadder.finalize()

    def _serve(self):
        while not self._stopping:
            try:
                packet, address = self.socket.recvfrom(4096)
            except OSError:
                return
            if self._stopping:
                return
            if len(packet) == 32:
                self._hello(address)
                continue
            data = packet[32:]
            if hashlib.md5(packet[:16] + self.token + data).digest() != packet[16:32]:
                self.rejected += 1
                self.clock.advance(DROP)
                continue
            plaintext = self._decrypt(data)
            self.plaintexts.append(plaintext)
            request = json.loads(plaintext.rstrip(b"\x00"))
            self.requests.append(request)
            for answer, corrupt in self.held:
                self._send(answer, address, corrupt)
            self.held = []
            replies = self.script.pop(0)(request) if self.script else [None]
            for body in replies:
                self._reply(request, body, address)

    def _hello(self, address):
        self.hellos += 1
        if self.drop_hellos:
            self.drop_hellos -= 1
            self.clock.advance(DROP)
            return
        self.socket.sendto(struct.pack(">HHIII", 0x2131, 32, 0, DEVICE, STAMP) + b"\xff" * 16, address)

    def _reply(self, request, body, address):
        body = dict(self._default(request) if body is None else body)
        self.clock.advance(body.pop("_advance", 0))
        hold = body.pop("_hold", False)
        corrupt = body.pop("_corrupt", False)
        if hold and not body:
            body = self._default(request)
        if not body:
            return
        answer = {"id": body.pop("_id", request["id"]), **body}
        if hold:
            self.held.append((answer, corrupt))
        else:
            self._send(answer, address, corrupt)

    def _send(self, answer, address, corrupt=False):
        data = self._encrypt(json.dumps(answer).encode())
        head = struct.pack(">HHIII", 0x2131, 32 + len(data), 0, DEVICE, STAMP + 1)
        checksum = hashlib.md5(head + self.token + data).digest()
        self.socket.sendto(head + (bytes(16) if corrupt else checksum) + data, address)

    def _default(self, request):
        method, params = request["method"], request["params"]
        if method == "get_properties":
            result = []
            for p in params:
                key = (p["siid"], p["piid"])
                item = {"did": p["did"], "siid": p["siid"], "piid": p["piid"]}
                result.append({**item, "code": 0, "value": self.props[key]} if key in self.props else {**item, "code": -4001})
            return {"result": result}
        if method == "set_properties":
            for p in params:
                self.props[(p["siid"], p["piid"])] = p["value"]
            return {"result": [{"did": p["did"], "siid": p["siid"], "piid": p["piid"], "code": 0} for p in params]}
        effect = self.effects.get((params["siid"], params["aiid"]))
        if effect and all(isinstance(i, dict) and set(i) == {"piid", "value"} for i in params.get("in", [])):
            effect(self.props)
        return {"result": {"code": 0, "out": []}}

    def sent(self, method=None):
        return [r for r in self.requests if method in (None, r["method"])]

    def asked(self):
        return {(p["siid"], p["piid"]) for r in self.sent("get_properties") for p in r["params"]}
