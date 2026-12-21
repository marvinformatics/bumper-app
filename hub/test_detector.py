import json
import os
import tempfile
import threading
import unittest
from pathlib import Path
from unittest import mock

from detector import JOB_SILENCE, MAX_TRIES, MIN_BATTERY, RESUME_DELAY, UNREAD_LIMIT, Detector, Store
from watcher import Runner

ROBOT = ("robot-1", "class-1", "res-1")
FIXTURE = json.loads((Path(__file__).parent / "fixtures" / "finished_clean.json").read_text())


class MemoryStore:
    def __init__(self):
        self.state = {}

    def load(self):
        return json.loads(json.dumps(self.state))

    def save(self, state):
        self.state = json.loads(json.dumps(state))


def rest_clean_info(state="clean", job="job-2", motion="pause"):
    """getCleanInfo_V2's data as the T9 answered it over REST, ids and area made up.

    Cleaning, it names the job cleanState.id (onCleanInfo_V2 reports call it cid); idle, it has
    no cleanState at all. No REST answer was captured on the way to the dock, so that one copies the
    goCharging report: the job's id, its motion and an empty content."""
    if state == "goCharging":
        return {
            "trigger": "workComplete",
            "state": state,
            "cleanState": {"id": job, "router": "plan", "motionState": motion, "content": {}},
        }
    if state != "clean":
        return {"trigger": "workComplete", "state": state}
    return {
        "trigger": "app",
        "state": "clean",
        "cleanState": {
            "id": job,
            "router": "plan",
            "motionState": motion,
            "content": {"type": "customArea", "value": "-1000,-1000,1000,1000", "count": 1},
        },
    }


class FakeRobot:
    """What Bumper's REST API answers: a paused job-2 at 80 % unless a test changes it."""

    def __init__(self):
        self.state = "clean"
        self.cid = "job-2"
        self.motion = "pause"
        self.level = 80
        self.failing_reads = 0
        self.resume_fails = False
        self.resumed = []
        self.sent_home = []
        self.reads = 0
        self.on_charger = False
        self.charge_reads_fail = 0
        self.while_resuming = lambda: None

    @property
    def reads_fail(self):
        return self.failing_reads > 0

    @reads_fail.setter
    def reads_fail(self, value):
        self.failing_reads = 10**9 if value else 0

    def clean_info(self, robot):
        self.reads += 1
        if self.failing_reads:
            self.failing_reads -= 1
            raise OSError("unreachable")
        return rest_clean_info(self.state, self.cid, self.motion)

    def battery(self, robot):
        return self.level

    def charging(self, robot):
        if self.charge_reads_fail:
            self.charge_reads_fail -= 1
            raise OSError("unreachable")
        return self.on_charger

    def resume(self, robot):
        if self.resume_fails:
            raise RuntimeError("refused")
        self.while_resuming()
        self.resumed.append(list(robot))

    def go_charge(self, robot):
        self.sent_home.append(list(robot))


def cleaning(cid="job-2", motion="working", trigger="app"):
    return "onCleanInfo_V2", {"trigger": trigger, "state": "clean", "cleanState": {"cid": cid, "motionState": motion}}


def ended(state="goCharging", trigger="workComplete"):
    return "onCleanInfo_V2", {"trigger": trigger, "state": state}


def homing(cid="job-2", motion="working", trigger="workComplete"):
    """The goCharging report as captured: the job's cid and its motion."""
    data = {"trigger": trigger, "state": "goCharging", "cleanState": {"cid": cid, "motionState": motion, "content": {}}}
    return "onCleanInfo_V2", data


def stats(area=5, seconds=600, start="1700000100"):
    return "onStats", {"area": area, "time": seconds, "start": start}


def error(*codes):
    return "onError", {"code": list(codes) or [0]}


class Harness:
    def __init__(self, store=None):
        self.now = 1_000_000.0
        self.store = store or MemoryStore()
        self.pushes = []
        self.robot = FakeRobot()
        self.underTest = self.start()

    def start(self):
        return Runner(Detector(self.store, lambda: self.now), threading.Lock(), self.pushes.append, self.robot)

    def restart(self):
        self.underTest = self.start()

    def feed(self, *reports):
        for event, data in reports:
            self.underTest.report(event, ROBOT, data)
            self.underTest.drain()

    def wait(self, seconds):
        self.now += seconds
        self.underTest.tick()
        self.underTest.drain()

    def types(self):
        return [p["message"]["data"]["type"] for p in self.pushes]

    def data(self, index=-1):
        return self.pushes[index]["message"]["data"]

    @property
    def resumed(self):
        return self.robot.resumed


class FinishedTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()

    def replay(self, steps):
        start = self.harness.now
        for step in steps:
            self.harness.now = start + step["at"]
            self.harness.feed((step["event"], step["data"]))

    def test_given_the_captured_clean_when_replayed_then_one_finished_push_with_the_last_stats(self):
        self.replay(FIXTURE)

        self.assertEqual(self.harness.types(), ["finished"])
        data = self.harness.data()
        self.assertEqual((data["job"], data["area_m2"], data["seconds"], data["robot"]), ("job-1", "3", "779", "robot-1"))

    def test_given_a_restart_mid_job_when_the_job_ends_then_one_push(self):
        self.replay(FIXTURE[:4])
        self.harness.restart()
        self.replay(FIXTURE[4:])

        self.assertEqual(self.harness.types(), ["finished"])
        self.assertEqual(self.harness.data()["area_m2"], "3")

    def test_given_a_restart_between_going_to_the_dock_and_docking_when_idle_comes_then_no_second_push(self):
        self.replay(FIXTURE[:7])
        self.harness.restart()
        self.replay(FIXTURE[7:])

        self.assertEqual(self.harness.types(), ["finished"])

    def test_given_a_watcher_without_state_when_only_stats_and_the_end_arrive_then_one_push(self):
        self.harness.feed(stats(area=4, seconds=300), ended(), stats(area=4, seconds=300), ended("idle"))

        self.assertEqual(self.harness.types(), ["finished"])
        self.assertEqual(self.harness.data()["job"], "start:1700000100")

    def test_given_stats_between_going_to_the_dock_and_docking_when_idle_comes_then_no_second_push(self):
        self.harness.feed(cleaning(), stats(), ended(), stats(start="1700000200"), ended("idle"))

        self.assertEqual(self.harness.types(), ["finished"])

    def test_given_a_job_first_seen_in_its_stats_when_its_id_arrives_then_every_push_keeps_one_key(self):
        self.harness.feed(stats(), cleaning("job-2"), error(105), cleaning("job-2"), ended())

        self.assertEqual(self.harness.types(), ["error", "finished"])
        self.assertEqual({p["message"]["data"]["job"] for p in self.harness.pushes}, {"start:1700000100"})

    def test_given_a_pause_and_resume_when_the_job_finishes_then_one_push(self):
        self.harness.feed(cleaning(), stats(), cleaning(motion="pause"), cleaning(), stats(area=7), ended())

        self.assertEqual(self.harness.types(), ["finished"])
        self.assertEqual(self.harness.data()["area_m2"], "7")

    def test_given_a_stop_from_the_app_when_the_robot_goes_home_then_no_push(self):
        self.harness.feed(cleaning(), stats(), ended(trigger="app"), ended("idle"))

        self.assertEqual(self.harness.pushes, [])

    def test_given_an_unknown_trigger_when_the_job_ends_then_no_push_and_it_is_logged(self):
        self.harness.feed(cleaning(), stats())

        with self.assertLogs("watcher.detector", "INFO") as logs:
            self.harness.feed(ended(trigger="lowPower"))

        self.assertEqual(self.harness.pushes, [])
        self.assertTrue(any("lowPower" in line for line in logs.output))

    def test_given_an_unknown_state_when_reported_then_the_job_goes_on(self):
        self.harness.feed(cleaning(), ("onCleanInfo_V2", {"trigger": "app", "state": "washing"}), ended())

        self.assertEqual(self.harness.types(), ["finished"])

    def test_given_the_same_job_reported_cleaning_after_its_end_when_it_ends_again_then_no_second_push(self):
        self.harness.feed(cleaning("job-2"), ended(), cleaning("job-2"), ended())

        self.assertEqual(self.harness.types(), ["finished"])

    def test_given_two_jobs_when_each_finishes_then_one_push_each(self):
        self.harness.feed(cleaning("job-2"), ended(), ended("idle"), cleaning("job-3"), ended())

        self.assertEqual([p["message"]["data"]["job"] for p in self.harness.pushes], ["job-2", "job-3"])


class ErrorTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()
        self.harness.feed(cleaning(), stats())

    def test_given_an_error_during_a_job_when_reported_again_then_one_push(self):
        self.harness.feed(error(105), error(105))

        self.assertEqual(self.harness.types(), ["error"])
        self.assertEqual(self.harness.data()["code"], "105")

    def test_given_an_error_that_cleared_when_it_comes_back_in_the_same_job_then_not_pushed_again(self):
        self.harness.feed(error(105), error(), error(105))

        self.assertEqual(self.harness.types(), ["error"])

    def test_given_an_error_flapping_for_three_minutes_when_reported_then_one_push(self):
        for _ in range(10):
            self.harness.feed(error(105), error())
            self.harness.wait(18)

        self.assertEqual(self.harness.types(), ["error"])

    def test_given_a_code_pushed_in_one_job_when_the_next_job_has_it_then_pushed_again(self):
        self.harness.feed(error(105), ended(), ended("idle"), cleaning("job-3"), error(105))

        self.assertEqual(self.harness.types(), ["error", "finished", "error"])
        self.assertEqual(self.harness.data()["job"], "job-3")

    def test_given_two_codes_when_reported_then_one_push_per_code(self):
        self.harness.feed(error(105, 102))

        self.assertEqual([p["message"]["data"]["code"] for p in self.harness.pushes], ["105", "102"])

    def test_given_the_robot_stuck_on_its_way_to_the_dock_when_the_error_comes_then_pushed_for_that_job(self):
        self.harness.feed(ended(), error(102))

        self.assertEqual(self.harness.types(), ["finished", "error"])
        self.assertEqual((self.harness.data()["job"], self.harness.data()["code"]), ("job-2", "102"))

    def test_given_no_job_when_an_error_repeats_then_one_push_until_it_clears(self):
        self.harness.feed(ended(trigger="app"), ended("idle"), error(105), error(105))
        self.assertEqual(self.harness.types(), ["error"])

        self.harness.feed(error(), error(105))

        self.assertEqual(self.harness.types(), ["error", "error"])

    def test_given_an_error_with_no_job_when_it_comes_back_after_the_next_job_then_pushed_again(self):
        harness = Harness()

        harness.feed(error(105), cleaning(), ended(trigger="app"), ended("idle"), error(105))

        self.assertEqual(harness.types(), ["error", "error"])
        self.assertEqual(harness.data()["job"], "job-2")

    def test_given_no_job_ever_when_an_error_comes_then_pushed_without_a_resume(self):
        harness = Harness()

        harness.feed(error(110))
        harness.wait(RESUME_DELAY)

        self.assertEqual(harness.types(), ["error"])
        self.assertEqual((harness.data()["job"], harness.data()["robot"]), ("robot", "robot-1"))
        self.assertEqual(harness.robot.reads, 0)

    def test_given_no_error_when_code_zero_or_100_comes_then_no_push(self):
        for code in (0, 100):
            with self.subTest(code=code):
                self.harness.feed(("onError", {"code": [code]}))

                self.assertEqual(self.harness.pushes, [])


class ResumeTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()
        self.harness.feed(cleaning(), stats(), error(105))

    def wait_out_every_try(self):
        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

    def test_given_an_error_when_five_minutes_pass_then_the_job_is_resumed_once(self):
        self.harness.wait(RESUME_DELAY - 1)
        self.assertEqual(self.harness.resumed, [])

        self.harness.wait(1)
        self.harness.wait(1)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.types(), ["error", "resumed"])
        self.assertEqual((self.harness.data()["try"], self.harness.data()["tries"]), ("1", str(MAX_TRIES)))

    def test_given_the_errors_changing_while_the_resume_is_sent_when_it_is_taken_then_the_push_names_the_retried_code(self):
        for codes, pushed in (((), ["error", "resumed"]), ((102,), ["error", "error", "resumed"])):
            with self.subTest(codes=codes):
                self.setUp()
                event, now = error(*codes)
                self.harness.robot.while_resuming = lambda: self.harness.underTest.report(event, ROBOT, now)

                self.harness.wait(RESUME_DELAY)

                self.assertEqual(self.harness.resumed, [list(ROBOT)])
                self.assertEqual(self.harness.types(), pushed)
                self.assertEqual(self.harness.data()["code"], "105")

    def test_given_the_error_cleared_during_the_resume_when_it_comes_back_then_the_next_try_is_five_minutes_after_the_resume(self):
        event, cleared = error()
        self.harness.robot.while_resuming = lambda: self.harness.underTest.report(event, ROBOT, cleared)
        self.harness.wait(RESUME_DELAY)
        self.harness.robot.while_resuming = lambda: None

        self.harness.wait(60)
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY - 60)

        self.assertEqual(len(self.harness.resumed), 2)

    def test_given_two_codes_at_once_when_resumed_then_the_first_is_retried_and_named(self):
        harness = Harness()
        harness.feed(cleaning(), error(105, 110))

        harness.wait(RESUME_DELAY)

        self.assertEqual(harness.types(), ["error", "error", "resumed"])
        self.assertEqual((harness.data()["code"], harness.data()["try"]), ("105", "1"))

    def test_given_a_pause_reported_after_the_error_when_five_minutes_pass_then_the_job_is_resumed(self):
        self.harness.wait(100)
        self.harness.feed(cleaning(motion="pause"))
        self.harness.wait(RESUME_DELAY - 100)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])

    def test_given_a_job_still_stuck_when_both_tries_fail_then_it_gives_up_once(self):
        self.wait_out_every_try()

        self.assertEqual(len(self.harness.resumed), MAX_TRIES)
        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up"])

    def test_given_the_robot_reads_as_working_when_the_wait_ends_then_no_resume(self):
        self.harness.robot.motion = "working"

        self.wait_out_every_try()

        self.assertEqual(self.harness.resumed, [])
        self.assertEqual(self.harness.types(), ["error"])

    def test_given_the_robot_recharging_mid_job_when_the_wait_ends_then_the_error_is_over_and_nothing_pushed(self):
        self.harness.robot.motion = "goCharging"

        self.wait_out_every_try()
        self.harness.feed(error(105))
        self.harness.robot.motion = "pause"
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.robot.reads, 2)
        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.types(), ["error", "resumed"])
        self.assertEqual(self.harness.data()["try"], "1")

    def test_given_both_tries_used_when_the_robot_reads_as_recharging_then_no_give_up(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)
        self.harness.robot.motion = "goCharging"

        self.wait_out_every_try()

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed"])

    def test_given_a_brief_working_report_when_the_wait_ends_then_the_reading_still_decides(self):
        self.harness.wait(100)
        self.harness.feed(cleaning())
        self.harness.wait(RESUME_DELAY - 100)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])

    def test_given_any_motion_but_pause_when_the_wait_ends_then_not_resumed_and_the_reading_logged(self):
        for motion in (None, "spinning"):
            with self.subTest(motion=motion):
                self.setUp()
                self.harness.robot.motion = motion

                with self.assertLogs("watcher.detector", "INFO") as logs:
                    self.wait_out_every_try()

                self.assertEqual(self.harness.resumed, [])
                self.assertEqual(self.harness.types(), ["error", "not_resumed"])
                self.assertTrue(any(f"motion={motion} id=job-2" in line for line in logs.output))

    def test_given_the_error_cleared_when_the_wait_ends_then_no_resume(self):
        self.harness.feed(error())
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])

    def test_given_the_job_was_stopped_when_the_wait_ends_then_no_resume(self):
        self.harness.feed(ended(trigger="app"))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])

    def test_given_a_new_job_started_when_the_wait_ends_then_no_resume(self):
        self.harness.feed(cleaning("job-9"))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])

    def test_given_a_resume_that_worked_when_the_robot_sticks_again_then_the_second_try_follows(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.feed(error(), cleaning())
        self.harness.wait(60)
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.resumed), 2)
        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed"])

    def test_given_both_tries_used_when_the_robot_sticks_again_then_it_is_read_at_once_and_gives_up(self):
        for _ in range(2):
            self.harness.wait(RESUME_DELAY)
            self.harness.feed(error(), cleaning(), error(105))

        self.harness.wait(5)

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up"])
        self.harness.wait(RESUME_DELAY)
        self.assertEqual(len(self.harness.resumed), 2)

    def test_given_both_tries_used_on_one_code_when_other_codes_come_then_one_push_each_and_a_first_try(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.feed(error(), error(105))
        self.harness.wait(RESUME_DELAY)
        self.harness.feed(error())

        self.harness.feed(error(102, 103, 104))
        self.harness.wait(5)
        self.assertEqual(self.harness.types()[3:], ["error", "error", "error"])
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.resumed), MAX_TRIES + 1)
        self.assertEqual(self.harness.types()[6:], ["resumed"])
        self.assertEqual((self.harness.data()["code"], self.harness.data()["try"]), ("102", "1"))

    def test_given_a_give_up_when_a_new_code_comes_in_the_same_job_then_it_gets_its_own_tries(self):
        self.wait_out_every_try()

        self.harness.feed(cleaning(motion="pause"), error(105, 110))
        self.wait_out_every_try()

        self.assertEqual(
            self.harness.types(),
            ["error", "resumed", "resumed", "gave_up", "error", "resumed", "resumed", "gave_up"],
        )
        codes = [p["message"]["data"]["code"] for p in self.harness.pushes]
        self.assertEqual(codes[3:], ["105", "110", "110", "110", "110"])
        self.assertEqual(self.harness.data()["tries"], str(MAX_TRIES))

    def test_given_three_sticks_freed_by_their_resumes_when_the_third_is_another_code_then_it_gets_a_first_try(self):
        harness = Harness()
        harness.feed(cleaning())
        for code in (102, 102, 104):
            harness.feed(error(code), cleaning(motion="pause"))
            harness.wait(RESUME_DELAY)
            harness.feed(cleaning(), error())
            for minute in range(20):
                harness.feed(stats(start="1700000100", seconds=60 * minute))
                harness.wait(60)

        self.assertEqual(harness.types(), ["error", "resumed", "resumed", "error", "resumed"])
        self.assertEqual(
            [(p["message"]["data"]["code"], p["message"]["data"].get("try")) for p in harness.pushes],
            [("102", None), ("102", "1"), ("102", "2"), ("104", None), ("104", "1")],
        )

    def test_given_both_tries_used_when_the_robot_reads_as_working_then_no_give_up(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)
        self.harness.robot.motion = "working"

        self.wait_out_every_try()

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed"])

    def test_given_both_tries_used_when_the_robot_is_no_longer_cleaning_then_not_resumed_instead_of_a_give_up(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)
        self.harness.robot.state = "idle"

        self.wait_out_every_try()

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "not_resumed"])

    def test_given_a_give_up_when_the_error_clears_and_comes_back_then_pushed_again_and_not_resumed(self):
        self.wait_out_every_try()

        self.harness.feed(error(), error(105))
        self.wait_out_every_try()

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up", "error", "not_resumed"])
        self.assertEqual(self.harness.data()["code"], "105")
        self.assertEqual(len(self.harness.resumed), MAX_TRIES)

    def test_given_a_given_up_code_flapping_when_the_robot_is_moving_at_the_check_then_only_its_error_push(self):
        self.wait_out_every_try()

        self.harness.feed(error(), error(105))
        self.harness.robot.motion = "working"
        self.wait_out_every_try()

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up", "error"])
        self.assertEqual(self.harness.robot.reads, MAX_TRIES + 2)

    def test_given_a_given_up_code_flapping_ten_times_when_it_sticks_at_last_then_one_extra_error_and_not_resumed(self):
        self.wait_out_every_try()
        self.harness.robot.motion = "working"

        for _ in range(10):
            self.harness.feed(error())
            self.harness.wait(10)
            self.harness.feed(error(105))
            self.harness.wait(8)
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up", "error"])

        self.harness.robot.motion = "pause"
        self.harness.feed(cleaning(motion="pause"), error(), error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types()[4:], ["error", "not_resumed"])
        self.assertEqual(len(self.harness.resumed), MAX_TRIES)

        self.harness.feed(cleaning(motion="pause"), error(), error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types()[4:], ["error", "not_resumed", "error", "not_resumed"])

    def test_given_two_given_up_codes_back_together_when_not_resumed_then_both_are_pushed_on_their_next_return(self):
        self.harness.feed(error(), error(105, 110))
        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)
        self.harness.feed(cleaning(motion="pause"), error(), error(105, 110))
        self.harness.wait(RESUME_DELAY)
        self.assertEqual(self.harness.types()[-3:], ["error", "error", "not_resumed"])

        self.harness.feed(cleaning(motion="pause"), error(), error(105, 110))

        self.assertEqual(self.harness.types()[-2:], ["error", "error"])
        self.assertEqual([self.harness.data(i)["code"] for i in (-2, -1)], ["105", "110"])

    def test_given_a_given_up_code_back_when_less_than_five_minutes_pass_then_the_robot_is_not_read(self):
        self.wait_out_every_try()
        self.harness.feed(error(), error(105))
        reads = self.harness.robot.reads

        self.harness.wait(RESUME_DELAY - 1)
        self.assertEqual(self.harness.robot.reads, reads)
        self.harness.wait(1)

        self.assertEqual(self.harness.robot.reads, reads + 1)

    def test_given_two_codes_given_up_in_turn_when_the_first_comes_back_then_not_resumed_names_it(self):
        self.wait_out_every_try()
        self.harness.feed(cleaning(motion="pause"), error(), error(110))
        self.wait_out_every_try()
        self.assertEqual(self.harness.data()["code"], "110")

        self.harness.feed(cleaning(motion="pause"), error(), error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types()[-2:], ["error", "not_resumed"])
        self.assertEqual([self.harness.data(i)["code"] for i in (-2, -1)], ["105", "105"])

    def test_given_a_code_freed_earlier_in_the_job_when_it_comes_back_after_another_gave_up_then_it_is_resumed(self):
        harness = Harness()
        harness.robot.motion = "working"
        harness.feed(cleaning(), stats(), error(120))
        harness.wait(RESUME_DELAY)
        harness.robot.motion = "pause"
        harness.feed(error(), error(105))
        for _ in range(MAX_TRIES + 2):
            harness.wait(RESUME_DELAY)
        self.assertEqual(harness.types()[-1], "gave_up")

        harness.feed(cleaning(motion="pause"), error(), error(120))
        harness.wait(RESUME_DELAY)

        self.assertEqual(harness.types()[-1], "resumed")
        self.assertEqual((harness.data()["code"], harness.data()["try"]), ("120", "1"))

    def test_given_two_codes_in_one_stick_when_the_first_is_given_up_then_the_second_is_not_retried(self):
        self.harness.feed(error(), error(105, 110))
        for _ in range(2 * MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "error", "resumed", "resumed", "gave_up"])
        self.assertEqual(self.harness.data()["code"], "105")
        self.assertEqual(len(self.harness.resumed), MAX_TRIES)

        self.harness.feed(cleaning(motion="pause"), error(105, 110, 120))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types()[-2:], ["error", "resumed"])
        self.assertEqual([self.harness.data(i)["code"] for i in (-2, -1)], ["120", "120"])

    def test_given_an_error_report_when_a_code_is_missing_from_it_then_that_code_is_no_longer_held(self):
        self.harness.feed(error(105, 110), error(110))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "error", "resumed"])
        self.assertEqual(self.harness.data()["code"], "110")

    def test_given_a_restart_after_one_try_when_still_stuck_then_only_one_more_try(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.restart()
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.resumed), 2)
        self.assertEqual(self.harness.types()[-1], "gave_up")

    def test_given_a_restart_while_the_robot_is_being_checked_when_the_wait_ends_then_it_is_resumed(self):
        self.harness.now += RESUME_DELAY
        with self.harness.underTest._lock:
            self.harness.underTest._detector.tick()
        self.harness.restart()

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])

    def test_given_a_resume_call_that_fails_when_tried_then_the_try_counts_and_no_resumed_push(self):
        self.harness.robot.resume_fails = True

        self.wait_out_every_try()

        self.assertEqual(self.harness.types(), ["error", "gave_up"])


class ResumeSafetyTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()

    def test_given_a_missed_end_when_the_job_falls_silent_and_a_dock_error_comes_then_only_the_error_push(self):
        self.harness.feed(cleaning(), stats())
        self.harness.wait(JOB_SILENCE)

        self.harness.feed(error(110))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error"])
        self.assertEqual(self.harness.robot.reads, 0)
        self.assertEqual(self.harness.resumed, [])

    def test_given_a_job_silent_while_its_resume_waits_when_it_ends_after_all_then_the_finish_is_still_pushed(self):
        self.harness.feed(cleaning(), stats(), error(105))
        self.harness.robot.reads_fail = True
        for _ in range(JOB_SILENCE // 5 + 1):
            self.harness.wait(5)

        self.harness.feed(ended())

        self.assertEqual(self.harness.types(), ["error", "finished"])
        self.assertEqual(self.harness.data()["area_m2"], "5")

    def test_given_a_missed_end_when_a_dock_error_comes_then_not_resumed_and_the_owner_is_told(self):
        self.harness.feed(cleaning(), stats())
        self.harness.robot.state = "idle"
        self.harness.feed(error(110))

        with self.assertLogs("watcher.detector", "INFO") as logs:
            for _ in range(MAX_TRIES + 2):
                self.harness.wait(RESUME_DELAY)
        self.harness.feed(error(110))

        self.assertEqual(self.harness.types(), ["error", "not_resumed"])
        self.assertEqual(self.harness.data()["code"], "110")
        self.assertEqual(self.harness.resumed, [])
        self.assertTrue(any("state=idle trigger=workComplete motion=None id=None" in line for line in logs.output))

    def test_given_a_not_resumed_push_when_a_new_code_comes_then_pushed_without_another_reading(self):
        self.harness.feed(cleaning(), error(110))
        self.harness.robot.state = "idle"
        self.harness.wait(RESUME_DELAY)
        reads = self.harness.robot.reads

        self.harness.feed(error(110, 102))
        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "not_resumed", "error"])
        self.assertEqual(self.harness.robot.reads, reads)

    def test_given_a_not_cleaning_robot_when_it_ends_later_then_the_finish_is_still_pushed(self):
        self.harness.feed(cleaning(), error(110))
        self.harness.robot.state = "goCharging"
        self.harness.wait(RESUME_DELAY)

        self.harness.feed(ended())

        self.assertEqual(self.harness.types(), ["error", "not_resumed", "finished"])

    def test_given_a_late_clean_report_after_a_finished_job_when_an_error_comes_then_pushed_and_not_resumed(self):
        self.harness.feed(cleaning(), ended(), ended("idle"), cleaning(), error(110))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["finished", "error"])
        self.assertEqual(self.harness.robot.reads, 0)
        self.assertEqual(self.harness.resumed, [])

    def test_given_a_late_clean_report_after_a_stop_when_an_error_comes_then_no_resume(self):
        self.harness.feed(cleaning(), ended(trigger="app"), ended("idle"), cleaning(), error(110))
        self.harness.robot.state = "idle"

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])

    def test_given_stats_after_a_stop_when_an_error_comes_then_pushed_and_not_resumed(self):
        self.harness.feed(cleaning(), stats(), ended(trigger="app"), ended("idle"), stats(), error(110))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error"])
        self.assertEqual(self.harness.robot.reads, 0)
        self.assertEqual(self.harness.resumed, [])

    def test_given_the_robot_runs_another_job_when_the_wait_ends_then_not_resumed_and_the_owner_is_told(self):
        self.harness.feed(cleaning(), error(105))
        self.harness.robot.cid = "job-7"

        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])
        self.assertEqual(self.harness.types(), ["error", "not_resumed"])
        self.assertEqual(self.harness.robot.reads, 1)

        self.harness.feed(error(105, 102))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "not_resumed", "error"])
        self.assertEqual(self.harness.robot.reads, 1)

    def test_given_the_robot_is_working_when_the_wait_ends_then_no_resume_and_the_error_is_over(self):
        self.harness.feed(cleaning(), error(105))
        self.harness.robot.motion = "working"

        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])
        self.assertEqual(self.harness.types(), ["error"])

    def test_given_the_robot_unread_once_when_the_next_tick_comes_then_it_is_read_and_resumed_on_try_one(self):
        self.harness.feed(cleaning(), error(105))
        self.harness.robot.failing_reads = 1

        self.harness.wait(RESUME_DELAY)
        self.assertEqual(self.harness.resumed, [])
        self.harness.wait(5)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.data()["try"], "1")

    def test_given_the_robot_never_read_when_the_job_falls_silent_then_the_reads_stop(self):
        self.harness.feed(cleaning(), error(105))
        self.harness.robot.reads_fail = True
        for _ in range(JOB_SILENCE // 5):
            self.harness.wait(5)
        reads = self.harness.robot.reads

        self.harness.wait(5)
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.robot.reads, reads)
        self.assertEqual(self.harness.resumed, [])

    def test_given_a_job_first_seen_in_its_stats_when_stuck_then_the_robots_job_id_is_taken_and_it_is_resumed(self):
        self.harness.feed(stats(), error(105))

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])

    def test_given_a_job_first_seen_in_its_stats_when_the_robot_names_a_finished_job_then_no_resume(self):
        self.harness.feed(cleaning("job-2"), ended(), ended("idle"))
        self.harness.underTest._detector._last_state = None
        self.harness.feed(stats(start="1700000900"), error(105))

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])

    def test_given_a_check_in_flight_when_a_new_code_comes_then_the_next_try_still_waits_five_minutes_after_the_resume(self):
        self.harness.feed(cleaning(), error(105))
        self.harness.now += RESUME_DELAY
        self.harness.underTest.tick()

        self.harness.underTest.report("onError", ROBOT, {"code": [105, 102]})
        self.harness.now += 200
        self.harness.underTest.drain()
        for _ in range(RESUME_DELAY // 5 - 1):
            self.harness.wait(5)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.types(), ["error", "error", "resumed"])
        self.harness.wait(5)
        self.assertEqual(len(self.harness.resumed), 2)

    def test_given_a_reading_that_raises_when_checked_then_the_check_is_reported_and_tried_again(self):
        self.harness.feed(cleaning(), error(105))
        runner = self.harness.underTest
        real = runner._read
        calls = []

        def raising_once(read, robot):
            calls.append(read)
            if len(calls) == 1:
                raise RuntimeError("unexpected")
            return real(read, robot)

        runner._read = raising_once
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(5)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])


class LowBatteryTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()
        self.harness.feed(cleaning(), stats())

    def test_given_a_low_battery_error_when_the_waits_pass_then_only_the_error_push(self):
        for code in (101, 115):
            with self.subTest(code=code):
                self.harness = Harness()
                self.harness.feed(cleaning(), error(code))

                for _ in range(MAX_TRIES + 2):
                    self.harness.wait(RESUME_DELAY)

                self.assertEqual(self.harness.types(), ["error"])
                self.assertEqual(self.harness.resumed, [])
                self.assertEqual(self.harness.robot.reads, 0)

    def test_given_a_low_battery_error_after_another_when_the_wait_ends_then_no_resume(self):
        self.harness.feed(error(105))
        self.harness.wait(100)
        self.harness.feed(error(105, 101))

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "error"])
        self.assertEqual(self.harness.resumed, [])

    def test_given_another_error_under_20_percent_when_the_wait_ends_then_a_battery_push_and_no_resume(self):
        self.harness.robot.level = MIN_BATTERY - 1
        self.harness.feed(error(105))

        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])
        self.assertEqual(self.harness.types(), ["error", "low_battery"])
        self.assertEqual((self.harness.data()["code"], self.harness.data()["battery"]), ("105", str(MIN_BATTERY - 1)))

    def test_given_a_battery_push_when_a_second_code_comes_then_it_is_pushed_too(self):
        self.harness.robot.level = MIN_BATTERY - 1
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)

        self.harness.feed(error(105, 102))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "low_battery", "error"])
        self.assertEqual(self.harness.data()["code"], "102")
        self.assertEqual(self.harness.resumed, [])

    def test_given_another_error_at_20_percent_when_the_wait_ends_then_resumed(self):
        self.harness.robot.level = MIN_BATTERY
        self.harness.feed(error(105))

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])


class DockingTest(unittest.TestCase):
    """A robot stuck on its way back to the dock is sent home again, under the resume's rules."""

    def setUp(self):
        self.harness = Harness()
        self.harness.robot.state = "goCharging"
        self.harness.feed(cleaning(), stats(), homing(), error(102))

    def test_given_a_finished_job_stuck_on_its_way_home_when_five_minutes_pass_then_sent_home_once(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(5)

        self.assertEqual(self.harness.robot.sent_home, [list(ROBOT)])
        self.assertEqual(self.harness.resumed, [])
        self.assertEqual(self.harness.types(), ["finished", "error", "docking"])
        self.assertEqual(
            (self.harness.data()["job"], self.harness.data()["try"], self.harness.data()["tries"]),
            ("job-2", "1", str(MAX_TRIES)),
        )

    def test_given_it_stays_stuck_when_both_tries_are_used_then_it_gives_up_once(self):
        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.robot.sent_home), MAX_TRIES)
        self.assertEqual(self.harness.types(), ["finished", "error", "docking", "docking", "gave_up"])

    def test_given_it_docked_when_the_wait_ends_then_not_sent_home(self):
        self.harness.feed(ended("idle"))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.robot.sent_home, [])
        self.assertEqual(self.harness.robot.reads, 0)

    def test_given_the_robot_reads_as_idle_or_not_paused_when_the_wait_ends_then_not_resumed(self):
        for state, motion in (("idle", "pause"), ("goCharging", "goCharging")):
            with self.subTest(state=state, motion=motion):
                self.setUp()
                self.harness.robot.state = state
                self.harness.robot.motion = motion

                self.harness.wait(RESUME_DELAY)

                self.assertEqual(self.harness.robot.sent_home, [])
                self.assertEqual(self.harness.types(), ["finished", "error", "not_resumed"])

    def test_given_the_robot_moving_home_again_when_the_wait_ends_then_not_sent_home(self):
        self.harness.robot.motion = "working"

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.robot.sent_home, [])
        self.assertEqual(self.harness.types(), ["finished", "error"])

    def test_given_a_low_battery_when_the_wait_ends_then_a_battery_push_and_not_sent_home(self):
        self.harness.robot.level = MIN_BATTERY - 1

        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.robot.sent_home, [])
        self.assertEqual(self.harness.types(), ["finished", "error", "low_battery"])

    def test_given_stats_while_heading_home_when_they_come_then_no_new_job(self):
        self.harness.feed(stats(start="1700000200"), ended("idle"))

        self.assertEqual(self.harness.types(), ["finished", "error"])

    def test_given_a_job_first_seen_in_its_stats_when_stuck_on_its_way_home_then_the_pushes_keep_its_key(self):
        harness = Harness()
        harness.robot.state = "goCharging"

        harness.feed(stats(), cleaning(), homing(), error(102))
        harness.wait(RESUME_DELAY)

        self.assertEqual(harness.types(), ["finished", "error", "docking"])
        self.assertEqual({p["message"]["data"]["job"] for p in harness.pushes}, {"start:1700000100"})

    def test_given_a_return_ordered_from_the_app_when_stuck_then_sent_home_under_the_jobs_key(self):
        harness = Harness()
        harness.robot.state = "goCharging"
        harness.robot.cid = "job-5"

        harness.feed(homing("job-5", trigger="app"), error(102))
        harness.wait(RESUME_DELAY)

        self.assertEqual(harness.robot.sent_home, [list(ROBOT)])
        self.assertEqual(harness.types(), ["error", "docking"])
        self.assertEqual(harness.data()["job"], "job-5")

    def test_given_the_way_home_naming_another_job_than_the_one_ended_when_stuck_then_sent_home_under_that_job(self):
        harness = Harness()
        harness.robot.state = "goCharging"
        harness.robot.cid = "job-9"

        harness.feed(cleaning(), stats(), homing("job-9"), error(102))
        harness.wait(RESUME_DELAY)

        self.assertEqual(harness.robot.sent_home, [list(ROBOT)])
        self.assertEqual(harness.types(), ["finished", "error", "docking"])
        self.assertEqual([p["message"]["data"]["job"] for p in harness.pushes], ["job-2", "job-9", "job-9"])


class ChargingTest(unittest.TestCase):
    """A robot its getChargeState reads as charging is left to it: never resumed or sent home."""

    def setUp(self):
        self.harness = Harness()
        self.harness.feed(cleaning(), stats())

    def test_given_an_error_on_the_charger_mid_job_when_checked_then_the_error_is_over_without_a_push(self):
        self.harness.robot.on_charger = True
        self.harness.feed(cleaning(motion="goCharging"), cleaning(motion="pause"), error(104))

        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error"])
        self.assertEqual(self.harness.resumed, [])
        self.assertEqual(self.harness.robot.reads, 1)

    def test_given_the_robot_off_its_charger_again_when_it_sticks_then_it_is_resumed_on_try_one(self):
        self.harness.robot.on_charger = True
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)

        self.harness.robot.on_charger = False
        self.harness.feed(cleaning(), error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.types(), ["error", "resumed"])
        self.assertEqual(self.harness.data()["try"], "1")

    def test_given_the_robot_on_its_charger_in_another_state_when_checked_then_the_error_is_over_without_a_push(self):
        self.harness.robot.on_charger = True
        self.harness.robot.state = "idle"
        self.harness.feed(error(105))

        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error"])
        self.assertEqual(self.harness.robot.reads, 1)

    def test_given_a_way_home_stuck_on_the_charger_when_checked_then_not_sent_home(self):
        self.harness.robot.on_charger = True
        self.harness.robot.state = "goCharging"
        self.harness.feed(homing(), error(102))

        for _ in range(MAX_TRIES + 2):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.robot.sent_home, [])
        self.assertEqual(self.harness.types(), ["finished", "error"])

    def test_given_the_robot_unread_for_thirty_minutes_when_checked_then_not_resumed_once(self):
        self.harness.robot.charge_reads_fail = 10**9
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)
        first_read = self.harness.now

        while self.harness.now < first_read + UNREAD_LIMIT - 60:
            self.harness.feed(stats())
            self.harness.wait(60)
        self.assertEqual(self.harness.types(), ["error"])
        for _ in range(12):
            self.harness.feed(stats())
            self.harness.wait(5)

        self.assertEqual(self.harness.types(), ["error", "not_resumed"])
        self.assertEqual(self.harness.data()["code"], "105")
        self.assertEqual(self.harness.resumed, [])

    def test_given_an_unread_error_that_cleared_when_a_new_one_is_unread_then_its_clock_starts_at_its_own_read(self):
        self.harness.robot.charge_reads_fail = 10**9
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)
        first_unread = self.harness.now
        self.harness.wait(5)
        self.harness.feed(error(), error(110))

        while self.harness.now < first_unread + UNREAD_LIMIT + 120:
            self.harness.feed(stats())
            self.harness.wait(60)

        self.assertEqual(self.harness.types(), ["error", "error"])

    def test_given_reads_that_failed_for_a_while_when_one_works_then_the_unread_clock_starts_again(self):
        self.harness.robot.charge_reads_fail = 1
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)
        first_unread = self.harness.now
        self.harness.wait(5)
        self.harness.robot.charge_reads_fail = 10**9

        while self.harness.now < first_unread + UNREAD_LIMIT + 120:
            self.harness.feed(stats())
            self.harness.wait(60)

        self.assertEqual(self.harness.types(), ["error", "resumed"])

    def test_given_the_charge_state_unread_when_checked_then_it_is_read_again_and_not_resumed_meanwhile(self):
        self.harness.robot.charge_reads_fail = 1
        self.harness.feed(error(105))

        self.harness.wait(RESUME_DELAY)
        self.assertEqual(self.harness.resumed, [])
        self.harness.wait(5)

        self.assertEqual(self.harness.robot.reads, 2)
        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.data()["try"], "1")


class MissedStartTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()
        self.harness.feed(cleaning(), stats(), ended(), ended("idle"))

    def test_given_a_new_jobs_clean_report_missed_when_its_stats_come_then_it_is_followed(self):
        self.harness.feed(stats(area=7, start="1700009000"), error(105))
        self.harness.robot.cid = "job-3"
        self.harness.wait(RESUME_DELAY)
        self.harness.feed(ended())

        self.assertEqual(self.harness.types(), ["finished", "error", "resumed", "finished"])
        self.assertEqual(self.harness.data()["area_m2"], "7")

    def test_given_stats_of_the_job_that_ended_when_they_come_then_ignored(self):
        self.harness.feed(stats(), error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["finished", "error"])
        self.assertEqual(self.harness.robot.reads, 0)

    def test_given_a_job_that_had_no_start_when_stats_come_then_only_those_begun_after_its_end_start_a_job(self):
        for offset, reads in ((60, 1), (-60, 0)):
            with self.subTest(offset=offset):
                harness = Harness()
                harness.feed(cleaning(), ended(trigger="app"), ended("idle"))

                harness.feed(stats(start=str(int(harness.now) + offset)), error(105))
                harness.wait(RESUME_DELAY)

                self.assertEqual(harness.robot.reads, reads)

    def test_given_stats_without_a_start_after_the_end_when_they_come_then_ignored(self):
        self.harness.feed(("onStats", {"area": 9, "time": 60}), ended())

        self.assertEqual(self.harness.types(), ["finished"])


class StoreTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.path = Path(self.directory.name) / "state.json"
        self.underTest = Store(str(self.path))

    def tearDown(self):
        self.directory.cleanup()

    def test_given_a_saved_state_when_loaded_from_the_file_then_it_is_the_same(self):
        self.assertEqual(self.underTest.load(), {})

        self.underTest.save({"job": None, "done": ["job-1"]})

        self.assertEqual(Store(str(self.path)).load(), {"job": None, "done": ["job-1"]})
        self.assertEqual(os.listdir(self.directory.name), ["state.json"])

    def test_given_a_corrupt_or_foreign_file_when_loaded_then_starts_empty_and_logs_it(self):
        for content in ("{not json", "[1, 2]", "\udcff"):
            with self.subTest(content=content):
                self.path.write_bytes(content.encode("utf-8", "surrogateescape"))

                with self.assertLogs("watcher.detector", "WARNING"):
                    self.assertEqual(self.underTest.load(), {})

    def test_given_a_corrupt_file_when_the_detector_starts_then_it_follows_new_jobs(self):
        self.path.write_text("{not json")
        harness = Harness(store=self.underTest)

        harness.feed(cleaning(), ended())

        self.assertEqual(harness.types(), ["finished"])

    def test_given_a_write_that_fails_when_saved_then_no_temporary_file_is_left(self):
        with mock.patch("detector.os.replace", side_effect=OSError("disk full")):
            with self.assertRaises(OSError):
                self.underTest.save({"job": None})

        self.assertEqual(os.listdir(self.directory.name), [])


if __name__ == "__main__":
    unittest.main()
