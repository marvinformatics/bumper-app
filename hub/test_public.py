import json
import socket
import tempfile
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest import mock

import public
from phones import Phones

CONTRACT = Path(__file__).resolve().parent.parent / "contract" / "api" / "v1"


def fixture(name):
    return json.loads((CONTRACT / f"{name}.json").read_text())


class FakeBumper:
    def __init__(self):
        self.answer = [{"did": "did-1", "class": "cls-1", "nick": "Robot 1", "deviceName": "model-1", "status": 1}]

    def devices(self):
        if isinstance(self.answer, Exception):
            raise self.answer
        return self.answer


class ApiTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.phones = Phones(self.directory.name)
        _, self.token = self.phones.pair("Phone 1")
        self.bumper = FakeBumper()
        self.underTest = public.Api(self.phones, self.bumper, "https://hub.example.test")

    def tearDown(self):
        self.directory.cleanup()

    def get(self, path, token=None):
        return self.underTest.handle("GET", path, f"Bearer {self.token if token is None else token}")

    def test_given_a_paired_phone_when_it_asks_for_the_hub_then_matches_the_contract(self):
        self.assertEqual(self.get("/api/v1/hub"), (200, fixture("hub")))

    def test_given_a_paired_phone_when_it_lists_robots_then_matches_the_contract(self):
        self.assertEqual(self.get("/api/v1/robots"), (200, fixture("robots")))

    def test_given_a_robot_without_a_nick_when_listed_then_named_after_its_model(self):
        self.bumper.answer = [{"did": "did-2", "deviceName": "model-2", "status": 0}]

        robots = self.get("/api/v1/robots")[1]["robots"]

        self.assertEqual((robots[0]["name"], robots[0]["online"]), ("model-2", False))

    def test_given_no_token_or_an_unknown_one_when_any_path_is_asked_then_401_before_anything_else(self):
        for authorization in ("", "Bearer ", "Bearer nope", f"Basic {self.token}", self.token):
            for path in ("/api/v1/hub", "/api/v1/robots", "/lan/v1/phones", "/nothing"):
                with self.subTest(authorization=authorization, path=path):
                    self.assertEqual(self.underTest.handle("GET", path, authorization), (401, fixture("unauthorized")))

    def test_given_a_revoked_phone_when_it_asks_then_401(self):
        self.phones.revoke("all")

        self.assertEqual(self.get("/api/v1/hub")[0], 401)

    def test_given_bumper_fails_when_robots_are_listed_then_unreachable(self):
        self.bumper.answer = RuntimeError("down")

        with self.assertLogs("hub.public", "WARNING"):
            status, body = self.get("/api/v1/robots")

        self.assertEqual((status, body["error"]), (502, "unreachable"))

    def test_given_a_lan_path_when_asked_with_a_valid_token_then_unsupported(self):
        for path in ("/lan/v1/pair", "/lan/v1/phones"):
            with self.subTest(path=path):
                self.assertEqual(self.get(path), (404, {"error": "unsupported"}))


class ServeTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        phones = Phones(self.directory.name)
        _, self.token = phones.pair("Phone 1")
        self.beats = []
        self.server = public.serve(
            public.Api(phones, FakeBumper(), "https://hub.example.test"), 0, beat=lambda: self.beats.append(1)
        )
        self.base = f"http://127.0.0.1:{self.server.server_address[1]}"

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.directory.cleanup()

    def request(self, path, token, data=None, headers=None):
        request = urllib.request.Request(self.base + path, data=data, headers={"Authorization": f"Bearer {token}", **(headers or {})})
        try:
            with urllib.request.urlopen(request, timeout=5) as response:
                return response.status, json.loads(response.read())
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read())

    def test_given_the_listener_when_a_paired_phone_asks_then_answers_json(self):
        self.assertEqual(self.request("/api/v1/hub", self.token), (200, fixture("hub")))
        self.assertTrue(self.beats)

    def test_given_the_listener_when_an_unknown_token_asks_then_401(self):
        self.assertEqual(self.request("/api/v1/hub", "nope"), (401, fixture("unauthorized")))

    def raw(self, data, timeout=5):
        with socket.create_connection(("127.0.0.1", self.server.server_address[1]), timeout=timeout) as connection:
            connection.sendall(data)
            answer = b""
            while chunk := connection.recv(4096):
                answer += chunk
            return answer

    def test_given_a_negative_or_malformed_length_when_sent_then_400(self):
        for length in ("-1", "abc", "1e3"):
            with self.subTest(length=length):
                answer = self.raw(f"GET /api/v1/hub HTTP/1.0\r\nContent-Length: {length}\r\n\r\n".encode())
                self.assertTrue(answer.startswith(b"HTTP/1.0 400 "), answer[:40])

    def test_given_a_client_that_sends_nothing_when_the_timeout_passes_then_it_is_closed(self):
        self.server.shutdown()
        self.server.server_close()
        with mock.patch.object(public, "REQUEST_SECONDS", 0.5):
            self.server = public.serve(public.Api(Phones(self.directory.name), FakeBumper(), "x"), 0)
        started = time.monotonic()

        self.assertEqual(self.raw(b"", timeout=3), b"")
        self.assertLess(time.monotonic() - started, 3)

    def test_given_a_body_over_the_limit_when_sent_then_413_without_reading_it(self):
        status, body = self.request("/api/v1/hub", self.token, data=b"{}", headers={"Content-Length": str(public.BODY_LIMIT + 1)})

        self.assertEqual((status, body), (413, {"error": "too_large"}))


if __name__ == "__main__":
    unittest.main()
