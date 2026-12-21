import json
import threading
import unittest

from detector import RESUME_DELAY, Detector
from test_detector import MemoryStore
from watcher import STALE_SECONDS, Bumper, Health, Reports, Runner


class BumperTest(unittest.TestCase):
    def setUp(self):
        self.posts = []
        self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok"}}}
        self.underTest = Bumper("http://bumper.test/", post=self.post)

    def post(self, url, body):
        self.posts.append((url, body))
        return self.answer

    def test_given_a_robot_when_resumed_then_sends_clean_resume_to_it(self):
        self.underTest.resume(["did-1", "cls-1", "res-1"])

        self.assertEqual(len(self.posts), 1)
        url, body = self.posts[0]
        self.assertEqual(url, "http://bumper.test/api/iot/devmanager.do")
        self.assertEqual(body["cmdName"], "clean_V2")
        self.assertEqual(body["payload"]["body"]["data"], {"act": "resume"})
        self.assertEqual((body["toId"], body["toType"], body["toRes"]), ("did-1", "cls-1", "res-1"))

    def test_given_the_robot_refuses_when_resumed_then_raises(self):
        self.answer = {"ret": "ok", "resp": {"body": {"code": 3, "msg": "busy"}}}

        with self.assertRaises(RuntimeError):
            self.underTest.resume(["did-1", "cls-1", "res-1"])

    def test_given_bumper_fails_when_resumed_then_raises(self):
        self.answer = {"ret": "fail", "debug": "timeout"}

        with self.assertRaises(RuntimeError):
            self.underTest.resume(["did-1", "cls-1", "res-1"])

    def test_given_a_robot_when_its_clean_state_is_read_then_gives_the_answers_data(self):
        state = {"trigger": "app", "state": "clean", "cleanState": {"cid": "7", "motionState": "pause"}}
        self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": state}}}

        self.assertEqual(self.underTest.clean_info(["did-1", "cls-1", "res-1"]), state)
        self.assertEqual(self.posts[0][1]["cmdName"], "getCleanInfo_V2")

    def test_given_a_robot_when_its_battery_is_read_then_gives_the_level(self):
        self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": {"value": 64, "isLow": 0}}}}

        self.assertEqual(self.underTest.battery(["did-1", "cls-1", "res-1"]), 64)
        self.assertEqual(self.posts[0][1]["cmdName"], "getBattery")

    def test_given_a_battery_answer_without_a_level_when_read_then_raises(self):
        self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": {}}}}

        with self.assertRaises(RuntimeError):
            self.underTest.battery(["did-1", "cls-1", "res-1"])


class LockCheckingRobot:
    def __init__(self, lock):
        self.lock = lock
        self.calls = []

    def _call(self, name):
        self.calls.append((name, self.lock.locked()))

    def clean_info(self, robot):
        self._call("clean_info")
        return {"state": "clean", "cleanState": {"cid": "job-1", "motionState": "pause"}}

    def battery(self, robot):
        self._call("battery")
        return 80

    def resume(self, robot):
        self._call("resume")


class RunnerTest(unittest.TestCase):
    def test_given_a_stuck_job_when_resumed_then_no_push_or_robot_call_holds_the_lock(self):
        now = [0.0]
        lock = threading.Lock()
        robot = LockCheckingRobot(lock)
        sent = []
        underTest = Runner(
            Detector(MemoryStore(), lambda: now[0]), lock, lambda m: sent.append(lock.locked()), robot
        )
        clean = {"state": "clean", "cleanState": {"cid": "job-1", "motionState": "working"}}

        underTest.report("onCleanInfo_V2", ("d", "c", "r"), clean)
        underTest.report("onError", ("d", "c", "r"), {"code": [105]})
        underTest.drain()
        now[0] += RESUME_DELAY
        underTest.tick()
        underTest.drain()

        self.assertEqual([name for name, _ in robot.calls], ["clean_info", "battery", "resume"])
        self.assertEqual({held for _, held in robot.calls}, {False})
        self.assertEqual(sent, [False, False])


class ReportsTest(unittest.TestCase):
    def test_given_a_robot_report_when_parsed_then_gives_the_event_robot_and_data(self):
        payload = json.dumps({"header": {"ts": "1"}, "body": {"data": {"cid": "7", "stop": 1}}})

        underTest = Reports.parse("iot/atr/reportStats/did-1/cls-1/res-1/j", payload.encode())

        self.assertEqual(underTest, ("reportStats", ("did-1", "cls-1", "res-1"), {"cid": "7", "stop": 1}))

    def test_given_a_report_without_data_when_parsed_then_the_data_is_empty(self):
        underTest = Reports.parse("iot/atr/onBattery/did-1/cls-1/res-1/j", b"{}")

        self.assertEqual(underTest, ("onBattery", ("did-1", "cls-1", "res-1"), {}))

    def test_given_another_topic_when_parsed_then_ignored(self):
        self.assertIsNone(Reports.parse("iot/p2p/getBattery/a/b/c/d/e/f/j", b"{}"))

    def test_given_a_payload_that_is_not_json_when_parsed_then_ignored(self):
        self.assertIsNone(Reports.parse("iot/atr/onBattery/did-1/cls-1/res-1/j", b"<xml/>"))


class HealthTest(unittest.TestCase):
    def setUp(self):
        self.now = 0.0
        self.underTest = Health(clock=lambda: self.now)

    def test_given_a_fresh_start_when_not_connected_within_a_minute_then_unhealthy(self):
        self.now = STALE_SECONDS - 1
        self.assertTrue(self.underTest.ok())
        self.now = STALE_SECONDS
        self.assertFalse(self.underTest.ok())

    def test_given_a_lost_connection_when_a_minute_passes_then_unhealthy_until_reconnected(self):
        self.underTest.connected()
        self.now = 500
        self.underTest.disconnected()
        self.now = 500 + STALE_SECONDS
        self.assertFalse(self.underTest.ok())

        self.underTest.connected()
        self.assertTrue(self.underTest.ok())


if __name__ == "__main__":
    unittest.main()
