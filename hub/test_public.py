import json
import socket
import tempfile
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path
from unittest import mock

import bumper_fake
import ecovacs
import public
from bumper_fake import DEVICE, FakeBumper
from names import RoomNames
from phones import Phones

CONTRACT = Path(__file__).resolve().parent.parent / "contract" / "api" / "v1"


def fixture(name):
    return json.loads((CONTRACT / f"{name}.json").read_text())


def api(phones, fake, names):
    link = fake.link()
    robots = public.Robots(link, lambda device: ecovacs.Ecovacs(link, device, names, clock=lambda: 1766316000))
    return public.Api(phones, robots, names, "https://hub.example.test")


class ApiTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.phones = Phones(self.directory.name)
        _, self.token = self.phones.pair("Phone 1")
        self.bumper = FakeBumper()
        self.names = RoomNames(self.directory.name)
        self.underTest = api(self.phones, self.bumper, self.names)

    def tearDown(self):
        self.directory.cleanup()

    def get(self, path, token=None):
        return self.underTest.handle("GET", path, f"Bearer {self.token if token is None else token}")

    def send(self, method, path, body):
        return self.underTest.handle(method, path, f"Bearer {self.token}", json.dumps(body).encode())

    def test_given_a_paired_phone_when_it_asks_for_the_hub_then_matches_the_contract(self):
        self.assertEqual(self.get("/api/v1/hub"), (200, fixture("hub")))

    def test_given_a_paired_phone_when_it_lists_robots_then_matches_the_contract(self):
        self.assertEqual(self.get("/api/v1/robots"), (200, fixture("robots")))

    def test_given_a_robot_without_a_nick_when_listed_then_named_after_its_model(self):
        self.bumper.devices = [{"did": "did-2", "deviceName": "model-2", "status": 0}]

        robots = self.get("/api/v1/robots")[1]["robots"]

        self.assertEqual((robots[0]["name"], robots[0]["online"]), ("model-2", False))

    def test_given_a_robot_bumper_lists_later_when_asked_by_id_then_found_by_reading_the_list_again(self):
        self.get("/api/v1/robots")
        self.bumper.devices = [*self.bumper.devices, {**DEVICE, "did": "did-2"}]
        self.bumper.answers.update(bumper_fake.fixture("status_docked"))

        status, body = self.get("/api/v1/robots/did-2/status")

        self.assertEqual((status, body["activity"]), (200, "docked"))
        self.assertEqual(self.bumper.requests[-1][1]["toId"], "did-2")

    def test_given_bumpers_list_read_again_when_a_robot_stays_then_the_same_driver_with_the_new_details(self):
        robots = public.Robots(self.bumper.link(), lambda device: ecovacs.Ecovacs(self.bumper.link(), device, self.names))
        first = robots.list()[0]
        self.bumper.devices = [{**DEVICE, "status": 0}]

        again = robots.list()[0]

        self.assertIs(again, first)
        self.assertFalse(again.summary()["online"])

    def test_given_an_unknown_robot_when_asked_then_404_unknown_robot(self):
        self.assertEqual(
            self.get("/api/v1/robots/did-9/status"), (404, {"error": "unknown_robot", "detail": "did-9"})
        )

    def test_given_a_robot_route_when_asked_then_the_driver_answers(self):
        self.bumper.answers.update(bumper_fake.fixture("status_cleaning"))
        self.bumper.answers.update(bumper_fake.fixture("settings"))
        self.bumper.answers.update(bumper_fake.fixture("consumables"))
        self.bumper.answers.update(bumper_fake.fixture("schedules"))
        self.bumper.answers.update(bumper_fake.map_answers())
        self.bumper.answers.update({"clean_V2": {}, "playSound": {}, "setSpeed": {}, "resetLifeSpan": {}})
        for method, path, body, expected in (
            ("GET", "status", None, fixture("status")),
            ("POST", "clean", {"mode": "auto"}, fixture("status")),
            ("POST", "locate", None, fixture("status")),
            ("GET", "settings", None, fixture("settings")),
            ("PATCH", "settings", {"fan": "max"}, fixture("settings")),
            ("GET", "consumables", None, fixture("consumables")),
            ("POST", "consumables/filter/reset", None, fixture("consumables")),
            ("GET", "positions", None, fixture("positions")),
            ("GET", "zones", None, fixture("zones")),
            ("GET", "schedules", None, fixture("schedules")),
        ):
            with self.subTest(method=method, path=path):
                answer = self.underTest.handle(
                    method, f"/api/v1/robots/did-1/{path}", f"Bearer {self.token}", json.dumps(body).encode() if body else b""
                )
                self.assertEqual(answer, (200, expected))
        self.assertEqual(
            [(n, d) for n, d in zip(self.bumper.names(), self.bumper.sent()) if n in ("clean_V2", "playSound", "setSpeed", "resetLifeSpan")],
            [
                ("clean_V2", {"act": "start", "content": {"type": "auto"}}),
                ("playSound", {}),
                ("setSpeed", {"speed": 1}),
                ("resetLifeSpan", {"type": "heap"}),
            ],
        )

    def test_given_room_names_when_set_one_by_one_and_together_then_the_map_carries_them(self):
        self.bumper.answers.update(bumper_fake.map_answers())

        self.assertEqual(self.send("PUT", "/api/v1/robots/did-1/rooms/1", fixture("room_name_request")), (200, {"map": "mid-1", "names": {"1": "Room 1"}}))
        self.assertEqual(
            self.send("POST", "/api/v1/robots/did-1/room-names", {"map": "mid-1", "names": {"1": "Kept out", "2": "Room 2"}}),
            (200, fixture("room_names")),
        )
        self.assertEqual(self.send("POST", "/api/v1/robots/did-1/room-names", fixture("room_names_request")), (200, fixture("room_names")))
        self.assertEqual(self.get("/api/v1/robots/did-1/map"), (200, fixture("map")))

    def test_given_a_blank_name_when_put_then_the_room_has_no_name(self):
        self.send("PUT", "/api/v1/robots/did-1/rooms/1", fixture("room_name_request"))

        self.assertEqual(self.send("PUT", "/api/v1/robots/did-1/rooms/1", {"map": "mid-1", "name": " "}), (200, {"map": "mid-1", "names": {}}))

    def test_given_bad_bodies_when_sent_then_400(self):
        for method, path, body in (
            ("POST", "clean", b"not json"),
            ("POST", "clean", b"[]"),
            ("PUT", "rooms/1", b'{"name": "x"}'),
            ("PUT", "rooms/1", json.dumps({"map": "mid-1", "name": "x" * 65}).encode()),
            ("POST", "room-names", b'{"map": "mid-1", "names": []}'),
        ):
            with self.subTest(body=body):
                status, answer = self.underTest.handle(method, f"/api/v1/robots/did-1/{path}", f"Bearer {self.token}", body)
                self.assertEqual((status, answer["error"]), (400, "bad_request"))

    def test_given_no_map_when_the_map_is_asked_then_404_no_map(self):
        self.bumper.answers["getCachedMapInfo"] = {"info": []}

        self.assertEqual(self.get("/api/v1/robots/did-1/map")[0:2], (404, {"error": "no_map", "detail": "the robot hasn't built a map yet"}))

    def test_given_a_driver_bug_when_asked_then_500_logged(self):
        self.bumper.answers["getCleanInfo_V2"] = lambda data: 1 / 0

        with self.assertLogs("hub.public", "ERROR"):
            self.assertEqual(self.get("/api/v1/robots/did-1/status"), (500, {"error": "internal", "detail": None}))

    def test_given_no_token_or_an_unknown_one_when_any_path_is_asked_then_401_before_anything_else(self):
        for authorization in ("", "Bearer ", "Bearer nope", f"Basic {self.token}", self.token):
            for path in ("/api/v1/hub", "/api/v1/robots", "/lan/v1/phones", "/nothing"):
                with self.subTest(authorization=authorization, path=path):
                    self.assertEqual(self.underTest.handle("GET", path, authorization), (401, fixture("unauthorized")))

    def test_given_a_revoked_phone_when_it_asks_then_401(self):
        self.phones.revoke("all")

        self.assertEqual(self.get("/api/v1/hub")[0], 401)

    def test_given_bumper_fails_when_robots_are_listed_then_unreachable(self):
        self.bumper.post = mock.Mock(side_effect=ConnectionRefusedError("down"))

        with self.assertLogs("hub.public", "WARNING"):
            status, body = self.get("/api/v1/robots")

        self.assertEqual((status, body["error"]), (502, "unreachable"))

    def test_given_a_trace_when_asked_since_a_point_then_the_driver_reads_from_there(self):
        self.bumper.answers.update(bumper_fake.trace_answers([(10, 20, True), (15, 20, True), (40, 60, False)]))

        self.assertEqual(self.get("/api/v1/robots/did-1/trace?since=0"), (200, fixture("trace")))
        status, body = self.get("/api/v1/robots/did-1/trace?since=2&trace=trace-1")

        self.assertEqual((status, body["start"], body["points"]), (200, 2, [[400, 600, False]]))
        self.assertEqual([d["traceStart"] for d in self.bumper.sent("getMapTrace")], [0, 2])

    def test_given_a_trace_asked_without_since_then_from_the_start(self):
        self.bumper.answers.update(bumper_fake.trace_answers([(10, 20, True)]))

        self.assertEqual(self.get("/api/v1/robots/did-1/trace")[1]["start"], 0)

    def test_given_a_bad_since_when_a_trace_is_asked_then_400_and_bumper_is_not_asked(self):
        for query in ("since=-1", "since=x", "since=1.5", "since=1234567890", "since=%D9%A3", "a&b&c&d&e"):
            with self.subTest(query=query):
                status, body = self.get(f"/api/v1/robots/did-1/trace?{query}")

                self.assertEqual((status, body["error"]), (400, "bad_request"))
        self.assertEqual(self.bumper.sent("getMapTrace"), [])

    def test_given_a_query_on_another_route_when_asked_then_it_is_ignored(self):
        self.assertEqual(self.get("/api/v1/hub?x=1"), (200, fixture("hub")))

    def test_given_a_lan_path_when_asked_with_a_valid_token_then_unsupported(self):
        for path in ("/lan/v1/pair", "/lan/v1/phones", "/api/v1/robots/did-1/nothing", "/api/v1/robots/did-1/rooms/1/x"):
            with self.subTest(path=path):
                self.assertEqual(self.get(path), (404, {"error": "unsupported", "detail": None}))


class ServeTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        phones = Phones(self.directory.name)
        _, self.token = phones.pair("Phone 1")
        self.beats = []
        self.bumper = FakeBumper({"getCleanInfo_V2": {"state": "idle"}, "clean_V2": {}})
        self.server = public.serve(
            api(phones, self.bumper, RoomNames(self.directory.name)), 0, beat=lambda: self.beats.append(1)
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
            self.server = public.serve(api(Phones(self.directory.name), FakeBumper(), None), 0)
        started = time.monotonic()

        self.assertEqual(self.raw(b"", timeout=3), b"")
        self.assertLess(time.monotonic() - started, 3)

    def test_given_a_body_over_the_limit_when_sent_then_413_without_reading_it(self):
        status, body = self.request("/api/v1/hub", self.token, data=b"{}", headers={"Content-Length": str(public.BODY_LIMIT + 1)})

        self.assertEqual((status, body), (413, {"error": "too_large"}))

    def test_given_a_post_with_a_body_when_sent_then_the_body_reaches_the_driver(self):
        status, body = self.request(
            "/api/v1/robots/did-1/clean", self.token, data=json.dumps(fixture("clean_rooms_request")).encode()
        )

        self.assertEqual((status, body["activity"]), (200, "idle"))
        self.assertEqual(self.bumper.sent("clean_V2"), [{"act": "start", "content": {"type": "spotArea", "value": "6,1"}}])


if __name__ == "__main__":
    unittest.main()
