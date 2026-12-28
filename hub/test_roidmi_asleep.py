import json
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
    def __init__(self, answer, every=4):
        self.answer = answer
        self.every = every
        self.reads = 0

    def read(self, names, tries=roidmi.READ_TRIES):
        self.reads += 1
        if self.answer is None or self.reads % self.every == 0:
            raise errors.unreachable("the robot didn't answer")
        return dict(self.answer)


class AsleepTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "roidmi.json"
        self.now = START
        self.sent = []
        self.failing = 0
        self.failing_unreachable = False
        self.tries = []
        self.underTest = self.watch()

    def watch(self, tracker=None):
        return roidmi.Watch("roidmi-1", self.path, self.send, True, clock=lambda: self.now, tracker=tracker)

    def send(self, message):
        data = message["message"]["data"]
        self.tries.append((data["type"], data["at"], self.now))
        if self.failing and data["type"] == "reachable" or self.failing_unreachable and data["type"] == "unreachable":
            self.failing -= data["type"] == "reachable"
            raise OSError("FCM is down")
        self.sent.append(message)

    def reachable_tries(self):
        return [(at, when) for kind, at, when in self.tries if kind == "reachable"]

    def split_with_reachable_failing(self, failing):
        self.asleep_after_a_pause()
        self.tick(None, polls=45)
        self.failing = failing
        self.tick(reading(roidmi.CLEANING, 1, area=1, seconds=30), every=1000)

    def feed(self, *readings, minutes=0, watch=None):
        for r in readings:
            self.now += minutes * 60 or roidmi.POLL_SECONDS
            self.sent += (watch or self.underTest).observe(r)

    def tick(self, answer, polls=1, every=4):
        robot = PatchyRobot(answer, every)
        for _ in range(polls):
            self.now += roidmi.POLL_SECONDS
            self.underTest.tick(robot, miot.Gate())

    def pushed(self):
        return [(m["message"]["data"]["type"], m["message"]["data"]["job"]) for m in self.sent]

    def saved_job(self):
        return json.loads(self.path.read_text())["job"]

    def asleep_after_a_pause(self):
        self.feed(CLEANING)
        self.feed(PAUSED, minutes=12)
        self.feed(ASLEEP, minutes=10)

    def test_given_a_robot_asleep_after_a_pause_when_it_wakes_idle_then_no_finished(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.IDLE, 0, area=9, seconds=696), ASLEEP, reading(roidmi.IDLE, 0))

        self.assertEqual(self.pushed(), [])

    def test_given_a_robot_asleep_then_idle_when_resumed_and_docked_then_one_finished_for_the_same_job(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.IDLE, 0, area=9, seconds=696), reading(roidmi.CLEANING, 1, area=12, seconds=900), DOCKED)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_paused_clean_when_it_turns_idle_without_sleeping_then_it_ends_as_before(self):
        self.feed(CLEANING, PAUSED, reading(roidmi.IDLE, 0, area=9, seconds=696))

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_pause_on_the_way_home_when_the_robot_falls_asleep_then_no_finished(self):
        self.feed(CLEANING, reading(roidmi.RETURN_PAUSED, 1, area=9, seconds=696))

        self.feed(*[ASLEEP] * 4, minutes=10)

        self.assertEqual(self.pushed(), [])

    def test_given_a_paused_clean_stopped_from_the_app_when_the_robot_falls_asleep_then_the_job_closes_there(self):
        self.feed(CLEANING, PAUSED)
        self.underTest.stopped_by_app()

        self.feed(ASLEEP, minutes=10)

        self.assertEqual((self.saved_job(), self.pushed()), (None, []))

    def test_given_a_pause_then_a_resume_when_the_robot_falls_asleep_between_polls_then_one_finished(self):
        self.feed(CLEANING, PAUSED, reading(roidmi.CLEANING, 1, area=9, seconds=720), reading(roidmi.CLEANING, 1, area=10, seconds=760))

        self.feed(ASLEEP, ASLEEP)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_pause_with_an_error_open_when_the_robot_falls_asleep_with_it_then_the_job_closes_with_only_the_error(self):
        self.feed(CLEANING, reading(roidmi.PAUSED, 1, area=9, seconds=696, error=5))

        self.feed(reading(roidmi.SLEEPING, 0, area=9, seconds=696, error=5), minutes=10)
        closed = self.saved_job()
        self.feed(ASLEEP, DOCKED)

        self.assertEqual((closed, self.pushed()), (None, [("error", str(START + 15))]))

    def test_given_a_robot_asleep_after_a_pause_when_the_new_clean_shows_first_with_the_old_time_then_it_is_still_a_new_job(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.CLEANING, 1, area=9, seconds=696), reading(roidmi.CLEANING, 1))
        self.feed(reading(roidmi.CLEANING, 1, area=1, seconds=15))
        new = str(self.now)
        self.feed(reading(roidmi.RETURNING, 0, area=3, seconds=200), DOCKED)

        self.assertEqual(self.pushed(), [("finished", new)])

    def test_given_a_sleeping_robot_reporting_no_clean_time_when_a_new_clean_starts_then_it_is_a_new_job(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.SLEEPING, 0, area=0, seconds=0), reading(roidmi.CLEANING, 1, area=1, seconds=15))
        new = str(self.now)
        self.feed(DOCKED)

        self.assertEqual(self.pushed(), [("finished", new)])

    def test_given_a_sleeping_robot_reporting_no_clean_time_when_docked_then_finished_keeps_the_figures_from_before_the_sleep(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.SLEEPING, 0, area=0, seconds=0), DOCKED)

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("9", "696")])

    def test_given_a_robot_asleep_after_a_pause_when_resumed_with_the_old_time_first_then_it_is_never_split(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.CLEANING, 1, area=9, seconds=696), reading(roidmi.CLEANING, 1), reading(roidmi.CLEANING, 1, area=10, seconds=720))
        self.feed(reading(roidmi.CLEANING, 1, area=11, seconds=300), DOCKED)

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_an_error_in_the_old_job_when_a_new_clean_after_the_sleep_hits_the_same_code_then_it_is_sent_for_the_new_job(self):
        self.feed(CLEANING, reading(roidmi.PAUSED, 1, area=9, seconds=696, error=5), PAUSED)
        self.feed(ASLEEP, minutes=10)

        self.feed(reading(roidmi.CLEANING, 1, area=9, seconds=696), reading(roidmi.CLEANING, 1, area=1, seconds=15))
        new = str(self.now)
        self.feed(reading(roidmi.FAULT, 1, area=3, seconds=200, error=5))

        self.assertEqual(self.pushed(), [("error", str(START + 15)), ("error", new)])

    def test_given_an_unreachable_sent_while_asleep_when_a_new_clean_answers_then_the_old_job_gets_reachable_ended_once(self):
        self.asleep_after_a_pause()
        self.tick(None, polls=45)

        self.tick(reading(roidmi.CLEANING, 1, area=1, seconds=30), polls=3, every=1000)
        new = str(self.now - 30)
        self.tick(DOCKED, every=1000)

        data = [m["message"]["data"] for m in self.sent]
        self.assertEqual(self.pushed(), [("unreachable", str(START + 15)), ("reachable", str(START + 15)), ("finished", new)])
        self.assertEqual(data[1]["ended"], "true")

    def test_given_the_old_jobs_reachable_failing_when_its_job_is_gone_then_it_is_sent_again_until_delivered_once(self):
        self.asleep_after_a_pause()
        self.tick(None, polls=45)
        self.failing = 2

        self.tick(reading(roidmi.CLEANING, 1, area=1, seconds=30), polls=40, every=1000)

        self.assertEqual([t for t, _ in self.pushed()], ["unreachable", "reachable"])
        self.assertEqual((self.failing, self.sent[1]["message"]["data"]["job"]), (0, str(START + 15)))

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

    def test_given_a_failed_reachable_when_the_hub_restarts_then_it_is_still_sent(self):
        self.split_with_reachable_failing(1)

        self.underTest = self.watch()
        self.tick(reading(roidmi.CLEANING, 1, area=2, seconds=60), polls=4, every=1000)

        self.assertEqual([t for t, _ in self.pushed()], ["unreachable", "reachable"])

    def test_given_a_failed_reachable_when_retried_then_the_tries_wait_30_s_then_doubling_gaps(self):
        self.split_with_reachable_failing(3)

        self.tick(reading(roidmi.CLEANING, 1, area=2, seconds=60), polls=40, every=1000)

        [first, *rest] = [when for _, when in self.reachable_tries()]
        self.assertEqual([when - first for when in rest], [30, 90, 210])

    def test_given_a_reachable_that_always_fails_when_retried_then_it_is_tried_8_times_in_all(self):
        self.split_with_reachable_failing(1000)

        self.tick(reading(roidmi.CLEANING, 1, area=2, seconds=60), polls=4 * 60 * 6, every=1000)

        self.assertEqual(len(self.reachable_tries()), roidmi.UNREACHABLE_TRIES)

    def test_given_a_failed_reachable_when_the_tracker_isnt_read_yet_after_a_restart_then_it_still_goes(self):
        self.split_with_reachable_failing(1)

        self.underTest = self.watch(tracker=UnreadTracker())
        self.tick(None, polls=4)

        self.assertEqual([t for t, _ in self.pushed()], ["unreachable", "reachable"])

    def test_given_an_unreachable_that_never_went_when_a_new_clean_closes_the_old_job_then_no_reachable(self):
        self.asleep_after_a_pause()
        self.failing_unreachable = True
        self.tick(None, polls=45)

        self.tick(reading(roidmi.CLEANING, 1, area=1, seconds=30), polls=3, every=1000)

        self.assertEqual({kind for kind, _, _ in self.tries}, {"unreachable"})

    def test_given_a_reachable_that_failed_6_times_when_a_later_silence_sends_another_then_the_new_one_gets_its_own_8_tries(self):
        self.failing = 1000
        self.feed(CLEANING)
        self.tick(None, polls=45)
        self.tick(CLEANING, polls=67, every=1000)
        first = {at for at, _ in self.reachable_tries()}
        self.tick(None, polls=45)

        self.tick(CLEANING, polls=4 * 60 * 6, every=1000)

        later = [at for at, _ in self.reachable_tries() if at not in first]
        self.assertEqual((len(self.reachable_tries()) - len(later), len(later)), (6, roidmi.UNREACHABLE_TRIES))

    def test_given_a_malformed_owed_reachable_in_the_state_file_when_polled_then_it_is_left_out_and_the_good_one_goes(self):
        good = {"job": "1766318415", "ended": True, "at": START, "tries": 1, "next_at": START}
        self.path.write_text(json.dumps({"job": None, "owed": [{}, {"job": "x"}, good]}))
        self.underTest = self.watch()

        self.tick(DOCKED, polls=2, every=1000)

        self.assertEqual(self.pushed(), [("reachable", "1766318415")])

    def test_given_a_robot_asleep_after_a_pause_when_the_dock_reads_no_area_and_no_time_then_finished_keeps_the_figures_from_before_the_sleep(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.CHARGING, 0, area=0, seconds=0))

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("9", "696")])

    def test_given_a_robot_asleep_after_a_pause_when_it_resumes_unseen_and_docks_with_more_then_finished_has_the_dock_figures(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.CHARGING, 0, area=20, seconds=1500))

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("20", "1500")])

    def test_given_a_robot_asleep_after_a_pause_when_it_goes_home_and_docks_reading_no_area_and_no_time_then_finished_keeps_the_figures_from_before_the_sleep(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.RETURNING, 0, area=0, seconds=0), reading(roidmi.CHARGING, 0, area=0, seconds=0))

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("9", "696")])

    def test_given_a_robot_in_its_fault_state_when_it_is_docked_after_missed_polls_then_finished_still_goes(self):
        self.feed(CLEANING, *[reading(roidmi.FAULT, 1, area=9, seconds=696, error=5)] * 4)

        self.feed(reading(roidmi.CHARGING, 0, area=9, seconds=696), minutes=8)

        self.assertEqual(self.pushed(), [("error", str(START + 15)), ("finished", str(START + 15))])

    def test_given_a_robot_in_its_fault_state_when_it_turns_idle_after_missed_polls_then_finished_still_goes(self):
        self.feed(CLEANING, *[reading(roidmi.FAULT, 1, area=9, seconds=696, error=5)] * 4)

        self.feed(reading(roidmi.IDLE, 0, area=9, seconds=696), minutes=8)

        self.assertEqual(self.pushed(), [("error", str(START + 15)), ("finished", str(START + 15))])

    def test_given_a_robot_stuck_in_its_fault_state_when_it_falls_asleep_with_the_error_cleared_then_no_finished(self):
        self.feed(CLEANING, *[reading(roidmi.FAULT, 1, area=9, seconds=696, error=5)] * 40)

        self.feed(ASLEEP, minutes=10)
        self.feed(DOCKED)

        self.assertEqual(self.pushed(), [("error", str(START + 15))])

    def test_given_a_fault_that_is_cleared_and_resumed_when_the_clean_docks_then_finished_still_goes(self):
        self.feed(CLEANING, reading(roidmi.FAULT, 1, area=9, seconds=696, error=5), reading(roidmi.CLEANING, 1, area=10, seconds=720))

        self.feed(reading(roidmi.RETURNING, 0, area=12, seconds=900), DOCKED)

        self.assertEqual(self.pushed(), [("error", str(START + 15)), ("finished", str(START + 15))])

    def test_given_a_fault_that_is_cleared_and_resumed_when_the_robot_falls_asleep_between_polls_then_finished_still_goes(self):
        self.feed(CLEANING, reading(roidmi.FAULT, 1, area=9, seconds=696, error=5), reading(roidmi.CLEANING, 1, area=10, seconds=720))

        self.feed(ASLEEP)

        self.assertEqual(self.pushed(), [("error", str(START + 15)), ("finished", str(START + 15))])

    def test_given_a_job_with_no_clean_time_read_when_it_sleeps_paused_and_docks_with_figures_then_finished_has_them(self):
        self.feed(reading(roidmi.CLEANING, 1), reading(roidmi.PAUSED, 1), ASLEEP_UNTIMED)

        self.feed(reading(roidmi.CHARGING, 0, area=20, seconds=1500))

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("20", "1500")])

    def test_given_a_robot_asleep_after_a_pause_when_it_resumes_unseen_and_goes_home_then_idle_off_the_dock_then_one_finished(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.RETURNING, 0, area=20, seconds=1500), reading(roidmi.IDLE, 0, area=20, seconds=1500))

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])
        self.assertEqual((self.sent[0]["message"]["data"]["area_m2"], self.sent[0]["message"]["data"]["seconds"]), ("20", "1500"))

    def test_given_a_robot_asleep_after_a_pause_when_it_resumes_unseen_goes_home_and_falls_asleep_off_the_dock_then_one_finished(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.RETURNING, 0, area=20, seconds=1500), reading(roidmi.SLEEPING, 0, area=20, seconds=1500))

        self.assertEqual(self.pushed(), [("finished", str(START + 15))])

    def test_given_a_robot_that_resumed_unseen_after_a_sleep_when_it_pauses_again_and_sleeps_then_no_finished_until_docked(self):
        self.asleep_after_a_pause()
        self.feed(reading(roidmi.CLEANING, 1, area=20, seconds=1500), reading(roidmi.PAUSED, 1, area=21, seconds=1560))

        self.feed(reading(roidmi.SLEEPING, 0, area=21, seconds=1560), minutes=10)
        asleep = self.pushed()
        self.feed(reading(roidmi.CHARGING, 0, area=0, seconds=0))

        self.assertEqual((asleep, [(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]]), ([], [("21", "1560")]))

    def test_given_a_pause_last_read_before_its_final_seconds_when_the_robot_sleeps_and_wakes_idle_then_no_finished(self):
        self.feed(CLEANING, reading(roidmi.PAUSED, 1, area=9, seconds=690))

        self.feed(ASLEEP, minutes=10)
        self.feed(reading(roidmi.IDLE, 0, area=9, seconds=696))

        self.assertEqual(self.pushed(), [])

    def test_given_a_robot_that_resumed_and_paused_again_unseen_when_it_sleeps_and_wakes_idle_then_no_finished(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.SLEEPING, 0, area=20, seconds=1500), minutes=30)
        self.feed(reading(roidmi.IDLE, 0, area=20, seconds=1500))

        self.assertEqual(self.pushed(), [])

    def test_given_a_pause_last_read_before_its_final_seconds_when_asleep_for_an_hour_then_the_sleep_is_logged_once(self):
        self.feed(CLEANING, reading(roidmi.PAUSED, 1, area=9, seconds=690))

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.feed(*[ASLEEP] * 240)

        self.assertEqual([sum("fell asleep paused" in line for line in logs.output), sum("resumed after its sleep" in line for line in logs.output)], [1, 0])

    def test_given_a_robot_that_resumed_unseen_and_went_home_when_the_dock_reads_no_area_and_no_time_then_finished_keeps_the_home_figures(self):
        self.asleep_after_a_pause()

        self.feed(reading(roidmi.RETURNING, 0, area=20, seconds=1500), reading(roidmi.CHARGING, 0, area=0, seconds=0))

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("20", "1500")])

    def test_given_a_clean_whose_time_reads_lower_with_the_task_on_when_it_docks_then_finished_has_the_later_figures(self):
        self.feed(reading(roidmi.CLEANING, 1, area=20, seconds=900), reading(roidmi.CLEANING, 1, area=4, seconds=300))

        self.feed(reading(roidmi.RETURNING, 0), DOCKED)

        self.assertEqual([(d["area_m2"], d["seconds"]) for d in [m["message"]["data"] for m in self.sent]], [("4", "300")])

    def test_given_an_area_but_no_clean_time_before_the_sleep_when_the_dock_reads_zeros_then_finished_keeps_the_area(self):
        self.feed(reading(roidmi.CLEANING, 1, area=9), reading(roidmi.PAUSED, 1, area=9), ASLEEP_UNTIMED)

        self.feed(reading(roidmi.CHARGING, 0, area=0, seconds=0))

        self.assertEqual(self.sent[0]["message"]["data"]["area_m2"], "9")


ASLEEP_UNTIMED = reading(roidmi.SLEEPING, 0)


class UnreadTracker:
    def tried(self):
        return False

    def last_post(self):
        return None
