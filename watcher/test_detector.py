import json
import tempfile
import unittest
from pathlib import Path

from detector import MAX_TRIES, RESUME_DELAY, Detector, Store

ROBOT = ("robot-1", "class-1", "res-1")
FIXTURE = json.loads((Path(__file__).parent / "fixtures" / "finished_clean.json").read_text())


class MemoryStore:
    def __init__(self):
        self.state = {}

    def load(self):
        return json.loads(json.dumps(self.state))

    def save(self, state):
        self.state = json.loads(json.dumps(state))


def cleaning(cid="job-2", motion="working", trigger="app"):
    return "onCleanInfo_V2", {"trigger": trigger, "state": "clean", "cleanState": {"cid": cid, "motionState": motion}}


def ended(state="goCharging", trigger="workComplete"):
    return "onCleanInfo_V2", {"trigger": trigger, "state": state}


def stats(area=5, seconds=600, start="1700000100"):
    return "onStats", {"area": area, "time": seconds, "start": start}


def error(*codes):
    return "onError", {"code": list(codes) or [0]}


class Harness:
    def __init__(self, store=None):
        self.now = 1_000_000.0
        self.store = store or MemoryStore()
        self.pushes = []
        self.resumed = []
        self.underTest = self.start()

    def start(self):
        return Detector(self.store, self.pushes.append, self.resumed.append, lambda: self.now)

    def restart(self):
        self.underTest = self.start()

    def feed(self, *reports):
        for event, data in reports:
            self.underTest.report(event, ROBOT, data)

    def wait(self, seconds):
        self.now += seconds
        self.underTest.tick()

    def types(self):
        return [p["message"]["data"]["type"] for p in self.pushes]

    def data(self, index=-1):
        return self.pushes[index]["message"]["data"]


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
        self.assertEqual((data["job"], data["area_m2"], data["seconds"]), ("job-1", "3", "779"))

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

    def test_given_an_error_that_cleared_when_it_comes_back_then_pushed_again(self):
        self.harness.feed(error(105), error(), error(105))

        self.assertEqual(self.harness.types(), ["error", "error"])

    def test_given_two_codes_when_reported_then_one_push_per_code(self):
        self.harness.feed(error(105, 102))

        self.assertEqual([p["message"]["data"]["code"] for p in self.harness.pushes], ["105", "102"])

    def test_given_no_job_when_an_error_comes_then_no_push(self):
        self.harness.feed(ended(), error(105))

        self.assertEqual(self.harness.types(), ["finished"])

    def test_given_no_error_when_code_zero_comes_then_no_push(self):
        self.harness.feed(error())

        self.assertEqual(self.harness.pushes, [])


class ResumeTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness()
        self.harness.feed(cleaning(), stats(), error(105))

    def test_given_an_error_when_five_minutes_pass_then_the_job_is_resumed_once(self):
        self.harness.wait(RESUME_DELAY - 1)
        self.assertEqual(self.harness.resumed, [])

        self.harness.wait(1)
        self.harness.wait(1)

        self.assertEqual(self.harness.resumed, [list(ROBOT)])
        self.assertEqual(self.harness.types(), ["error", "resumed"])
        self.assertEqual((self.harness.data()["try"], self.harness.data()["tries"]), ("1", str(MAX_TRIES)))

    def test_given_a_job_still_stuck_when_both_tries_fail_then_it_gives_up_once(self):
        for _ in range(4):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.resumed), MAX_TRIES)
        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up"])

    def test_given_the_job_works_again_when_the_wait_ends_then_no_resume(self):
        self.harness.wait(100)
        self.harness.feed(cleaning())
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.resumed, [])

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
        self.harness.feed(cleaning())
        self.harness.wait(60)
        self.harness.feed(error(105))
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.resumed), 2)
        self.assertEqual(self.harness.types(), ["error", "resumed", "error", "resumed"])

    def test_given_both_tries_used_when_the_robot_sticks_again_then_it_gives_up_at_once(self):
        for _ in range(2):
            self.harness.wait(RESUME_DELAY)
            self.harness.feed(cleaning())
            self.harness.feed(error(105))

        self.assertEqual(self.harness.types(), ["error", "resumed", "error", "resumed", "gave_up"])
        self.harness.wait(RESUME_DELAY)
        self.assertEqual(len(self.harness.resumed), 2)

    def test_given_a_restart_after_one_try_when_still_stuck_then_only_one_more_try(self):
        self.harness.wait(RESUME_DELAY)
        self.harness.restart()
        self.harness.wait(RESUME_DELAY)
        self.harness.wait(RESUME_DELAY)

        self.assertEqual(len(self.harness.resumed), 2)
        self.assertEqual(self.harness.types()[-1], "gave_up")

    def test_given_a_resume_call_that_fails_when_tried_then_the_try_still_counts(self):
        def failing(robot):
            raise OSError("unreachable")

        self.harness.underTest._resume = failing
        for _ in range(4):
            self.harness.wait(RESUME_DELAY)

        self.assertEqual(self.harness.types(), ["error", "resumed", "resumed", "gave_up"])


class StoreTest(unittest.TestCase):
    def test_given_a_saved_state_when_loaded_from_the_file_then_it_is_the_same(self):
        with tempfile.TemporaryDirectory() as directory:
            underTest = Store(str(Path(directory) / "state.json"))
            self.assertEqual(underTest.load(), {})

            underTest.save({"job": None, "done": ["job-1"]})

            self.assertEqual(Store(str(Path(directory) / "state.json")).load(), {"job": None, "done": ["job-1"]})


if __name__ == "__main__":
    unittest.main()
