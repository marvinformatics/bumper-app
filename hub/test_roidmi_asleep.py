import tempfile
import unittest
from pathlib import Path

import errors
import miot
import roidmi

START = 1766318400


def reading(state, task, area=None, seconds=None, error=0):
    return {"state": state, "task": task, "error": error, "battery": 69, "charging": 2, "area": area, "seconds": seconds}


CLEANING = reading(roidmi.CLEANING, 1, area=5, seconds=400)
PAUSED = reading(roidmi.PAUSED, 1, area=9, seconds=696)
ASLEEP = reading(roidmi.SLEEPING, 0, area=9, seconds=696)
DOCKED = reading(roidmi.CHARGING, 0)


class PatchyRobot:
    def __init__(self, answer):
        self.answer = answer
        self.reads = 0

    def read(self, names, tries=roidmi.READ_TRIES):
        self.reads += 1
        if self.reads % 4 == 0:
            raise errors.unreachable("the robot didn't answer")
        return dict(self.answer)


class AsleepTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "roidmi.json"
        self.now = START
        self.sent = []
        self.underTest = self.watch()

    def watch(self):
        return roidmi.Watch("roidmi-1", self.path, self.sent.append, True, clock=lambda: self.now)

    def feed(self, *readings, minutes=0, watch=None):
        for r in readings:
            self.now += minutes * 60 or roidmi.POLL_SECONDS
            self.sent += (watch or self.underTest).observe(r)

    def pushed(self):
        return [(m["message"]["data"]["type"], m["message"]["data"]["job"]) for m in self.sent]

    def asleep_after_a_pause(self):
        self.feed(CLEANING)
        self.feed(PAUSED, minutes=12)
        self.feed(ASLEEP, minutes=10)

    def test_given_a_paused_clean_off_the_dock_when_the_robot_falls_asleep_then_no_finished(self):
        self.asleep_after_a_pause()

        self.feed(*[ASLEEP] * 240)

        self.assertEqual(self.pushed(), [])

    def test_given_a_robot_asleep_after_a_pause_when_resumed_and_docked_then_one_finished_for_the_same_job(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.CLEANING, 1, area=12, seconds=900), reading(roidmi.RETURNING, 0), DOCKED)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])
        self.assertEqual(self.sent[0]["message"]["data"]["area_m2"], "12")

    def test_given_a_robot_asleep_after_a_pause_when_carried_to_the_dock_then_the_job_ends_as_before(self):
        self.asleep_after_a_pause()

        self.feed(DOCKED)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_robot_asleep_after_a_pause_when_a_new_clean_starts_then_it_is_a_new_job_and_only_it_finishes(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.CLEANING, 1, area=1, seconds=30))
        new = str(self.now)
        self.feed(reading(roidmi.RETURNING, 0, area=3, seconds=200), DOCKED)

        self.assertEqual(self.pushed(), [("finished", new)])

    def test_given_a_robot_asleep_after_a_pause_when_stopped_from_the_app_then_the_job_ends_with_no_finished(self):
        self.asleep_after_a_pause()

        self.underTest.stopped_by_app()
        self.feed(ASLEEP, DOCKED, CLEANING, DOCKED)

        self.assertEqual(self.pushed(), [("finished", str(START + 4 * 15 + 22 * 60))])

    def test_given_a_clean_that_finishes_off_the_dock_when_it_then_falls_asleep_then_one_finished(self):
        self.feed(CLEANING, reading(roidmi.IDLE, 0, area=9, seconds=696))

        self.feed(*[ASLEEP] * 3, minutes=10)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_clean_when_it_falls_asleep_between_polls_without_a_pause_then_one_finished(self):
        self.feed(CLEANING)

        self.feed(ASLEEP, ASLEEP)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_hub_restart_while_paused_when_the_robot_falls_asleep_then_no_finished_and_the_job_is_kept(self):
        self.feed(CLEANING)
        self.feed(PAUSED, minutes=12)

        restarted = self.watch()
        self.feed(ASLEEP, minutes=10, watch=restarted)
        self.feed(*[ASLEEP] * 4, watch=restarted)
        asleep = self.pushed()
        self.feed(DOCKED, watch=restarted)

        self.assertEqual((asleep, self.pushed()), ([], [("finished", str(START + 15))]))

    def test_given_a_hub_restart_while_asleep_after_a_pause_when_polled_then_no_finished_and_the_job_is_kept(self):
        self.asleep_after_a_pause()

        restarted = self.watch()
        self.feed(*[ASLEEP] * 4, reading(roidmi.CLEANING, 1, seconds=720), DOCKED, watch=restarted)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_robot_asleep_after_a_pause_when_it_answers_three_polls_in_four_then_no_unreachable(self):
        self.asleep_after_a_pause()
        robot = PatchyRobot(ASLEEP)

        for _ in range(4 * 60 * 4):
            self.now += roidmi.POLL_SECONDS
            self.underTest.tick(robot, miot.Gate())

        self.assertEqual(self.pushed(), [])
