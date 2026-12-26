import json
import tempfile
import threading
import unittest
from pathlib import Path
from unittest import mock

import alerts
import ecovacs
import errors
import public
import push
from bumper_fake import FakeBumper, map_answers
from detector import Detector
from names import RoomNames
from phones import Phones
from test_detector import MemoryStore
from watcher import Runner

CONTRACT = Path(__file__).resolve().parent.parent / "contract"
STUCK_AT = 1766316000
ROBOT = ("did-1", "cls-1", "res-1")


def fixture(path):
    return json.loads((CONTRACT / path).read_text())


class StuckRobotTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        names = RoomNames(self.directory.name)
        link = FakeBumper(map_answers()).link()
        self.robots = public.Robots(link, lambda device: ecovacs.Ecovacs(link, device, names))
        self.alerts = alerts.Alerts(self.directory.name, lambda robot: self.robots.get(robot).positions(), clock=lambda: STUCK_AT, new_id=lambda: "alert-1")
        self.phones = Phones(self.directory.name)
        _, self.token = self.phones.pair("Phone 1")
        self.api = public.Api(self.phones, self.robots, names, "https://hub.example.test", self.alerts)
        self.sent = []

    def tearDown(self):
        self.directory.cleanup()

    def stuck(self):
        runner = Runner(Detector(MemoryStore(), lambda: STUCK_AT), threading.Lock(), self.alerts.sending(self.sent.append), None)
        runner.report("onCleanInfo_V2", ROBOT, {"state": "clean", "cleanState": {"cid": "1700000000", "motionState": "working"}})
        runner.report("onError", ROBOT, {"code": [105]})
        runner.drain()

    def test_given_a_stuck_robot_when_its_error_is_pushed_then_the_push_carries_only_the_alert_id(self):
        self.stuck()

        self.assertEqual(self.sent, [fixture("push/error_alert.json")])

    def test_given_a_stuck_robot_when_the_phone_reads_the_alert_then_gets_where_it_was(self):
        self.stuck()

        answer = self.api.handle("GET", "/api/v1/alerts/alert-1", f"Bearer {self.token}")

        self.assertEqual(answer, (200, fixture("api/v1/alert.json")))

    def test_given_no_token_when_an_alert_is_read_then_unauthorized(self):
        self.stuck()

        self.assertEqual(self.api.handle("GET", "/api/v1/alerts/alert-1", "")[0], 401)

    def test_given_an_unknown_id_when_read_then_not_found(self):
        status, body = self.api.handle("GET", "/api/v1/alerts/alert-9", f"Bearer {self.token}")

        self.assertEqual((status, body["error"]), (404, "unknown_alert"))


class AlertsTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.now = [STUCK_AT]
        self.ids = iter(f"a-{i}" for i in range(1000))
        self.where = lambda robot: {"map": "mid-1", "robot_mm": [10, 20], "dock_mm": [0, 0]}
        self.underTest = alerts.Alerts(self.directory.name, lambda robot: self.where(robot), clock=lambda: self.now[0], new_id=lambda: next(self.ids))
        self.sent = []
        self.send = self.underTest.sending(self.sent.append)

    def tearDown(self):
        self.directory.cleanup()

    def test_given_each_push_that_needs_the_owner_when_sent_then_it_gets_an_alert(self):
        for message in (
            push.error("did-1", "j", 105, STUCK_AT),
            push.low_battery("did-1", "j", 105, 14, STUCK_AT),
            push.not_resumed("did-1", "j", 105, STUCK_AT),
            push.gave_up("did-1", "j", 105, 2, STUCK_AT),
        ):
            with self.subTest(kind=message["message"]["data"]["type"]):
                self.send(message)

                alert = self.sent[-1]["message"]["data"]["alert"]
                self.assertEqual(self.underTest.get(alert)["robot_mm"], [10, 20])

    def test_given_news_the_owner_needs_not_act_on_when_sent_then_it_stays_plain(self):
        for message in (
            push.finished("did-1", "j", 42, 2460, STUCK_AT),
            push.resumed("did-1", "j", 105, 1, 2, STUCK_AT),
            push.docking("did-1", "j", 102, 1, 2, STUCK_AT),
        ):
            with self.subTest(kind=message["message"]["data"]["type"]):
                self.send(message)

                self.assertEqual(self.sent[-1], message)

    def test_given_the_position_unread_when_an_error_is_sent_then_it_still_goes_out_with_an_empty_snapshot(self):
        def unread(robot):
            raise errors.unreachable("Bumper is down")

        self.where = unread

        self.send(push.error("did-1", "j", 105, STUCK_AT))

        alert = self.underTest.get(self.sent[-1]["message"]["data"]["alert"])
        self.assertEqual((alert["map"], alert["robot_mm"], alert["dock_mm"]), (None, None, None))

    def test_given_a_robot_without_a_position_when_its_error_is_sent_then_the_alert_has_none(self):
        self.where = lambda robot: {"map": "roidmi-map", "robot_mm": None, "dock_mm": [5, 5]}

        self.send(push.error("roidmi", "j", 105, STUCK_AT))

        alert = self.underTest.get(self.sent[-1]["message"]["data"]["alert"])
        self.assertEqual((alert["robot"], alert["robot_mm"], alert["dock_mm"]), ("roidmi", None, [5, 5]))

    def test_given_more_alerts_than_kept_when_sent_then_the_oldest_go(self):
        for _ in range(alerts.KEPT + 1):
            self.send(push.error("did-1", "j", 105, STUCK_AT))

        with self.assertRaises(errors.ApiError):
            self.underTest.get("a-0")
        self.assertEqual(self.underTest.get(f"a-{alerts.KEPT}")["id"], f"a-{alerts.KEPT}")

    def test_given_an_alert_older_than_a_week_when_another_is_sent_then_it_goes(self):
        self.send(push.error("did-1", "j", 105, STUCK_AT))
        self.now[0] += alerts.MAX_AGE + 1

        self.send(push.error("did-1", "j", 105, self.now[0]))

        with self.assertRaises(errors.ApiError):
            self.underTest.get("a-0")

    def test_given_an_unreadable_file_when_an_alert_is_sent_then_a_new_list_starts(self):
        Path(self.directory.name, "alerts.json").write_text("not json")

        self.send(push.error("did-1", "j", 105, STUCK_AT))

        self.assertEqual(self.underTest.get("a-0")["code"], 105)

    def test_given_a_state_folder_it_cannot_write_when_an_error_is_sent_then_the_plain_push_still_goes_out(self):
        message = push.error("did-1", "j", 105, STUCK_AT)

        with mock.patch.object(alerts, "_write_atomically", side_effect=PermissionError("read-only")):
            self.send(message)

        self.assertEqual(self.sent, [message])

    def test_given_kept_alerts_with_a_bad_time_when_an_error_is_sent_then_they_go_and_the_alert_is_kept(self):
        stored = [{"id": "bad", "at": "soon"}, {"id": "none", "at": None}, {"id": "flag", "at": True}, {"id": "old", "at": STUCK_AT - 60}]
        Path(self.directory.name, "alerts.json").write_text(json.dumps(stored))

        self.send(push.error("did-1", "j", 105, STUCK_AT))

        kept = json.loads(Path(self.directory.name, "alerts.json").read_text())
        self.assertEqual([a["id"] for a in kept], ["old", "a-0"])
        self.assertEqual(self.sent[-1]["message"]["data"]["alert"], "a-0")

    def test_given_a_position_read_slower_than_the_limit_when_an_error_is_sent_then_it_goes_out_with_an_empty_snapshot(self):
        released = threading.Event()
        self.addCleanup(released.set)
        self.where = lambda robot: released.wait(10) and {"map": "mid-1", "robot_mm": [10, 20], "dock_mm": [0, 0]}
        underTest = alerts.Alerts(self.directory.name, lambda robot: self.where(robot), clock=lambda: self.now[0], new_id=lambda: "slow", limit=0.05)

        underTest.sending(self.sent.append)(push.error("did-1", "j", 105, STUCK_AT))

        self.assertFalse(released.is_set())
        alert = underTest.get(self.sent[-1]["message"]["data"]["alert"])
        self.assertEqual((alert["map"], alert["robot_mm"], alert["dock_mm"]), (None, None, None))


class BumperHangTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.recovered = threading.Event()
        self.addCleanup(self.recovered.set)
        self.started = []
        self.finished = threading.Semaphore(0)
        self.underTest = alerts.Alerts(self.directory.name, self.where, limit=0.1)
        self.sent = []
        self.send = self.underTest.sending(self.sent.append)

    def tearDown(self):
        self.directory.cleanup()

    def where(self, robot):
        self.started.append(robot)
        self.recovered.wait(10)
        self.finished.release()
        return {"map": "mid-1", "robot_mm": [10, 20], "dock_mm": [0, 0]}

    def snapshot(self):
        return self.underTest.get(self.sent[-1]["message"]["data"]["alert"])["robot_mm"]

    def test_given_bumper_hanging_when_alerts_time_out_then_only_the_readers_run_and_the_next_alert_after_recovery_has_a_position(self):
        for job in range(5):
            self.send(push.error("did-1", str(job), 105, STUCK_AT))
            self.assertIsNone(self.snapshot())

        self.recovered.set()
        for _ in range(alerts.READERS):
            self.assertTrue(self.finished.acquire(timeout=5))
        self.send(push.error("did-1", "after", 105, STUCK_AT))

        self.assertEqual(self.snapshot(), [10, 20])
        self.assertEqual(len(self.started), alerts.READERS + 1)


if __name__ == "__main__":
    unittest.main()
