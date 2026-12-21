import json
import unittest

from watcher import STALE_SECONDS, Bumper, Health, Reports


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
