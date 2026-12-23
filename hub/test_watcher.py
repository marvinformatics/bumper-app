import json
import threading
import time
import unittest
import urllib.error
import urllib.request
from unittest import mock

import watcher
from detector import RESUME_DELAY, Detector, Push
from test_detector import MemoryStore, rest_clean_info
from watcher import STALE_SECONDS, Bumper, Health, Refused, Reports, Runner, check_in_background, listen, serve_health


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

    def test_given_a_robot_when_sent_home_then_sends_charge_go_to_it(self):
        self.underTest.go_charge(["did-1", "cls-1", "res-1"])

        body = self.posts[0][1]
        self.assertEqual(body["cmdName"], "charge")
        self.assertEqual(body["payload"]["body"]["data"], {"act": "go"})

    def test_given_the_hosts_time_zone_when_a_command_is_sent_then_its_offset_is_in_minutes(self):
        for offset in (-10800, 0, 19800):
            with self.subTest(offset=offset):
                local = time.struct_time((2026, 12, 21, 8, 0, 0, 0, 355, 0), {"tm_gmtoff": offset})
                with mock.patch("watcher.time.localtime", return_value=local):
                    self.underTest.resume(["did-1", "cls-1", "res-1"])

                self.assertEqual(self.posts[-1][1]["payload"]["header"]["tzm"], offset // 60)

    def test_given_the_robot_refuses_when_resumed_then_raises(self):
        self.answer = {"ret": "ok", "resp": {"body": {"code": 3, "msg": "busy"}}}

        with self.assertRaises(RuntimeError):
            self.underTest.resume(["did-1", "cls-1", "res-1"])

    def test_given_bumper_fails_when_resumed_then_raises(self):
        self.answer = {"ret": "fail", "debug": "timeout"}

        with self.assertRaises(RuntimeError):
            self.underTest.resume(["did-1", "cls-1", "res-1"])

    def test_given_a_robot_when_its_clean_state_is_read_then_gives_the_answers_data(self):
        state = rest_clean_info(job="7")
        self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": state}}}

        self.assertEqual(self.underTest.clean_info(["did-1", "cls-1", "res-1"]), state)
        self.assertEqual(self.posts[0][1]["cmdName"], "getCleanInfo_V2")

    def test_given_a_robot_when_its_battery_is_read_then_gives_the_level(self):
        self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": {"value": 64, "isLow": 0}}}}

        self.assertEqual(self.underTest.battery(["did-1", "cls-1", "res-1"]), 64)
        self.assertEqual(self.posts[0][1]["cmdName"], "getBattery")

    def test_given_a_robot_when_its_charge_state_is_read_then_gives_whether_it_charges(self):
        for value, charging in ((1, True), (0, False), (True, True), (False, False), ("1", True), (" 0", False)):
            with self.subTest(value=value):
                data = {"isCharging": value, "mode": "slot"}
                self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": data}}}

                self.assertIs(self.underTest.charging(["did-1", "cls-1", "res-1"]), charging)
                self.assertEqual(self.posts[-1][1]["cmdName"], "getChargeState")

    def test_given_a_charge_state_without_an_integer_is_charging_when_read_then_not_charging_and_logged(self):
        for data in ({"mode": "slot"}, {"isCharging": None}, {"isCharging": "yes"}, {"isCharging": 1.0}, None):
            with self.subTest(data=data):
                self.answer = {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": data}}}

                with self.assertLogs("watcher", "WARNING") as logs:
                    self.assertIs(self.underTest.charging(["did-1", "cls-1", "res-1"]), False)
                self.assertEqual(len(logs.records), 1)

    def test_given_the_robot_refuses_the_charge_state_when_read_then_not_charging_and_logged(self):
        self.answer = {"ret": "ok", "resp": {"body": {"code": 4202, "msg": "refused"}}}

        with self.assertLogs("watcher", "WARNING") as logs:
            self.assertIs(self.underTest.charging(["did-1", "cls-1", "res-1"]), False)
        self.assertEqual(len(logs.records), 1)

    def test_given_bumper_timed_out_waiting_for_the_robot_when_the_charge_state_is_read_then_raises(self):
        self.answer = {"ret": "fail", "debug": "wait for response timed out"}

        with self.assertRaises(RuntimeError) as raised:
            self.underTest.charging(["did-1", "cls-1", "res-1"])

        self.assertNotIsInstance(raised.exception, Refused)
        self.assertIn("wait for response timed out", str(raised.exception))

    def test_given_bumper_unreachable_when_the_charge_state_is_read_then_raises(self):
        def unreachable(url, body):
            raise OSError("connection refused")

        with self.assertRaises(OSError):
            Bumper("http://bumper.test/", post=unreachable).charging(["did-1", "cls-1", "res-1"])

    def test_given_bumper_with_two_robots_when_checked_at_start_then_logs_that_it_answers(self):
        self.answer = {"code": 0, "devices": [{"did": "did-1"}, {"did": "did-2"}]}

        with self.assertLogs("watcher", "INFO") as logs:
            self.underTest.check()

        self.assertEqual(self.posts[0][0], "http://bumper.test/api/appsvr/app.do")
        self.assertEqual(self.posts[0][1], {"todo": "GetGlobalDeviceList"})
        self.assertEqual([r.levelname for r in logs.records], ["INFO"])
        self.assertIn("2 robots", logs.output[0])

    def test_given_bumper_unreachable_when_checked_at_start_then_one_warning_and_no_raise(self):
        def unreachable(url, body):
            raise OSError("connection refused")

        with self.assertLogs("watcher", "INFO") as logs:
            Bumper("http://bumper.test/", post=unreachable).check()

        self.assertEqual([r.levelname for r in logs.records], ["WARNING"])
        self.assertIn("connection refused", logs.output[0])

    def test_given_an_answer_without_devices_when_checked_at_start_then_one_warning(self):
        self.answer = {"ret": "fail", "debug": "unsupported"}

        with self.assertLogs("watcher", "INFO") as logs:
            self.underTest.check()

        self.assertEqual([r.levelname for r in logs.records], ["WARNING"])
        self.assertIn("device list without devices: None", logs.output[0])

    def test_given_a_check_that_hangs_when_started_in_the_background_then_it_returns_at_once(self):
        answer = threading.Event()
        caller = threading.current_thread()

        def hanging(url, body):
            if threading.current_thread() is not caller:
                answer.wait()
            return {"devices": []}

        with self.assertLogs("watcher", "INFO") as logs:
            thread = check_in_background(Bumper("http://bumper.test/", post=hanging))
            self.assertTrue(thread.is_alive())
            self.assertTrue(thread.daemon)
            answer.set()
            thread.join()

        self.assertIn("0 robots", logs.output[0])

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
        return rest_clean_info(job="job-1")

    def battery(self, robot):
        self._call("battery")
        return 80

    def charging(self, robot):
        self._call("charging")
        return False

    def resume(self, robot):
        self._call("resume")


class FailingReads:
    """A Bumper whose clean-state read fails until `working`."""

    def __init__(self):
        self.working = False
        self.calls = []

    def clean_info(self, robot):
        self.calls.append("clean_info")
        if not self.working:
            raise OSError("unreachable")
        return rest_clean_info(job="job-1")

    def battery(self, robot):
        self.calls.append("battery")
        return 80

    def charging(self, robot):
        self.calls.append("charging")
        return False

    def resume(self, robot):
        self.calls.append("resume")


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

        self.assertEqual([name for name, _ in robot.calls], ["clean_info", "battery", "charging", "resume"])
        self.assertEqual({held for _, held in robot.calls}, {False})
        self.assertEqual(sent, [False, False])

    def checking_runner(self, bumper):
        now = [0.0]
        underTest = Runner(Detector(MemoryStore(), lambda: now[0]), threading.Lock(), lambda m: None, bumper)
        underTest.report("onCleanInfo_V2", ("d", "c", "r"), {"state": "clean", "cleanState": {"cid": "job-1"}})
        underTest.report("onError", ("d", "c", "r"), {"code": [105]})
        now[0] += RESUME_DELAY
        return underTest, now

    def test_given_the_clean_state_unread_when_checked_then_the_battery_is_not_read(self):
        bumper = FailingReads()
        underTest, _ = self.checking_runner(bumper)

        underTest.tick()
        underTest.drain()

        self.assertEqual(bumper.calls, ["clean_info"])

    def test_given_a_read_failing_again_and_again_when_logged_then_one_traceback_then_one_line_each(self):
        bumper = FailingReads()
        underTest, now = self.checking_runner(bumper)

        with self.assertLogs("watcher", "WARNING") as logs:
            for _ in range(3):
                underTest.tick()
                underTest.drain()
                now[0] += 5

        self.assertEqual(len(logs.records), 3)
        self.assertEqual([r.exc_info is not None for r in logs.records], [True, False, False])

    def test_given_a_read_that_worked_again_when_it_fails_later_then_the_traceback_is_logged_again(self):
        bumper = FailingReads()
        underTest, now = self.checking_runner(bumper)
        underTest.tick()
        underTest.drain()
        bumper.working = True
        now[0] += 5
        underTest.tick()
        underTest.drain()
        bumper.working = False

        with self.assertLogs("watcher", "WARNING") as logs:
            underTest._read(bumper.clean_info, ("d", "c", "r"))

        self.assertIsNotNone(logs.records[0].exc_info)

    def test_given_a_job_stuck_on_its_way_home_when_retried_then_the_robot_is_sent_home(self):
        class HomingRobot(FailingReads):
            def clean_info(self, robot):
                self.calls.append("clean_info")
                return rest_clean_info("goCharging", "job-1")

            def go_charge(self, robot):
                self.calls.append("go_charge")

        bumper = HomingRobot()
        now = [0.0]
        underTest = Runner(Detector(MemoryStore(), lambda: now[0]), threading.Lock(), lambda m: None, bumper)
        underTest.report("onCleanInfo_V2", ("d", "c", "r"), {"state": "goCharging", "cleanState": {"cid": "job-1"}})
        underTest.report("onError", ("d", "c", "r"), {"code": [102]})
        now[0] += RESUME_DELAY
        underTest.tick()
        underTest.drain()

        self.assertEqual(bumper.calls, ["clean_info", "battery", "charging", "go_charge"])

    def test_given_a_failed_battery_read_when_checked_then_the_charge_state_is_not_read(self):
        class NoBattery(FailingReads):
            def battery(self, robot):
                self.calls.append("battery")
                raise OSError("unreachable")

        bumper = NoBattery()
        bumper.working = True
        now = [0.0]
        underTest = Runner(Detector(MemoryStore(), lambda: now[0]), threading.Lock(), lambda m: None, bumper)
        underTest.report("onCleanInfo_V2", ("d", "c", "r"), {"state": "clean", "cleanState": {"cid": "job-1"}})
        underTest.report("onError", ("d", "c", "r"), {"code": [102]})
        now[0] += RESUME_DELAY
        with self.assertLogs("watcher", "ERROR"):
            underTest.tick()
            underTest.drain()

        self.assertEqual(bumper.calls, ["clean_info", "battery"])

    def test_given_a_charge_state_without_is_charging_when_checked_then_the_stuck_job_is_resumed(self):
        sent = []

        def post(url, body):
            sent.append(body["cmdName"])
            data = {
                "getCleanInfo_V2": rest_clean_info(job="job-1"),
                "getBattery": {"value": 80},
                "getChargeState": {"isCharging": None},
            }.get(body["cmdName"])
            return {"ret": "ok", "resp": {"body": {"code": 0, "msg": "ok", "data": data}}}

        now = [0.0]
        pushes = []
        bumper = Bumper("http://bumper.test/", post=post)
        underTest = Runner(Detector(MemoryStore(), lambda: now[0]), threading.Lock(), pushes.append, bumper)
        underTest.report("onCleanInfo_V2", ("d", "c", "r"), {"state": "clean", "cleanState": {"cid": "job-1"}})
        underTest.report("onError", ("d", "c", "r"), {"code": [102]})
        now[0] += RESUME_DELAY
        with self.assertLogs("watcher", "WARNING"):
            underTest.tick()
            underTest.drain()

        self.assertEqual(sent, ["getCleanInfo_V2", "getBattery", "getChargeState", "clean_V2"])
        self.assertEqual([p["message"]["data"]["type"] for p in pushes], ["error", "resumed"])

    def test_given_queued_actions_when_a_worker_runs_them_then_waiting_for_idle_returns_true(self):
        underTest = Runner(Detector(MemoryStore(), lambda: 0.0), threading.Lock(), lambda m: None, None)
        underTest.submit([Push({"message": {"data": {"type": "error"}}})] * 3)
        threading.Thread(target=underTest.work_forever, daemon=True).start()

        self.assertTrue(underTest.wait_idle(5))

    def test_given_a_worker_with_nothing_to_do_when_started_then_it_beats(self):
        beats = threading.Event()
        underTest = Runner(
            Detector(MemoryStore(), lambda: 0.0), threading.Lock(), lambda m: None, None, beat=beats.set
        )

        threading.Thread(target=underTest.work_forever, daemon=True).start()

        self.assertTrue(beats.wait(5))

    def test_given_queued_actions_and_no_worker_when_waiting_for_idle_then_gives_up_after_the_timeout(self):
        underTest = Runner(Detector(MemoryStore(), lambda: 0.0), threading.Lock(), lambda m: None, None)
        underTest.submit([Push({"message": {"data": {"type": "error"}}})])

        self.assertFalse(underTest.wait_idle(0.05))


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

    def test_given_a_fresh_start_when_not_connected_within_a_minute_then_the_broker_reads_down_but_alive(self):
        self.now = STALE_SECONDS - 1
        self.assertEqual(self.underTest.status(), {"alive": True, "broker": "connecting"})
        self.now = STALE_SECONDS
        self.assertEqual(self.underTest.status(), {"alive": True, "broker": "down"})

    def test_given_a_lost_connection_when_a_minute_passes_then_down_until_reconnected_and_alive_throughout(self):
        self.underTest.connected()
        self.now = 500
        self.underTest.disconnected()
        self.now = 500 + STALE_SECONDS
        self.assertEqual(self.underTest.status(), {"alive": True, "broker": "down"})

        self.underTest.connected()
        self.assertEqual(self.underTest.status(), {"alive": True, "broker": "connected"})

    def test_given_a_broker_refusing_every_try_for_an_hour_when_checked_then_still_alive(self):
        for at in range(0, 3600, 20):
            self.now = at
            self.underTest.beat("mqtt", 60)
            self.underTest.disconnected()

        self.assertTrue(self.underTest.ok())
        self.assertEqual(self.underTest.status()["broker"], "down")

    def test_given_a_lost_connection_and_refused_retries_when_a_minute_passes_then_down_from_the_loss(self):
        self.underTest.connected()
        self.now = 500
        self.underTest.disconnected()
        self.now = 530
        self.underTest.disconnected()

        self.now = 500 + STALE_SECONDS

        self.assertEqual(self.underTest.status()["broker"], "down")

    def test_given_no_broker_to_follow_when_checked_then_the_status_names_none(self):
        self.assertEqual(Health(clock=lambda: 1e6, follows_broker=False).status(), {"alive": True})

    def test_given_a_thread_that_stopped_beating_when_its_limit_passes_then_unhealthy(self):
        self.underTest.connected()
        self.underTest.beat("worker", 180)
        self.underTest.beat("tick", 60)
        self.now = 59
        self.underTest.beat("worker", 180)
        self.assertTrue(self.underTest.ok())

        self.now = 60

        self.assertFalse(self.underTest.ok())


class ServeHealthTest(unittest.TestCase):
    def setUp(self):
        self.now = 0.0
        self.health = Health(clock=lambda: self.now)
        self.server = serve_health(self.health, 0)

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()

    def get(self, path="/healthz"):
        try:
            with urllib.request.urlopen(f"http://127.0.0.1:{self.server.server_address[1]}{path}", timeout=5) as response:
                return response.status, json.loads(response.read())
        except urllib.error.HTTPError as e:
            body = e.read()
            return e.code, json.loads(body) if body else None

    def test_given_the_broker_down_for_long_when_probed_then_200_with_the_broker_in_the_body(self):
        self.health.beat("mqtt", 60)
        self.now = 50
        self.health.beat("mqtt", 60)
        self.now = 100

        self.assertEqual(self.get(), (200, {"alive": True, "broker": "down"}))

    def test_given_the_mqtt_thread_stopped_beating_when_probed_then_503(self):
        self.health.connected()
        self.health.beat("mqtt", 60)
        self.now = 60

        self.assertEqual(self.get(), (503, {"alive": False, "broker": "connected"}))

    def test_given_another_path_when_probed_then_404(self):
        self.assertEqual(self.get("/"), (404, None))


class ScriptedClient:
    """An MQTT client that plays a script: each connection try raises or gives a number of good loop rounds."""

    def __init__(self, script, calls):
        self.script = list(script)
        self.calls = calls
        self.rounds = 0

    def connect_async(self, host, port):
        self.calls.append(("connect_async", host, port))

    def reconnect(self):
        self.calls.append("reconnect")
        step = self.script.pop(0)
        if isinstance(step, Exception):
            raise step
        self.rounds = step

    def loop(self, timeout):
        if self.rounds == 0:
            return 7
        self.rounds -= 1
        return 0

    def is_connected(self):
        return self.rounds > 0


class Stopping:
    def __init__(self, calls, after):
        self.calls = calls
        self.after = after

    def is_set(self):
        return False

    def wait(self, delay):
        self.calls.append(("wait", delay))
        self.after -= 1
        return self.after == 0


class ListenTest(unittest.TestCase):
    def listen(self, script, waits):
        calls = []
        listen(ScriptedClient(script, calls), "broker.test", 8883, lambda: calls.append("beat"), Stopping(calls, waits))
        return calls

    def test_given_the_broker_down_when_listening_then_retries_doubling_to_thirty_seconds_and_beats_each_try(self):
        with self.assertLogs("watcher", "WARNING"):
            calls = self.listen([ConnectionRefusedError("broker.test")] * 7, 7)

        self.assertEqual(calls[0], ("connect_async", "broker.test", 8883))
        self.assertEqual([c[1] for c in calls if c[0] == "wait"], [1, 2, 4, 8, 16, 30, 30])
        self.assertEqual(calls[1:4], ["beat", "reconnect", ("wait", 1)])

    def test_given_a_connection_when_the_loop_runs_then_it_beats_every_round_and_a_loss_retries_from_one_second(self):
        with self.assertLogs("watcher", "WARNING"):
            calls = self.listen([OSError("down"), OSError("down"), 3, 2], 4)

        self.assertEqual(
            calls[1:],
            [
                "beat", "reconnect", ("wait", 1),
                "beat", "reconnect", ("wait", 2),
                "beat", "reconnect", "beat", "beat", "beat", ("wait", 1),
                "beat", "reconnect", "beat", "beat", ("wait", 1),
            ],
        )

    def test_given_stopping_set_when_listening_then_no_connection_is_tried(self):
        calls = []

        class Stopped(Stopping):
            def is_set(self):
                return True

        listen(ScriptedClient([], calls), "broker.test", 8883, lambda: calls.append("beat"), Stopped(calls, 1))

        self.assertEqual(calls, [("connect_async", "broker.test", 8883)])


class MainTest(unittest.TestCase):
    def runner_send(self, start):
        environment = {"FCM_KEY_FILE": "/dev/null", "MQTT_HOST": "broker.test", "BUMPER_API": "http://bumper.test", "STATE_DIR": "/tmp", "MQTT_CA_FILE": "/dev/null"}
        paho = mock.MagicMock()
        with (
            mock.patch.dict("os.environ", environment),
            mock.patch.dict("sys.modules", {"paho": paho, "paho.mqtt": paho.mqtt, "paho.mqtt.client": paho.mqtt.client}),
            mock.patch("watcher.json.load", return_value={}),
            mock.patch("watcher.fcm.Fcm") as fcm,
            mock.patch("watcher.Runner") as runner,
            mock.patch("watcher.serve_health"),
            mock.patch("watcher.check_in_background"),
            mock.patch("watcher.threading.Thread"),
            mock.patch("watcher.signal.signal"),
            mock.patch("watcher.listen"),
        ):
            watcher.main(start)
        return runner.call_args.args[2], fcm.return_value.send

    def test_given_start_returns_a_send_when_the_watcher_starts_then_its_pushes_go_through_it(self):
        def alerting(message):
            pass

        sent, _ = self.runner_send(lambda health, bumper, send: alerting)

        self.assertIs(sent, alerting)

    def test_given_start_returns_nothing_when_the_watcher_starts_then_pushes_go_straight_to_fcm(self):
        sent, fcm_send = self.runner_send(lambda health, bumper, send: None)

        self.assertIs(sent, fcm_send)


if __name__ == "__main__":
    unittest.main()
