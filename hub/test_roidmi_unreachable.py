import json
import tempfile
import unittest
from pathlib import Path

import alerts
import errors
import miot
import push
import roidmi
import roidmi_tracker
from roidmi_tracker_fake import FakeTracker, live_pose

START = 1766318400
LAST_POSE = START + 26 * 60 + 56
LAST_ANSWER = START + 28 * 60 + 25


def answer(state=roidmi.CLEANING, task=1, error=0, area=10, seconds=600):
    return {"state": state, "error": error, "task": task, "battery": 70, "charging": 2, "area": area, "seconds": seconds, "memory": True}


class Robot:
    def __init__(self):
        self.answer = None

    def read(self, names, tries=roidmi.READ_TRIES):
        if self.answer is None:
            raise errors.unreachable("the robot didn't answer")
        return dict(self.answer)


class UnreachableTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name)
        self.now = START - 60
        self.fake = FakeTracker(START - 3600)
        self.addCleanup(self.fake.close)
        self.tracker = roidmi_tracker.Tracker(self.fake.url, clock=lambda: self.now)
        self.read = None
        self.robot = Robot()
        self.gate = miot.Gate()
        self.sent = []
        self.alerts = alerts.Alerts(str(self.directory), lambda robot: self.driver.alert_positions(), clock=lambda: self.now)
        self.underTest = self.watch()

    def watch(self, pushes=True, send=None):
        watch = roidmi.Watch("roidmi-1", self.directory / "roidmi.json", send or self.alerts.sending(self.sent.append), pushes, clock=lambda: self.now, tracker=self.tracker)
        self.driver = roidmi.Roidmi("roidmi-1", "ROIDMI 1", None, self.gate, watch, clock=lambda: self.now, tracker=self.tracker)
        return watch

    def poll_until(self, until, reading=None):
        self.robot.answer = reading
        while self.now + roidmi.POLL_SECONDS <= until:
            self.now += roidmi.POLL_SECONDS
            if self.read != self.fake.listing:
                self.tracker.refresh()
                self.read = json.loads(json.dumps(self.fake.listing))
            self.underTest.tick(self.robot, self.gate)

    def pushed(self):
        return [m["message"]["data"] for m in self.sent]

    def clean_until_last_answer(self):
        self.poll_until(START, answer(roidmi.CHARGING, 0))
        self.poll_until(LAST_POSE - 1, answer())
        self.fake.post(LAST_POSE, pos=live_pose(x_m=1.25, y_m=-0.5))
        self.poll_until(LAST_ANSWER, answer())

    def test_given_an_open_job_with_its_last_pose_at_14_26_when_polls_fail_for_10_minutes_then_one_unreachable_push_with_that_pose_and_its_time(self):
        self.clean_until_last_answer()

        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 3 * 3600)

        [data] = self.pushed()
        last_seen = int(data["last_seen"])
        self.assertEqual((data["type"], data["robot"]), ("unreachable", "roidmi-1"))
        self.assertLessEqual(LAST_ANSWER - roidmi.POLL_SECONDS, last_seen)
        self.assertLessEqual(last_seen, LAST_ANSWER)
        self.assertGreaterEqual(int(data["at"]) - last_seen, roidmi.UNREACHABLE_SECONDS)
        self.assertLess(int(data["at"]) - last_seen, roidmi.UNREACHABLE_SECONDS + roidmi.POLL_SECONDS)
        alert = self.alerts.get(data["alert"])
        self.assertEqual((alert["type"], alert["robot_mm"], alert["robot_at"]), ("unreachable", [1250, -500], LAST_POSE))
        self.assertGreater(int(data["at"]) - alert["robot_at"], roidmi_tracker.ALERT_POSE_SECONDS)

    def test_given_failed_polls_for_3_minutes_mid_job_when_the_robot_answers_again_then_nothing_is_pushed(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + 3 * 60)

        self.poll_until(LAST_ANSWER + 3 * 60 + 15 * 60, answer())

        self.assertEqual(self.sent, [])

    def test_given_failed_polls_while_tracker_posts_keep_coming_when_the_posts_stop_then_the_push_waits_10_minutes_from_the_last_post(self):
        self.clean_until_last_answer()
        for at in range(LAST_ANSWER + 60, LAST_ANSWER + 20 * 60, 60):
            self.fake.post(at, pos=live_pose())
            self.poll_until(at + 59)
        self.assertEqual(self.sent, [])
        last_post = LAST_ANSWER + 19 * 60

        self.poll_until(last_post + roidmi.UNREACHABLE_SECONDS + 60)

        [data] = self.pushed()
        self.assertEqual(int(data["last_seen"]), last_post)

    def test_given_a_hub_restart_mid_silence_when_the_silence_reaches_10_minutes_then_one_push_counted_from_the_last_answer_with_the_pose(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + 6 * 60)
        self.underTest = self.watch()

        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 30)
        self.underTest = self.watch()
        self.poll_until(LAST_ANSWER + 2 * roidmi.UNREACHABLE_SECONDS)

        [data] = self.pushed()
        self.assertLessEqual(int(data["at"]) - LAST_ANSWER, roidmi.UNREACHABLE_SECONDS + roidmi.POLL_SECONDS)
        self.assertEqual(self.alerts.get(data["alert"])["robot_mm"], [1250, -500])

    def test_given_a_hub_stopped_while_sending_when_it_starts_again_then_the_push_goes_once(self):
        def crash(message):
            raise KeyboardInterrupt

        self.underTest = self.watch(send=crash)
        self.clean_until_last_answer()
        with self.assertRaises(KeyboardInterrupt):
            self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 30)
        self.underTest = self.watch()

        self.poll_until(self.now + 3600)

        self.assertEqual([d["type"] for d in self.pushed()], ["unreachable"])

    def test_given_pushes_off_when_the_robot_stays_unreachable_then_nothing_is_sent_and_it_is_logged_once(self):
        self.underTest = self.watch(pushes=False)
        self.clean_until_last_answer()

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 3600)

        self.assertEqual(self.sent, [])
        self.assertEqual(sum("push unreachable not sent, ROIDMI_PUSHES is off" in line for line in logs.output), 1)

    def test_given_an_unreachable_push_when_the_robot_comes_back_still_cleaning_and_then_finishes_then_finished_follows(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)

        self.poll_until(self.now + 120, answer(seconds=1900))
        self.poll_until(self.now + 30, answer(roidmi.CHARGING, 0, area=14, seconds=2000))

        self.assertEqual(
            [(d["type"], d.get("ended"), d.get("area_m2")) for d in self.pushed()],
            [("unreachable", None, None), ("reachable", "false", None), ("finished", None, "14")],
        )

    def test_given_an_unreachable_push_when_the_robot_comes_back_already_docked_then_no_finished(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.poll_until(self.now + 120, answer(roidmi.CHARGING, 0, area=14, seconds=2000))

        self.assertEqual([(d["type"], d.get("ended")) for d in self.pushed()], [("unreachable", None), ("reachable", "true")])
        self.assertTrue(any("ended out of sight" in line and "14 m² in 2000 s" in line for line in logs.output))
        self.assertIsNone(json.loads((self.directory / "roidmi.json").read_text())["job"])

    def test_given_an_unreachable_push_when_the_robot_comes_back_idle_then_no_finished(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)

        self.poll_until(self.now + 120, answer(roidmi.IDLE, 0, area=14, seconds=2000))

        self.assertEqual([d["type"] for d in self.pushed()], ["unreachable", "reachable"])

    def test_given_pushes_off_when_the_robot_comes_back_then_neither_push_is_sent(self):
        self.underTest = self.watch(pushes=False)
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.poll_until(self.now + 30, answer())

        self.assertEqual(self.sent, [])
        self.assertTrue(any("push reachable not sent, ROIDMI_PUSHES is off" in line for line in logs.output))

    def test_given_a_short_gap_when_the_robot_comes_back_docked_with_more_clean_time_then_finished(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + 3 * 60)

        self.poll_until(self.now + 30, answer(roidmi.CHARGING, 0, area=14, seconds=2000))

        self.assertEqual([(d["type"], d["seconds"]) for d in self.pushed()], [("finished", "2000")])

    def test_given_a_short_gap_when_the_robot_comes_back_docked_with_its_clean_time_gone_back_then_no_finished(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + 3 * 60)

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.poll_until(self.now + 30, answer(roidmi.CHARGING, 0, area=0, seconds=0))

        self.assertEqual(self.sent, [])
        self.assertTrue(any("clean time went back from 600 s to 0 s" in line for line in logs.output))

    def test_given_a_job_with_no_pose_when_the_robot_goes_unreachable_then_the_push_goes_without_a_position(self):
        self.poll_until(START, answer(roidmi.CHARGING, 0))
        self.poll_until(LAST_ANSWER, answer())
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)

        [data] = self.pushed()
        alert = self.alerts.get(data["alert"])
        self.assertEqual((alert["robot_mm"], alert["robot_at"]), (None, None))

    def test_given_no_job_when_polls_fail_for_hours_then_nothing_is_pushed(self):
        self.poll_until(START, answer(roidmi.CHARGING, 0))

        self.poll_until(START + 5 * 3600)

        self.assertEqual(self.sent, [])

    def kinds(self):
        return [(d["type"], d.get("ended")) for d in self.pushed()]

    def test_given_the_robot_back_then_silent_again_when_each_silence_reaches_10_minutes_then_one_unreachable_each_and_no_finished_across_the_last(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)
        self.poll_until(self.now + 120, answer(seconds=1600))

        self.poll_until(self.now + 45 * 60)
        self.underTest = self.watch()
        self.poll_until(self.now + 15 * 60)
        self.poll_until(self.now + 30, answer(roidmi.CHARGING, 0, area=14, seconds=1600))

        self.assertEqual(self.kinds(), [("unreachable", None), ("reachable", "false"), ("unreachable", None), ("reachable", "true")])

    def test_given_an_unreachable_push_when_the_robot_comes_back_in_its_fault_state_with_no_task_then_reachable_and_its_error_alert_takes_only_a_recent_pose(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)

        self.poll_until(self.now + 15, answer(roidmi.FAULT, 0, error=20))

        self.assertEqual(self.kinds(), [("unreachable", None), ("reachable", "false"), ("error", None)])
        self.assertIsNone(self.alerts.get(self.pushed()[-1]["alert"])["robot_mm"])
        self.assertIsNone(self.driver._watch.out_of_sight_since())

    def failing_send(self):
        self.attempts = []
        self.fcm_down = True

        def send(message):
            self.attempts.append((self.now, message["message"]["data"]["type"]))
            if self.fcm_down:
                raise OSError("FCM down")
            self.sent.append(message)

        return send

    def test_given_fcm_failing_when_the_unreachable_push_goes_then_it_is_retried_further_apart_until_it_is_sent_once(self):
        self.underTest = self.watch(send=self.failing_send())
        self.clean_until_last_answer()

        with self.assertLogs("hub.roidmi", "ERROR"):
            self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 3600)
        self.fcm_down = False
        self.poll_until(self.now + 3600)

        times = [at for at, _ in self.attempts]
        gaps = [b - a for a, b in zip(times, times[1:])]
        self.assertEqual([d["type"] for d in self.pushed()], ["unreachable"])
        self.assertLessEqual(len(times), roidmi.UNREACHABLE_TRIES + 1)
        self.assertEqual(gaps, sorted(gaps))
        self.assertGreater(gaps[-1], 10 * roidmi.POLL_SECONDS)

    def test_given_fcm_failing_when_the_robot_comes_back_before_it_is_sent_then_neither_push_goes(self):
        self.underTest = self.watch(send=self.failing_send())
        self.clean_until_last_answer()
        with self.assertLogs("hub.roidmi", "ERROR"):
            self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 120)
        self.fcm_down = False

        self.poll_until(self.now + 3600, answer())

        self.assertEqual(self.sent, [])

    def old_state_file_job(self):
        state = {"job": {"key": str(START), "area": None, "seconds": None, "errors": [], "stopped": False}, "loose": [], "last": "robot", "memory": True, "remapped_at": None}
        (self.directory / "roidmi.json").write_text(json.dumps(state))

    def test_given_an_open_job_from_an_older_state_file_with_a_tracker_post_in_it_when_polls_fail_then_last_seen_is_that_post(self):
        self.old_state_file_job()
        self.fake.post(START + 600, pos=live_pose())
        self.now = START + 3600
        self.underTest = self.watch()

        self.poll_until(self.now + 15)

        [data] = self.pushed()
        self.assertEqual((data["type"], int(data["last_seen"])), ("unreachable", START + 600))

    def test_given_an_open_job_from_an_older_state_file_with_nothing_heard_in_it_when_polls_fail_then_10_minutes_from_the_first_and_no_last_seen(self):
        self.old_state_file_job()
        self.now = START + 3600
        self.underTest = self.watch()
        first = self.now + roidmi.POLL_SECONDS

        self.poll_until(first + roidmi.UNREACHABLE_SECONDS - 1)
        self.assertEqual(self.sent, [])
        self.poll_until(self.now + 60)

        [data] = self.pushed()
        self.assertEqual(data["type"], "unreachable")
        self.assertNotIn("last_seen", data)

    def test_given_a_hub_restart_when_the_first_poll_fails_before_the_tracker_is_read_then_nothing_is_decided(self):
        self.clean_until_last_answer()
        self.fake.post(LAST_ANSWER + 12 * 60, pos=live_pose())
        self.now = LAST_ANSWER + 13 * 60
        self.tracker = roidmi_tracker.Tracker(self.fake.url, clock=lambda: self.now)
        self.underTest = self.watch()
        self.robot.answer = None

        self.underTest.tick(self.robot, self.gate)
        self.read = None
        self.poll_until(self.now + 60)

        self.assertEqual(self.sent, [])

    def test_given_a_tracker_post_stamped_ahead_of_the_hub_clock_when_polls_fail_then_it_counts_as_heard_up_to_now(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + 5 * 60)
        self.fake.post(self.now + 3600, pos=live_pose())

        self.poll_until(LAST_ANSWER + 20 * 60)

        self.assertEqual(self.sent, [])

    def test_given_an_error_after_the_robot_came_back_when_pushed_then_its_alert_takes_only_a_recent_pose(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 60)
        self.poll_until(self.now + 120, answer())

        self.poll_until(self.now + 15, answer(roidmi.FAULT, 1, error=20))

        alert = self.alerts.get(self.pushed()[-1]["alert"])
        self.assertEqual((self.pushed()[-1]["type"], alert["robot_mm"]), ("error", None))

    def test_given_a_reachable_push_when_built_then_it_is_no_alert(self):
        sent = []

        self.alerts.sending(sent.append)(push.reachable("roidmi-1", "1700000000", True, 1766316900))

        self.assertNotIn("alert", sent[0]["message"]["data"])

    def stuck_then_silent(self):
        self.clean_until_last_answer()
        self.poll_until(LAST_ANSWER + 60, answer(roidmi.FAULT, error=20))
        self.poll_until(self.now + roidmi.UNREACHABLE_SECONDS + 60)
        self.fake.post(self.now + 10, pos=live_pose(x_m=2.0, y_m=1.0))

    def test_given_a_stuck_robot_that_went_unreachable_when_it_answers_again_still_stuck_then_reachable_and_its_error_again_with_a_fresh_pose(self):
        self.stuck_then_silent()

        self.poll_until(self.now + 15, answer(roidmi.FAULT, error=20))

        self.assertEqual(self.kinds(), [("error", None), ("unreachable", None), ("reachable", "false"), ("error", None)])
        resent = self.pushed()[-1]
        self.assertEqual((resent["code"], self.alerts.get(resent["alert"])["robot_mm"]), ("20", [2000, 1000]))
        self.assertNotEqual(resent["alert"], self.pushed()[0]["alert"])

    def test_given_a_stuck_robot_back_after_unreachable_when_it_stays_stuck_then_its_error_goes_again_only_once(self):
        self.stuck_then_silent()

        self.poll_until(self.now + 3 * roidmi.UNREACHABLE_SECONDS, answer(roidmi.FAULT, error=20))

        self.assertEqual([d["type"] for d in self.pushed()].count("error"), 2)

    def test_given_a_robot_that_went_unreachable_when_it_comes_back_with_the_job_over_and_a_fault_then_its_error_and_an_end_out_of_reach(self):
        self.stuck_then_silent()

        self.poll_until(self.now + 15, answer(roidmi.IDLE, 0, error=20))

        self.assertEqual(self.kinds(), [("error", None), ("unreachable", None), ("error", None), ("reachable", "true")])

    def test_given_a_robot_back_with_no_fault_after_unreachable_when_it_answers_then_no_error_is_sent_again(self):
        self.stuck_then_silent()

        self.poll_until(self.now + 15, answer())

        self.assertEqual(self.kinds(), [("error", None), ("unreachable", None), ("reachable", "false")])

    def test_given_a_state_file_written_by_the_previous_release_with_a_silence_open_when_the_robot_answers_still_stuck_then_reachable_and_its_error_again(self):
        unreachable = {"at": START + 2400, "last_seen": START + 1700, "sent": True, "back": False, "tries": 0, "next_at": START + 2400}
        job = {"key": str(START), "area": 10, "seconds": 600, "errors": [20], "stopped": False, "tries": {}, "armed": [20], "check": None, "answered_at": START + 1700, "silent": True, "unreachable": unreachable}
        (self.directory / "roidmi.json").write_text(json.dumps({"job": job, "loose": [], "last": "robot", "memory": True, "remapped_at": None}))
        self.now = START + 3000
        self.underTest = self.watch()

        self.poll_until(self.now + 15, answer(roidmi.FAULT, error=20))

        self.assertEqual(self.kinds(), [("reachable", "false"), ("error", None)])

    def test_given_an_unsent_unreachable_push_after_a_restart_when_the_tracker_is_not_read_yet_then_it_waits_and_goes_with_the_pose(self):
        def crash(message):
            raise KeyboardInterrupt

        self.underTest = self.watch(send=crash)
        self.clean_until_last_answer()
        with self.assertRaises(KeyboardInterrupt):
            self.poll_until(LAST_ANSWER + roidmi.UNREACHABLE_SECONDS + 30)
        self.tracker = roidmi_tracker.Tracker(self.fake.url, clock=lambda: self.now)
        self.underTest = self.watch()

        self.now += roidmi.POLL_SECONDS
        self.underTest.tick(self.robot, self.gate)
        self.assertEqual(self.sent, [])
        self.read = None
        self.poll_until(self.now + roidmi.POLL_SECONDS)

        [data] = self.pushed()
        self.assertEqual(self.alerts.get(data["alert"])["robot_mm"], [1250, -500])


if __name__ == "__main__":
    unittest.main()
