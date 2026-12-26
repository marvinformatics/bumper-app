import base64
import json
import logging
import os
import tempfile
import threading
import time
import unittest
from pathlib import Path
from unittest import mock

import alerts
import ecovacs
import errors
import hub
import miot
import public
import push
import roidmi
import roidmi_map
import roidmi_tracker
from bumper_fake import FakeBumper
from miio_fake import TOKEN, FakeRoidmi, drop, error
from roidmi_map_fake import MAP_ID, synthetic
from roidmi_robot_map import decode_upload
from roidmi_robot_map_fake import grid_map, members, seg_map, upload
from roidmi_tracker_fake import FakeTracker, live_pose, path_and_pos
from names import RoomNames
from phones import Phones

CONTRACT = Path(__file__).resolve().parent.parent / "contract" / "api" / "v1"
NOW = 1766316000


def contract(name):
    return json.loads((CONTRACT / f"{name}.json").read_text())


def docked():
    return {
        (1, 4): "0.0.0_1",
        (2, 1): roidmi.CHARGING,
        (2, 2): 0,
        (2, 4): 2,
        (2, 8): 0,
        (3, 1): 100,
        (3, 2): 1,
        (8, 1): 0,
        (8, 7): 0,
        (8, 8): "never-read",
        (8, 11): 0,
        (8, 19): 0,
        (8, 20): False,
        (13, 5): True,
        (14, 1): 0,
    }


def starts():
    return json.loads((Path(__file__).resolve().parent / "fixtures" / "roidmi_starts.json").read_text())


def effects():
    def start(p):
        p.update({(14, 1): 1, (2, 1): roidmi.CLEANING, (3, 2): 2})

    def stop(p):
        p.update({(14, 1): 0, (2, 1): roidmi.IDLE})

    return {
        (14, 1): start,
        (8, 8): lambda p: p.update({(2, 1): roidmi.PAUSED}),
        (8, 5): lambda p: p.update({(2, 1): roidmi.CLEANING}),
        (8, 10): lambda p: p.update({(2, 1): roidmi.RETURNING}),
        (2, 2): stop,
        (3, 1): lambda p: p.update({(2, 1): roidmi.RETURNING}),
    }


class Harness:
    def __init__(self, test, props=None, clock=lambda: NOW, resumes=False, map_file=None, names=None, map_cleaning=False, tracker=None):
        self.robot = FakeRoidmi(docked() if props is None else props)
        self.robot.effects = effects()
        test.addCleanup(self.robot.close)
        directory = tempfile.TemporaryDirectory()
        test.addCleanup(directory.cleanup)
        self.state = Path(directory.name) / "roidmi.json"
        self.pushes = []
        self.gate = miot.Gate(wait=1.0)
        self.client = miot.Miio("127.0.0.1", TOKEN, miot.MessageIds(Path(directory.name) / "ids.json"), port=self.robot.port, clock=self.robot.clock)
        test.addCleanup(self.client.close)
        self.watch = roidmi.Watch("roidmi-1", self.state, self.pushes.append, True, clock=clock, resumes=resumes)
        self.map_path = Path(directory.name) / "roidmi-map.gz"
        if map_file is not None:
            self.map_path.write_bytes(map_file)
        static_map = roidmi_map.StaticMap(str(self.map_path))
        self.driver = roidmi.Roidmi("roidmi-1", "ROIDMI 1", self.client, self.gate, self.watch, clock=lambda: NOW, static_map=static_map, names=names, map_cleaning=map_cleaning, tracker=tracker)

    def actions(self):
        return [(r["params"]["siid"], r["params"]["aiid"], r["params"]["in"]) for r in self.robot.sent("action")]


class StatusTest(unittest.TestCase):
    def test_given_a_cleaning_robot_when_read_then_matches_the_contract(self):
        props = {**docked(), (2, 1): roidmi.CLEANING, (2, 2): 20, (3, 1): 64, (3, 2): 2, (8, 7): 12, (8, 19): 600, (14, 1): 1}

        self.assertEqual(Harness(self, props).driver.status(), contract("roidmi_status"))

    def test_given_each_state_when_read_then_the_neutral_activity(self):
        harness = Harness(self)
        for state, activity in (
            (1, "idle"),
            (2, "idle"),
            (3, "paused"),
            (4, "cleaning"),
            (5, "returning"),
            (6, "charging"),
            (7, "idle"),
            (8, "unknown"),
            (9, "docked"),
            (10, "unknown"),
            (11, "paused"),
        ):
            with self.subTest(state=state):
                harness.robot.props[(2, 1)] = state
                self.assertEqual(harness.driver.status()["activity"], activity)

    def test_given_each_task_when_read_then_the_clean_mode(self):
        harness = Harness(self)
        for task, mode in ((0, None), (1, "auto"), (9, "auto"), (8, "rooms"), (2, "area"), (4, "spot"), (3, "other"), (10, "other")):
            with self.subTest(task=task):
                harness.robot.props[(14, 1)] = task
                self.assertEqual(harness.driver.status()["clean"]["mode"], mode)

    def test_given_a_docked_robot_when_read_then_charging_with_no_job_figures(self):
        status = Harness(self).driver.status()

        self.assertEqual((status["charging"], status["errors"], status["clean"]), (True, [], {"mode": None, "area_m2": None, "seconds": None}))


class ReadTest(unittest.TestCase):
    def test_given_two_failed_tries_when_read_then_the_third_answers(self):
        harness = Harness(self)
        harness.robot.script = [drop, error(-9999)]

        self.assertEqual(harness.driver.status()["activity"], "charging")
        self.assertEqual(len(harness.robot.sent("get_properties")), 3)
        self.assertEqual(harness.robot.hellos, 2)

    def test_given_three_failed_tries_when_read_then_unreachable(self):
        harness = Harness(self)
        harness.robot.script = [drop, error(-9999), drop]

        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.status()

        self.assertEqual((raised.exception.status, raised.exception.code), (502, "unreachable"))

    def test_given_a_refused_read_when_read_then_refused_without_a_retry(self):
        harness = Harness(self)
        harness.robot.script = [error(-5001, "invalid")]

        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.status()

        self.assertEqual((raised.exception.code, len(harness.robot.sent("get_properties"))), ("refused", 1))

    def test_given_any_call_when_made_then_the_account_property_is_never_read(self):
        harness = Harness(self)

        harness.driver.read_firmware()
        harness.driver.status()
        harness.driver.settings()
        harness.watch.tick(harness.driver, harness.gate)

        self.assertNotIn((8, 8), harness.robot.asked())
        with self.assertRaises(KeyError):
            harness.driver.read(["uid"])
        sent = len(harness.robot.requests)
        with mock.patch.dict(roidmi.PROPERTIES, {"uid": (8, 8)}), self.assertRaises(ValueError):
            harness.driver.read(["battery", "uid"])
        self.assertEqual(len(harness.robot.requests), sent)

    def test_given_the_firmware_when_read_at_start_then_kept_and_shown_in_settings(self):
        harness = Harness(self)
        del harness.robot.props[(1, 4)]
        harness.robot.script = [lambda r: [{"result": [{"did": "1.4", "siid": 1, "piid": 4, "value": "0.0.0_2"}]}]]

        with self.assertLogs("hub.roidmi", "INFO"):
            harness.driver.read_firmware()

        self.assertEqual(harness.driver.settings()["firmware"], "0.0.0_2")

    def configured(self, firmware, reported):
        harness = Harness(self)
        harness.driver = roidmi.Roidmi("roidmi-1", "ROIDMI 1", harness.client, harness.gate, harness.watch, clock=lambda: NOW, configured_firmware=firmware)
        harness.robot.props[(1, 4)] = reported
        with self.assertLogs("hub.roidmi", "INFO"):
            harness.driver.read_firmware()
        return harness.driver.settings()["firmware"]

    def test_given_an_empty_firmware_property_when_read_then_the_configured_firmware_is_used(self):
        self.assertEqual(self.configured("0.0.0_9", ""), "0.0.0_9")

    def test_given_a_reported_firmware_when_read_then_it_wins_over_the_configured_one(self):
        self.assertEqual(self.configured("0.0.0_9", "0.0.0_2"), "0.0.0_2")

    def test_given_neither_firmware_when_read_then_it_stays_unknown(self):
        self.assertIsNone(self.configured("", ""))


class ControlTest(unittest.TestCase):
    def test_given_each_control_when_sent_then_its_action_once_and_the_state_after(self):
        for action, call, activity in (
            ("pause", (8, 8, []), "paused"),
            ("resume", (8, 5, []), "cleaning"),
            ("stop", (2, 2, []), "idle"),
            ("dock", (3, 1, []), "returning"),
        ):
            with self.subTest(action=action):
                harness = Harness(self)
                self.assertEqual(harness.driver.control(action)["activity"], activity)
                self.assertEqual(harness.actions(), [call])

    def test_given_a_whole_home_clean_when_started_then_the_start_action_with_piid_value_inputs(self):
        for double in (False, True):
            with self.subTest(double=double):
                harness = Harness(self, {**docked(), (8, 20): double})

                self.assertEqual(harness.driver.clean({"mode": "auto"})["activity"], "cleaning")
                self.assertEqual(harness.actions(), [(14, 1, starts()["auto"])])
                self.assertNotIn((8, 20), harness.robot.asked())

    def test_given_bare_inputs_when_the_robot_gets_an_action_then_it_drops_it_as_the_real_one_does(self):
        harness = Harness(self)

        harness.client.call("action", {"did": "call-14-1", "siid": 14, "aiid": 1, "in": [1, ""]})

        self.assertEqual(harness.driver.status()["activity"], "charging")

    def test_given_each_control_when_sent_then_its_inputs_stay_empty(self):
        harness = Harness(self, {**docked(), (2, 1): roidmi.CLEANING})
        for action in ("pause", "resume", "stop", "dock"):
            harness.driver.control(action)

        self.assertEqual([ins for _, _, ins in harness.actions()], [[]] * 4)

    def test_given_other_cleans_or_locate_when_asked_then_unsupported_and_nothing_sent(self):
        harness = Harness(self)
        for call in (lambda: harness.driver.clean({"mode": m}) for m in ("rooms", "area", "spot")):
            with self.assertRaises(errors.ApiError) as raised:
                call()
            self.assertEqual(raised.exception.status, 404)
        for action in ("locate", "start"):
            with self.assertRaises(errors.ApiError):
                harness.driver.control(action)
        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.clean({"mode": "edge"})
        self.assertEqual(raised.exception.status, 400)
        self.assertEqual(harness.robot.requests, [])

    def test_given_an_action_with_no_answer_that_took_when_sent_then_the_state_and_no_second_try(self):
        for failure in (drop, error(-9999)):
            with self.subTest(failure=failure):
                harness = Harness(self)
                harness.robot.script = [lambda r, f=failure: (effects()[(8, 8)](harness.robot.props), f(r))[1]]

                self.assertEqual(harness.driver.control("pause")["activity"], "paused")
                self.assertEqual(len(harness.actions()), 1)

    def test_given_an_action_with_no_answer_that_did_not_take_when_sent_then_outcome_unknown_with_the_state(self):
        harness = Harness(self)
        harness.robot.script = [error(-9999)]

        with self.assertLogs("hub.roidmi", "WARNING"):
            with self.assertRaises(errors.ApiError) as raised:
                harness.driver.control("pause")

        self.assertEqual((raised.exception.status, raised.exception.detail), (502, "outcome_unknown"))
        self.assertEqual(raised.exception.body()["activity"], "charging")
        self.assertEqual(len(harness.actions()), 1)

    def test_given_an_action_and_its_check_unanswered_when_sent_then_outcome_unknown(self):
        harness = Harness(self)
        harness.robot.script = [drop, drop, drop, drop]

        with self.assertLogs("hub.roidmi", "WARNING"):
            with self.assertRaises(errors.ApiError) as raised:
                harness.driver.control("dock")

        self.assertEqual((raised.exception.detail, "activity" in raised.exception.body()), ("outcome_unknown", False))

    def test_given_an_action_that_took_and_an_unread_status_after_when_sent_then_success_with_an_unknown_status(self):
        harness = Harness(self)
        harness.robot.script = [lambda r: [None], drop, drop, drop]

        with self.assertLogs("hub.roidmi", "WARNING"):
            status = harness.driver.control("dock")

        self.assertEqual((status["activity"], status["battery"], status["read_at"]), ("unknown", None, NOW))
        self.assertEqual(len(harness.actions()), 1)

    def test_given_a_refused_action_when_sent_then_refused(self):
        for reply in (error(-5001, "bad"), lambda r: [{"result": {"code": -4004}}]):
            with self.subTest(reply=reply):
                harness = Harness(self)
                harness.robot.script = [reply]
                with self.assertRaises(errors.ApiError) as raised:
                    harness.driver.control("stop")
                self.assertEqual((raised.exception.status, raised.exception.code), (409, "refused"))

    def test_given_the_gate_held_when_a_control_waits_too_long_then_busy_and_nothing_sent(self):
        harness = Harness(self)
        harness.gate = harness.driver._gate = miot.Gate(wait=0.05)

        with harness.gate.poll():
            with self.assertRaises(errors.ApiError) as raised:
                harness.driver.control("stop")

        self.assertEqual((raised.exception.status, harness.robot.requests), (503, []))


class SettingsTest(unittest.TestCase):
    def setUp(self):
        self.harness = Harness(self)
        self.harness.driver.firmware = "0.0.0_1"

    def writes(self):
        return [(p["siid"], p["piid"], p["value"]) for r in self.harness.robot.sent("set_properties") for p in r["params"]]

    def test_given_the_robots_settings_when_read_then_matches_the_contract(self):
        self.assertEqual(self.harness.driver.settings(), contract("roidmi_settings"))

    def test_given_the_mop_as_the_robots_int_or_a_bool_when_read_then_attached_only_for_1_or_true(self):
        for value, attached in ((1, True), (0, False), (True, True), (False, False), (2, False), ("1", False), (None, False)):
            with self.subTest(value=value):
                self.harness.robot.props[(8, 1)] = value
                self.assertIs(self.harness.driver.settings()["mop_attached"], attached)

    def test_given_a_patch_when_sent_then_one_write_each_and_the_settings_read_back(self):
        answer = self.harness.driver.patch_settings(contract("roidmi_settings_request"))

        self.assertEqual(self.writes(), [(2, 4, 4), (2, 8, 2), (8, 11, 3), (8, 20, True)])
        self.assertEqual(
            (answer["fan"], answer["mode"], answer["water"], answer["double_clean"]), ("max_plus", "sweep_and_mop", "high", True)
        )

    def test_given_double_clean_as_the_robot_reports_it_when_read_then_a_bool_or_unknown(self):
        for value, shown in ((True, True), (False, False), (1, True), (0, False), (None, None), ("on", None)):
            with self.subTest(value=value):
                self.harness.robot.props[(8, 20)] = value
                self.assertIs(self.harness.driver.settings()["double_clean"], shown)

    def test_given_bad_values_when_patched_then_400_and_nothing_sent(self):
        for change in ({"fan": "turbo"}, {"water": 2}, {"volume": 5}, {"fan": "max", "mode": "wash"}, {"double_clean": 1}, {"double_clean": "on"}, {"fan": True}):
            with self.subTest(change=change):
                with self.assertRaises(errors.ApiError) as raised:
                    self.harness.driver.patch_settings(change)
                self.assertEqual(raised.exception.status, 400)
        self.assertEqual(self.harness.robot.requests, [])

    def test_given_a_write_with_no_answer_that_took_when_patched_then_read_back_and_not_sent_again(self):
        self.harness.robot.script = [lambda r: (self.harness.robot.props.update({(2, 4): 1}), drop(r))[1]]

        with self.assertLogs("hub.roidmi", "WARNING"):
            self.assertEqual(self.harness.driver.patch_settings({"fan": "quiet"})["fan"], "quiet")

        self.assertEqual(self.writes(), [(2, 4, 1)])

    def test_given_a_write_with_no_answer_that_did_not_take_when_patched_then_sent_once_more(self):
        self.harness.robot.script = [error(-9999)]

        with self.assertLogs("hub.roidmi", "WARNING"):
            self.assertEqual(self.harness.driver.patch_settings({"water": "low"})["water"], "low")

        self.assertEqual(self.writes(), [(8, 11, 1), (8, 11, 1)])

    def test_given_both_writes_unconfirmed_when_patched_then_outcome_unknown(self):
        self.harness.robot.script = [error(-9999), drop, error(-9999), drop, drop, drop]

        with self.assertLogs("hub.roidmi", "WARNING"):
            with self.assertRaises(errors.ApiError) as raised:
                self.harness.driver.patch_settings({"mode": "mop"})

        self.assertEqual((raised.exception.status, raised.exception.detail), (502, "outcome_unknown"))
        self.assertEqual(len(self.writes()), 2)

    def test_given_a_refused_write_when_patched_then_refused(self):
        self.harness.robot.script = [lambda r: [{"result": [{"did": "2.4", "siid": 2, "piid": 4, "code": -4004}]}]]

        with self.assertRaises(errors.ApiError) as raised:
            self.harness.driver.patch_settings({"fan": "off"})

        self.assertEqual(raised.exception.code, "refused")

    def test_given_what_step_3_leaves_out_when_asked_then_unsupported(self):
        driver = self.harness.driver
        for call in (driver.consumables, driver.map, driver.positions, driver.zones, driver.schedules):
            with self.assertRaises(errors.ApiError) as raised:
                call()
            self.assertEqual(raised.exception.status, 404)
        for call in (driver.reset_consumable, driver.put_zones, driver.put_schedules):
            with self.assertRaises(errors.ApiError):
                call({})
        with self.assertRaises(errors.ApiError) as raised:
            driver.trace(0)
        self.assertEqual((raised.exception.status, raised.exception.code), (404, "unsupported"))


def reading(state, task, error=0, battery=80, area=None, seconds=None):
    return {"state": state, "task": task, "error": error, "battery": battery, "charging": 2, "area": area, "seconds": seconds}


class WatchTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.path = Path(self.directory.name) / "roidmi.json"
        self.now = NOW
        self.sent = []
        self.underTest = self.watch()

    def watch(self, pushes=True):
        return roidmi.Watch("roidmi-1", self.path, self.sent.append, pushes, clock=lambda: self.now)

    def feed(self, *readings, watch=None):
        messages = []
        for r in readings:
            self.now += roidmi.POLL_SECONDS
            messages += (watch or self.underTest).observe(r)
        return [m["message"]["data"] for m in messages]

    def test_given_a_clean_with_a_mid_job_recharge_when_it_ends_then_one_finished_with_the_last_figures(self):
        data = self.feed(
            reading(roidmi.CLEANING, 1, area=5, seconds=300),
            reading(roidmi.RETURNING, 1),
            reading(roidmi.CHARGING, 1),
            reading(roidmi.CLEANING, 1, area=9, seconds=900),
            reading(roidmi.RETURNING, 0, area=12, seconds=1200),
            reading(roidmi.CHARGING, 0),
        )

        self.assertEqual(data, [{"type": "finished", "job": str(NOW + 15), "area_m2": "12", "seconds": "1200", "at": str(NOW + 90), "robot": "roidmi-1"}])

    def test_given_errors_in_a_job_when_seen_then_each_code_once_and_low_battery_with_the_level(self):
        data = self.feed(
            reading(roidmi.CLEANING, 1),
            reading(roidmi.FAULT, 1, error=20),
            reading(roidmi.FAULT, 1, error=20),
            reading(roidmi.CLEANING, 1),
            reading(roidmi.FAULT, 1, error=1, battery=9),
        )

        self.assertEqual([(d["type"], d["code"]) for d in data], [("error", "20"), ("low_battery", "1")])
        self.assertEqual((data[1]["battery"], data[0]["job"]), ("9", str(NOW + 15)))

    def test_given_a_job_ending_on_an_error_when_it_ends_then_no_finished(self):
        data = self.feed(reading(roidmi.CLEANING, 1), reading(roidmi.IDLE, 0, error=24))

        self.assertEqual([d["type"] for d in data], ["error"])

    def test_given_a_clean_stopped_from_the_app_when_it_ends_then_no_finished(self):
        self.feed(reading(roidmi.CLEANING, 1))
        self.underTest.stopped_by_app()

        self.assertEqual(self.feed(reading(roidmi.IDLE, 0)), [])

    def test_given_an_error_with_no_job_when_it_repeats_then_one_push_until_it_clears(self):
        data = self.feed(reading(roidmi.FAULT, 0, error=3), reading(roidmi.FAULT, 0, error=3), reading(roidmi.IDLE, 0), reading(roidmi.FAULT, 0, error=3))

        self.assertEqual([(d["job"], d["code"]) for d in data], [("robot", "3"), ("robot", "3")])

    def test_given_an_unread_task_state_or_error_mid_job_when_seen_then_the_poll_is_left_out(self):
        for missing in ("task", "state", "error"):
            with self.subTest(missing=missing):
                self.path.unlink(missing_ok=True)
                underTest = self.watch()
                unread = {**reading(roidmi.CHARGING, 0), missing: None}
                with self.assertLogs("hub.roidmi", "INFO"):
                    data = self.feed(reading(roidmi.CLEANING, 1, area=5, seconds=60), unread, reading(roidmi.CLEANING, 1), reading(roidmi.CHARGING, 0), watch=underTest)
                self.assertEqual([(d["type"], d["job"]) for d in data], [("finished", str(self.now - 45))])

    def test_given_a_job_ending_with_its_error_still_set_when_polled_again_then_no_second_push(self):
        data = self.feed(
            reading(roidmi.CLEANING, 1),
            reading(roidmi.FAULT, 1, error=20),
            reading(roidmi.IDLE, 0, error=20),
            reading(roidmi.IDLE, 0, error=20),
        )

        self.assertEqual([(d["type"], d["code"]) for d in data], [("error", "20")])

    def test_given_a_code_outside_the_spec_faults_when_seen_then_logged_once_and_the_job_finishes(self):
        with self.assertLogs("hub.roidmi", "INFO") as logs:
            data = self.feed(reading(roidmi.CLEANING, 1, error=201), reading(roidmi.CLEANING, 1, error=201), reading(roidmi.CHARGING, 0, error=201))

        self.assertEqual([d["type"] for d in data], ["finished"])
        self.assertEqual(len([line for line in logs.output if "201" in line]), 1)
        self.assertEqual(roidmi.status_of(reading(roidmi.CHARGING, 0, error=201), NOW)["errors"], [])
        self.assertEqual(roidmi.status_of(reading(roidmi.FAULT, 0, error=25), NOW)["errors"], [25])

    def test_given_an_error_after_a_job_when_seen_then_it_carries_the_last_jobs_key(self):
        self.feed(reading(roidmi.CLEANING, 1), reading(roidmi.CHARGING, 0))

        data = self.feed(reading(roidmi.FAULT, 0, error=3), watch=self.watch())

        self.assertEqual(data[0]["job"], str(NOW + 15))

    def test_given_an_unreadable_or_wrong_state_file_when_loaded_then_it_starts_empty(self):
        for text in ("{", "[]", '{"job": 5}'):
            with self.subTest(text=text):
                self.path.write_text(text)
                with self.assertLogs("hub", "ERROR"):
                    underTest = self.watch()
                self.assertEqual(self.feed(reading(roidmi.CHARGING, 0), watch=underTest), [])

    def test_given_a_stop_or_dock_from_the_app_when_the_job_ends_then_no_finished(self):
        for action in ("stop", "dock"):
            with self.subTest(action=action):
                harness = Harness(self, {**docked(), (2, 1): roidmi.CLEANING, (14, 1): 1})
                harness.watch.tick(harness.driver, harness.gate)
                harness.driver.control(action)
                harness.robot.props.update({(14, 1): 0, (2, 1): roidmi.CHARGING})
                harness.watch.tick(harness.driver, harness.gate)
                self.assertEqual(harness.pushes, [])

    def test_given_a_refused_stop_when_the_job_ends_then_finished_still_goes(self):
        harness = Harness(self, {**docked(), (2, 1): roidmi.CLEANING, (14, 1): 1})
        harness.watch.tick(harness.driver, harness.gate)
        harness.robot.script = [error(-5001, "bad")]
        with self.assertRaises(errors.ApiError):
            harness.driver.control("stop")
        harness.robot.props.update({(14, 1): 0, (2, 1): roidmi.CHARGING})

        harness.watch.tick(harness.driver, harness.gate)

        self.assertEqual([m["message"]["data"]["type"] for m in harness.pushes], ["finished"])

    def test_given_a_restart_mid_job_when_it_ends_then_the_job_is_kept(self):
        self.feed(reading(roidmi.CLEANING, 1, area=4, seconds=60))

        data = self.feed(reading(roidmi.CHARGING, 0), watch=self.watch())

        self.assertEqual((data[0]["job"], data[0]["area_m2"]), (str(NOW + 15), "4"))

    def test_given_a_poll_when_ticked_then_pushes_sent_and_the_robot_online(self):
        harness = Harness(self, {**docked(), (2, 1): roidmi.FAULT, (2, 2): 20})
        self.assertFalse(harness.watch.online())

        harness.watch.tick(harness.driver, harness.gate)

        self.assertEqual([m["message"]["data"]["type"] for m in harness.pushes], ["error"])
        self.assertTrue(harness.watch.online())
        self.assertEqual(len(harness.robot.sent("get_properties")), 1)

    def test_given_pushes_off_when_an_event_comes_then_logged_and_not_sent(self):
        harness = Harness(self, {**docked(), (2, 2): 20})
        harness.watch._pushes = False

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            harness.watch.tick(harness.driver, harness.gate)

        self.assertEqual(harness.pushes, [])
        self.assertTrue(any("ROIDMI_PUSHES is off" in line for line in logs.output))

    def test_given_a_failed_poll_when_ticked_then_nothing_changes_and_one_try_only(self):
        harness = Harness(self)
        harness.robot.script = [drop]

        with self.assertLogs("hub.roidmi", "INFO"):
            harness.watch.tick(harness.driver, harness.gate)

        self.assertEqual((harness.pushes, harness.watch.online(), len(harness.robot.sent())), ([], False, 1))

    def test_given_a_rest_call_waiting_when_ticked_then_the_poll_is_skipped(self):
        harness = Harness(self)
        inside, release = threading.Event(), threading.Event()

        def hold():
            with harness.gate.rest():
                inside.set()
                release.wait(5)

        holder = threading.Thread(target=hold)
        holder.start()
        inside.wait(5)
        harness.watch.tick(harness.driver, harness.gate)
        release.set()
        holder.join(5)

        self.assertEqual(harness.robot.requests, [])

    def test_given_a_failing_send_when_a_push_goes_then_logged(self):
        def fail(message):
            raise OSError("down")

        watch = roidmi.Watch("roidmi-1", self.path, fail, True, clock=lambda: self.now)

        with self.assertLogs("hub.roidmi", "ERROR"):
            watch._deliver(watch.observe(reading(roidmi.FAULT, 0, error=3))[0])

    def test_given_the_poller_when_run_then_it_ticks_beats_and_stops(self):
        harness = Harness(self)
        stopping, beats = threading.Event(), []

        def beat():
            beats.append(1)
            if len(beats) == 2:
                stopping.set()

        roidmi.poll_forever(harness.watch, harness.driver, harness.gate, beat, stopping, seconds=0.01)

        self.assertEqual((len(beats), len(harness.robot.sent("get_properties"))), (2, 2))


class ResumeTest(unittest.TestCase):
    def setUp(self):
        self.now = NOW
        self.harness = self.robot(resumes=True)
        self.underTest = self.harness.watch
        self.poll()

    def robot(self, resumes):
        return Harness(self, {**docked(), (2, 1): roidmi.CLEANING, (3, 1): 80, (3, 2): 2, (14, 1): 1}, clock=lambda: self.now, resumes=resumes)

    def poll(self, after=roidmi.POLL_SECONDS, props=None):
        self.now += after
        self.harness.robot.props.update(props or {})
        self.underTest.tick(self.harness.driver, self.harness.gate)

    def stuck(self, state=roidmi.PAUSED, code=20, battery=80):
        self.poll(props={(2, 1): state, (2, 2): code, (3, 1): battery})

    def later(self, props=None):
        self.poll(roidmi.RESUME_DELAY, props)

    def pushed(self):
        return [m["message"]["data"]["type"] for m in self.harness.pushes]

    def test_given_a_robot_paused_in_its_job_when_five_minutes_pass_after_the_error_then_resumed_with_a_push(self):
        self.stuck()
        self.poll(roidmi.RESUME_DELAY - roidmi.POLL_SECONDS)
        self.assertEqual(self.harness.actions(), [])

        self.poll()
        self.poll(props={(2, 1): roidmi.PAUSED})

        self.assertEqual(self.harness.actions(), [(8, 5, [])])
        self.assertEqual(self.pushed(), ["error", "resumed"])
        resumed = self.harness.pushes[-1]["message"]["data"]
        self.assertEqual((resumed["code"], resumed["try"], resumed["tries"], resumed["job"]), ("20", "1", "2", str(NOW + 15)))

    def test_given_a_robot_paused_on_the_way_home_when_checked_then_it_resumes_going_home(self):
        self.stuck(roidmi.RETURN_PAUSED)

        self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([(8, 10, [])], ["error", "docking"]))

    def test_given_a_battery_under_20_on_the_way_home_when_checked_then_low_battery_and_no_resume(self):
        self.stuck(roidmi.RETURN_PAUSED, battery=roidmi.MIN_BATTERY - 1)

        self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error", "low_battery"]))

    def test_given_the_same_fault_back_after_a_recovery_when_checked_then_its_second_try_and_then_gave_up(self):
        self.stuck()
        self.later()
        self.later({(2, 1): roidmi.CLEANING})

        self.poll(props={(2, 1): roidmi.PAUSED})
        for _ in range(3):
            self.later({(2, 1): roidmi.PAUSED})

        self.assertEqual(self.harness.actions(), [(8, 5, [])] * 2)
        self.assertEqual(self.pushed(), ["error", "resumed", "resumed", "gave_up"])
        self.assertEqual(self.harness.pushes[2]["message"]["data"]["try"], "2")

    def test_given_a_second_fault_while_a_check_waits_when_the_first_is_due_then_resumed_on_time(self):
        self.stuck()
        self.poll(roidmi.RESUME_DELAY // 2, {(2, 2): 3})

        self.poll(roidmi.RESUME_DELAY // 2)

        self.assertEqual((self.harness.actions(), self.pushed()), ([(8, 5, [])], ["error", "error", "resumed"]))
        self.assertEqual(self.harness.pushes[-1]["message"]["data"]["code"], "20")

    def test_given_a_recovery_then_a_pause_from_the_user_when_the_check_was_due_then_no_resume(self):
        self.stuck()
        self.poll(props={(2, 1): roidmi.CLEANING, (2, 2): 0})

        self.poll(props={(2, 1): roidmi.PAUSED})
        self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error"]))

    def test_given_the_robot_moving_or_charging_before_the_check_when_paused_again_then_the_wait_starts_again(self):
        for recovery in ({(2, 1): roidmi.CLEANING}, {(2, 1): roidmi.RETURNING}, {(2, 1): roidmi.FULL}, {(2, 1): roidmi.PAUSED, (3, 2): 1}):
            with self.subTest(recovery=recovery):
                self.setUp()
                self.stuck()
                self.poll(roidmi.RESUME_DELAY - roidmi.POLL_SECONDS, recovery)

                self.poll(props={(2, 1): roidmi.PAUSED, (3, 2): 2})
                self.assertEqual(self.harness.actions(), [])
                self.later()

                self.assertEqual(self.harness.actions(), [(8, 5, [])])

    def test_given_an_unread_check_then_a_good_read_when_a_later_poll_fails_then_the_unread_time_starts_again(self):
        self.stuck()
        self.harness.robot.script = [drop]
        with self.assertLogs("hub.roidmi", "INFO"):
            self.later()
        self.poll(roidmi.UNREAD_LIMIT - roidmi.RESUME_DELAY, {(2, 1): roidmi.PAUSED})
        self.harness.robot.script = [drop]

        with self.assertLogs("hub.roidmi", "INFO"):
            self.later({(2, 1): roidmi.PAUSED})

        self.assertEqual(self.pushed(), ["error", "resumed"])

    def test_given_a_stop_from_the_app_between_the_check_and_the_send_when_resuming_then_the_resume_isnt_sent(self):
        self.stuck()
        decide = self.underTest.check

        def stop_after_deciding(reading):
            decided = decide(reading)
            self.harness.driver.control("stop")
            return decided

        self.underTest.check = stop_after_deciding
        with self.assertLogs("hub.roidmi", "INFO"):
            self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([(2, 2, [])], ["error"]))

    def test_given_a_stop_or_dock_from_the_app_when_sent_then_the_job_is_marked_while_the_gate_is_held(self):
        for action in ("stop", "dock"):
            with self.subTest(action=action):
                held = []
                with mock.patch.object(self.underTest, "stopped_by_app", lambda: held.append(self.harness.gate._lock.locked())):
                    self.harness.driver.control(action)
                self.assertEqual(held, [True])

    def test_given_resume_on_and_pushes_off_when_checked_then_the_robot_resumes_and_nothing_is_pushed(self):
        self.underTest._pushes = False
        self.stuck()

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([(8, 5, [])], []))
        self.assertTrue(any("push resumed not sent, ROIDMI_PUSHES is off" in line for line in logs.output))

    def test_given_a_robot_still_paused_after_each_try_when_checked_then_two_tries_and_gave_up(self):
        self.stuck()

        for _ in range(4):
            self.later({(2, 1): roidmi.PAUSED})

        self.assertEqual(self.harness.actions(), [(8, 5, [])] * 2)
        self.assertEqual(self.pushed(), ["error", "resumed", "resumed", "gave_up"])

    def test_given_a_robot_moving_after_the_first_try_when_checked_then_nothing_more(self):
        self.stuck()
        self.later()

        self.later()
        self.later({(2, 1): roidmi.PAUSED})

        self.assertEqual((self.harness.actions(), self.pushed()), ([(8, 5, [])], ["error", "resumed"]))

    def test_given_a_battery_under_20_when_checked_then_low_battery_and_no_resume(self):
        self.stuck(battery=roidmi.MIN_BATTERY - 1)

        self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error", "low_battery"]))
        self.assertEqual(self.harness.pushes[-1]["message"]["data"]["battery"], "19")

    def test_given_a_robot_charging_or_moving_again_when_checked_then_left_alone(self):
        for props in ({(2, 1): roidmi.CHARGING, (3, 2): 1}, {(2, 1): roidmi.PAUSED, (3, 2): 1}, {(2, 1): roidmi.CLEANING}, {(2, 1): roidmi.RETURNING}):
            with self.subTest(props=props):
                self.setUp()
                self.stuck()

                self.later(props)
                self.later({(2, 1): roidmi.PAUSED, (3, 2): 2})

                self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error"]))

    def test_given_a_robot_neither_paused_nor_moving_when_checked_then_not_resumed(self):
        for props in ({(2, 1): roidmi.FAULT}, {(2, 1): roidmi.IDLE}, {(2, 1): roidmi.PAUSED, (14, 1): 0}):
            with self.subTest(props=props):
                self.setUp()
                self.stuck()

                self.later(props)

                self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error", "not_resumed"]))

    def test_given_a_low_battery_error_when_checked_then_no_resume(self):
        self.stuck(code=1)

        self.later()

        self.assertEqual((self.harness.actions(), self.pushed()), ([], ["low_battery"]))

    def test_given_a_stop_from_the_app_before_or_after_the_error_when_checked_then_no_resume(self):
        for stop_first in (True, False):
            with self.subTest(stop_first=stop_first):
                self.setUp()
                if stop_first:
                    self.underTest.stopped_by_app()
                self.stuck()
                if not stop_first:
                    self.underTest.stopped_by_app()

                self.later()

                self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error"]))

    def test_given_a_failed_poll_when_the_check_is_due_then_checked_on_the_next_poll_without_a_try(self):
        self.stuck()
        self.harness.robot.script = [drop]
        with self.assertLogs("hub.roidmi", "INFO"):
            self.later()
        self.assertEqual(self.harness.actions(), [])

        self.poll(props={(2, 1): roidmi.PAUSED})
        for _ in range(2):
            self.later({(2, 1): roidmi.PAUSED})

        self.assertEqual(self.pushed(), ["error", "resumed", "resumed", "gave_up"])

    def test_given_a_robot_unread_for_30_minutes_when_polled_then_unreachable_then_not_resumed(self):
        self.stuck()
        self.harness.robot.script = [drop] * 3
        with self.assertLogs("hub.roidmi", "INFO"):
            self.later()
            self.poll(roidmi.UNREAD_LIMIT - 1)
            self.assertEqual(self.pushed(), ["error", "unreachable"])

            self.poll(1)

        self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error", "unreachable", "not_resumed"]))

    def test_given_a_reading_without_the_battery_when_checked_then_it_counts_as_unread(self):
        self.stuck()
        self.now += roidmi.RESUME_DELAY

        result = self.underTest.check({"state": roidmi.PAUSED, "task": 1, "battery": None, "error": 20, "charging": 2})

        self.assertEqual(result, ([], None))

    def test_given_the_error_unread_when_the_check_is_due_then_the_poll_is_left_out_of_the_check_too(self):
        self.stuck()
        del self.harness.robot.props[(2, 2)]

        with self.assertLogs("hub.roidmi", "INFO"):
            self.later({(2, 1): roidmi.IDLE})
        self.harness.robot.props[(2, 2)] = 20
        self.poll(props={(2, 1): roidmi.PAUSED})

        self.assertEqual((self.harness.actions(), self.pushed()), ([(8, 5, [])], ["error", "resumed"]))

    def test_given_a_refused_resume_when_checked_then_no_push_and_tried_again_five_minutes_later(self):
        self.stuck()
        self.harness.robot.script = [lambda request: [None], error(-5001, "bad")]
        with self.assertLogs("hub.roidmi", "WARNING"):
            self.later()

        self.later({(2, 1): roidmi.PAUSED})

        self.assertEqual((len(self.harness.actions()), self.pushed()), (2, ["error", "resumed"]))
        self.assertEqual(self.harness.pushes[-1]["message"]["data"]["try"], "2")

    def test_given_a_restart_while_a_check_waits_when_due_then_it_still_resumes(self):
        self.stuck()
        self.underTest = roidmi.Watch("roidmi-1", self.harness.state, self.harness.pushes.append, True, clock=lambda: self.now, resumes=True)

        self.later()

        self.assertEqual(self.harness.actions(), [(8, 5, [])])

    def test_given_auto_resume_off_when_checked_then_only_logged(self):
        for props, line in (({}, "would resume after error 20"), ({(2, 1): roidmi.FAULT}, "not_resumed isn't sent")):
            with self.subTest(props=props):
                self.harness = self.robot(resumes=False)
                self.underTest = self.harness.watch
                self.poll()
                self.stuck()

                with self.assertLogs("hub.roidmi", "INFO") as logs:
                    self.later(props)
                    self.later({(2, 1): roidmi.PAUSED})

                self.assertEqual((self.harness.actions(), self.pushed()), ([], ["error"]))
                self.assertTrue(any(line in entry for entry in logs.output))


class MapTest(unittest.TestCase):
    def robot(self, props=None, map_file=b"", polled=True, **options):
        harness = Harness(self, props, map_file=synthetic() if map_file == b"" else map_file, **options)
        if polled:
            harness.watch.tick(harness.driver, harness.gate)
        return harness

    def started(self, harness):
        return [(s, a, json.loads(i[1]["value"]) if len(i) > 1 else None, i[0]["value"] if i else None) for s, a, i in harness.actions()]

    def test_given_the_map_file_and_map_memory_on_when_listed_then_the_map_capabilities(self):
        harness = self.robot()

        self.assertEqual(harness.driver.summary()["capabilities"], ["map", "rooms", "area", "spot"])

    def test_given_map_memory_off_unread_or_no_map_file_when_listed_then_no_capabilities(self):
        cases = {
            "memory off": ({**docked(), (13, 5): False}, b"", True),
            "memory unread": ({k: v for k, v in docked().items() if k != (13, 5)}, b"", True),
            "not polled": (None, b"", False),
            "no map file": (None, None, True),
        }
        for why, (props, map_file, polled) in cases.items():
            with self.subTest(why=why):
                self.assertEqual(self.robot(props, map_file, polled).driver.summary()["capabilities"], [])

    def test_given_the_map_file_when_listed_then_its_id_and_age_whatever_map_memory_reads(self):
        for memory in (True, False):
            with self.subTest(memory=memory):
                harness = self.robot({**docked(), (13, 5): memory})
                os.utime(harness.map_path, (NOW - 3600, NOW - 3600))

                self.assertEqual(harness.driver.summary()["map"], {"id": str(MAP_ID), "saved_at": NOW - 3600})

    def test_given_the_map_file_replaced_when_listed_again_then_the_new_age(self):
        harness = self.robot()
        os.utime(harness.map_path, (NOW - 3600, NOW - 3600))
        harness.driver.summary()
        os.utime(harness.map_path, (NOW - 60, NOW - 60))

        self.assertEqual(harness.driver.summary()["map"]["saved_at"], NOW - 60)

    def remapped(self, **options):
        harness = self.robot(**options)
        os.utime(harness.map_path, (NOW - 3600, NOW - 3600))
        for memory in (False, True):
            harness.robot.props[(13, 5)] = memory
            with self.assertLogs("hub.roidmi", "INFO"):
                harness.watch.tick(harness.driver, harness.gate)
        return harness

    def test_given_map_memory_off_then_on_again_when_used_then_the_map_is_left_out_and_nothing_sent(self):
        harness = self.remapped(map_cleaning=True)

        self.assertEqual(harness.driver.summary()["capabilities"], [])
        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.clean({"mode": "rooms", "rooms": ["1"]})
        self.assertIn("went off and on again", raised.exception.detail)
        self.assertEqual(harness.actions(), [])

    def test_given_map_memory_off_then_on_again_when_the_file_is_replaced_then_the_map_is_back(self):
        harness = self.remapped()
        os.utime(harness.map_path, (NOW + 1, NOW + 1))

        self.assertEqual(harness.driver.summary()["capabilities"], ["map", "rooms", "area", "spot"])

    def test_given_a_file_saved_the_second_memory_came_back_when_listed_then_still_left_out(self):
        harness = self.remapped()
        os.utime(harness.map_path, (NOW, NOW))

        self.assertEqual(harness.driver.summary()["capabilities"], [])

    def test_given_map_memory_first_read_on_or_staying_on_when_polled_then_no_remap(self):
        harness = self.robot()
        harness.watch.tick(harness.driver, harness.gate)

        self.assertIsNone(harness.watch.remapped_at)
        self.assertEqual(harness.driver.summary()["capabilities"], ["map", "rooms", "area", "spot"])

    def test_given_map_memory_off_then_on_across_a_restart_when_listed_then_the_map_is_left_out(self):
        harness = self.robot({**docked(), (13, 5): False})
        os.utime(harness.map_path, (NOW - 3600, NOW - 3600))
        restarted = roidmi.Watch("roidmi-1", harness.state, harness.pushes.append, True, clock=lambda: NOW)
        harness.robot.props[(13, 5)] = True

        with self.assertLogs("hub.roidmi", "INFO"):
            restarted.tick(harness.driver, harness.gate)

        self.assertEqual(restarted.remapped_at, NOW)
        self.assertEqual(roidmi.Watch("roidmi-1", harness.state, harness.pushes.append, True).remapped_at, NOW)

    def test_given_a_corrupt_remap_in_the_state_when_loaded_then_none(self):
        harness = self.robot()
        for value in ("soon", True, None):
            with self.subTest(value=value):
                harness.state.write_text(json.dumps({"job": None, "memory": "on", "remapped_at": value}))
                underTest = roidmi.Watch("roidmi-1", harness.state, harness.pushes.append, True)
                self.assertEqual((underTest.remapped_at, underTest._state["memory"]), (None, None))

    def test_given_no_map_file_when_listed_then_no_map(self):
        self.assertIsNone(self.robot(map_file=None).driver.summary()["map"])

    def test_given_a_corrupt_map_file_when_listed_then_no_map(self):
        harness = self.robot(map_file=b"\x1f\x8b" + bytes(range(64)))

        with self.assertLogs("hub.roidmi", "ERROR"):
            self.assertIsNone(harness.driver.summary()["map"])

    def test_given_a_poll_that_leaves_map_memory_unread_when_listed_then_the_capabilities_stay(self):
        harness = self.robot()
        del harness.robot.props[(13, 5)]

        harness.watch.tick(harness.driver, harness.gate)

        self.assertEqual(harness.driver.summary()["capabilities"], ["map", "rooms", "area", "spot"])

    def test_given_map_memory_turned_off_after_it_was_on_when_polled_then_the_capabilities_go(self):
        harness = self.robot()
        harness.robot.props[(13, 5)] = False

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            harness.watch.tick(harness.driver, harness.gate)

        self.assertEqual(harness.driver.summary()["capabilities"], [])
        self.assertTrue(any("map memory off" in line for line in logs.output))

    def test_given_hub_names_when_the_map_is_read_then_they_go_over_the_maps_own(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        names = RoomNames(directory.name)
        names.set("roidmi-1", str(MAP_ID), {"1": "Hall"})
        expected = roidmi_map.decode(synthetic())

        underTest = self.robot(names=names).driver.map()

        self.assertEqual(underTest, {**expected, "rooms": [{**expected["rooms"][0], "name": "Hall"}, expected["rooms"][1]]})
        self.assertEqual(self.robot().driver.positions(), {"map": str(MAP_ID), "robot_mm": None, "dock_mm": [-950, -1950]})

    def test_given_map_memory_off_or_no_map_when_the_map_or_positions_are_read_then_unsupported(self):
        for props, map_file, detail in (({**docked(), (13, 5): False}, b"", "map memory (13.5) is off"), (None, None, "no map yet")):
            harness = self.robot(props, map_file)
            for read in (harness.driver.map, harness.driver.positions):
                with self.subTest(detail=detail, read=read.__name__), self.assertRaises(errors.ApiError) as raised:
                    read()
                self.assertEqual(raised.exception.code, "unsupported")
                self.assertIn(detail, raised.exception.detail)

    def test_given_map_cleaning_on_when_rooms_an_area_or_a_spot_are_cleaned_then_the_14_1_formats(self):
        cases = {
            "rooms": ({"mode": "rooms", "rooms": ["2", "1"]}, 2, {"mapId": MAP_ID, "segmentId": [2, 1]}),
            "area": (
                contract("clean_area_request"),
                2,
                {"MapId": MAP_ID, "ExtraAreas": [{"name": "划区", "id": 300, "tag": "4", "vertexs": [[-300, 600], [100, 600], [100, 200], [-300, 200]], "active": "normal", "mode": "area"}]},
            ),
            "spot": (
                {"mode": "spot", "spot_mm": [100, 200]},
                4,
                {"MapId": MAP_ID, "ExtraAreas": {"name": "定点", "id": 301, "tag": "5", "vertexs": [[-700, 1000], [900, 1000], [900, -600], [-700, -600]], "active": "normal", "mode": "point"}},
            ),
        }
        for mode, (request, task, info) in cases.items():
            with self.subTest(mode=mode):
                harness = self.robot(map_cleaning=True)

                status = harness.driver.clean(request)

                self.assertEqual(self.started(harness), [(14, 1, info, task)])
                self.assertEqual(status["activity"], "cleaning")
                self.assertEqual(harness.robot.sent("action")[0]["params"]["in"], starts()[mode])

    def test_given_map_cleaning_off_when_rooms_an_area_or_a_spot_are_cleaned_then_refused_and_nothing_sent(self):
        harness = self.robot()
        for request in ({"mode": "rooms", "rooms": ["1"]}, {"mode": "area", "area_mm": [[0, 0], [10, 10]]}, {"mode": "spot", "spot_mm": [0, 0]}):
            with self.subTest(mode=request["mode"]), self.assertRaises(errors.ApiError) as raised:
                harness.driver.clean(request)
            self.assertEqual((raised.exception.status, raised.exception.code), (409, "refused"))
            self.assertIn("ROIDMI_MAP_CLEANING", raised.exception.detail)
        harness.driver.clean({"mode": "auto"})
        self.assertEqual(harness.actions(), [(14, 1, starts()["auto"])])

    def test_given_a_bad_map_cleaning_request_when_cleaned_then_bad_request_and_nothing_sent(self):
        harness = self.robot(map_cleaning=True)
        for request in (
            {"mode": "rooms", "rooms": []},
            {"mode": "rooms", "rooms": ["7"]},
            {"mode": "rooms", "rooms": ["1", "1"]},
            {"mode": "rooms", "rooms": [1]},
            {"mode": "rooms"},
            {"mode": "area", "area_mm": [[0, 0], [0, 10]]},
            {"mode": "area", "area_mm": [[0, 0], [10, 0]]},
            {"mode": "area", "area_mm": [[0, 0]]},
            {"mode": "area", "area_mm": [[0, 0], [10, True]]},
            {"mode": "spot", "spot_mm": [0]},
            {"mode": "spot", "spot_mm": [0, 1.5]},
            {"mode": "spot"},
            {"mode": "edge"},
        ):
            with self.subTest(request=request), self.assertRaises(errors.ApiError) as raised:
                harness.driver.clean(request)
            self.assertEqual(raised.exception.code, "bad_request")
        self.assertEqual(harness.actions(), [])

    def test_given_map_memory_off_when_rooms_are_cleaned_then_unsupported_and_nothing_sent(self):
        harness = self.robot({**docked(), (13, 5): False}, map_cleaning=True)

        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.clean({"mode": "rooms", "rooms": ["1"]})

        self.assertEqual((raised.exception.code, harness.actions()), ("unsupported", []))


UPLOADED = (decode_upload(upload()), NOW - 60)


class StubTracker:
    def __init__(self, pos, found=UPLOADED):
        self.pos = pos
        self.found = found
        self.pose = None
        self.alert = None

    def latest(self):
        return self.pos, self.found[0]["map"] if self.found else None

    def fresh(self):
        return self.latest()

    def where(self):
        return self.pose or self.pos

    def alert_pose(self):
        return self.alert

    def robot_map(self):
        return self.found


LIVE = {"robot_mm": [-850, -1850], "trace": "7", "points": [[-900, -1900, True], [-850, -1900, True], [-850, -1850, True]], "posted_at": NOW - 30}


class TrackerTest(unittest.TestCase):
    def robot(self, pos=LIVE, found=UPLOADED, **options):
        tracker = StubTracker(pos, found)
        harness = Harness(self, map_file=synthetic(), tracker=tracker, **options)
        harness.tracker = tracker
        harness.watch.tick(harness.driver, harness.gate)
        return harness

    def test_given_the_tracker_when_the_map_is_read_then_it_is_the_robots_upload_not_the_map_file(self):
        harness = self.robot()

        self.assertEqual(harness.driver.map(), {**UPLOADED[0], "robot_mm": [-850, -1850]})
        self.assertEqual(harness.driver.summary()["map"], {"id": str(MAP_ID), "saved_at": NOW - 60})

    def test_given_the_tracker_when_listed_then_the_map_capabilities_and_the_trace(self):
        self.assertEqual(self.robot().driver.summary()["capabilities"], ["map", "rooms", "area", "spot", "trace"])

    def test_given_the_tracker_when_positions_are_read_then_the_robot_with_its_post_time_and_cadence(self):
        self.assertEqual(
            self.robot().driver.positions(),
            {"map": str(MAP_ID), "robot_mm": [-850, -1850], "dock_mm": [-950, -1950], "posted_at": NOW - 30, "cadence_s": 60},
        )

    def test_given_no_fresh_position_when_read_then_no_robot_and_no_trail(self):
        harness = self.robot(pos=None)

        self.assertEqual(harness.driver.positions()["robot_mm"], None)
        self.assertEqual(harness.driver.positions()["posted_at"], None)
        self.assertIsNone(harness.driver.map()["robot_mm"])
        self.assertEqual(harness.driver.trace(0), {"trace": None, "start": 0, "total": 0, "points": [], "posted_at": None, "cadence_s": 60})
        self.assertEqual(harness.driver.trace(2, "7")["trace"], "7")
        self.assertEqual(harness.driver.trace(2, "7")["points"], [])

    def test_given_the_tracker_when_positions_and_the_trace_are_read_then_they_have_the_contracts_shape(self):
        driver = self.robot().driver

        for answer, name in ((driver.positions(), "roidmi_positions"), (driver.trace(0), "roidmi_trace")):
            with self.subTest(name=name):
                example = contract(name)
                self.assertEqual({k: type(v) for k, v in answer.items()}, {k: type(v) for k, v in example.items()})

    def test_given_the_tracker_when_the_map_is_read_then_the_robot_is_on_it(self):
        self.assertEqual(self.robot().driver.map()["robot_mm"], [-850, -1850])

    def test_given_the_trail_when_traced_then_it_follows_the_t9s_paging(self):
        driver = self.robot().driver
        cases = {
            "from the start": ((0, None), 0, LIVE["points"]),
            "from a point": ((2, "7"), 2, LIVE["points"][2:]),
            "at the end": ((3, "7"), 3, []),
            "past the end": ((4, "7"), 0, LIVE["points"]),
            "another job": ((2, "6"), 0, LIVE["points"]),
        }
        for why, ((since, trace), start, points) in cases.items():
            with self.subTest(why=why):
                answer = driver.trace(since, trace)
                self.assertEqual((answer["trace"], answer["start"], answer["total"], answer["points"]), ("7", start, 3, points))
                self.assertEqual(answer["cadence_s"], 60)

    def test_given_a_long_trail_when_traced_then_at_most_a_thousand_points_an_answer(self):
        points = [[i, 0, True] for i in range(2500)]
        driver = self.robot(pos={**LIVE, "points": points}).driver

        self.assertEqual(len(driver.trace(0)["points"]), 1000)
        self.assertEqual(driver.trace(2000, "7")["points"], points[2000:])

    def test_given_no_tracker_when_traced_then_unsupported_and_no_trace_capability(self):
        harness = Harness(self, map_file=synthetic())
        harness.watch.tick(harness.driver, harness.gate)

        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.trace(0)
        self.assertEqual(raised.exception.code, "unsupported")
        self.assertNotIn("trace", harness.driver.summary()["capabilities"])
        self.assertNotIn("cadence_s", harness.driver.positions())

    def test_given_no_map_upload_yet_when_used_then_the_map_file_is_not_used_and_nothing_sent(self):
        harness = self.robot(found=None, map_cleaning=True)

        self.assertEqual((harness.driver.summary()["capabilities"], harness.driver.summary()["map"]), ([], None))
        for use in (harness.driver.map, harness.driver.positions, lambda: harness.driver.trace(0), lambda: harness.driver.clean({"mode": "rooms", "rooms": ["1"]})):
            with self.assertRaises(errors.ApiError) as raised:
                use()
            self.assertEqual(raised.exception.code, "unsupported")
            self.assertIn("no map upload", raised.exception.detail)
        self.assertEqual(harness.actions(), [])

    def test_given_an_upload_when_rooms_are_cleaned_then_the_start_carries_the_uploads_map_id(self):
        harness = self.robot(found=(decode_upload(upload(members(1234))), NOW - 60), map_cleaning=True)

        harness.driver.clean({"mode": "rooms", "rooms": ["1"]})

        (siid, aiid, values), = harness.actions()
        self.assertEqual((siid, aiid, json.loads(values[1]["value"])), (14, 1, {"mapId": 1234, "segmentId": [1]}))

    def test_given_a_new_map_without_rooms_when_used_then_no_rooms_capability_old_room_ids_refused_and_whole_home_sent(self):
        harness = self.robot(found=(decode_upload(upload({"LastRecord/Grid.map": grid_map(1234)})), NOW - 60), map_cleaning=True)

        self.assertEqual(harness.driver.summary()["capabilities"], ["map", "area", "spot", "trace"])
        with self.assertRaises(errors.ApiError) as raised:
            harness.driver.clean({"mode": "rooms", "rooms": ["1"]})
        self.assertEqual((raised.exception.status, harness.actions()), (400, []))
        harness.driver.clean({"mode": "auto"})
        self.assertEqual([(s, a) for s, a, _ in harness.actions()], [(14, 1)])

    def remapped(self, posted_at):
        harness = self.robot(found=(UPLOADED[0], posted_at), map_cleaning=True)
        for memory in (False, True):
            harness.robot.props[(13, 5)] = memory
            with self.assertLogs("hub.roidmi", "INFO"):
                harness.watch.tick(harness.driver, harness.gate)
        return harness

    def test_given_map_memory_off_then_on_again_when_the_upload_is_older_then_the_map_waits_for_a_newer_one(self):
        for posted_at in (NOW - 60, NOW):
            with self.subTest(posted_at=posted_at):
                harness = self.remapped(posted_at)

                self.assertEqual(harness.driver.summary()["capabilities"], [])
                with self.assertRaises(errors.ApiError) as raised:
                    harness.driver.clean({"mode": "rooms", "rooms": ["1"]})
                self.assertIn("until the robot uploads a newer one", raised.exception.detail)
                self.assertEqual(harness.actions(), [])

    def test_given_map_memory_off_then_on_again_when_a_newer_upload_is_read_then_the_map_is_back(self):
        harness = self.remapped(NOW - 60)

        harness.tracker.found = (UPLOADED[0], NOW + 1)

        self.assertEqual(harness.driver.summary()["capabilities"], ["map", "rooms", "area", "spot", "trace"])
        self.assertEqual(harness.driver.map()["map"], str(MAP_ID))

    def test_given_no_live_pose_when_an_alert_takes_its_position_then_the_robot_is_left_out(self):
        self.assertEqual(self.robot().driver.alert_positions(), {"map": str(MAP_ID), "robot_mm": None, "robot_at": None, "dock_mm": [-950, -1950]})

    def test_given_a_live_pose_when_an_alert_takes_its_position_then_the_robot_is_there_with_its_time(self):
        harness = self.robot()
        harness.tracker.alert = {"robot_mm": [-400, -1200], "posted_at": NOW - 20}

        self.assertEqual(harness.driver.alert_positions(), {"map": str(MAP_ID), "robot_mm": [-400, -1200], "robot_at": NOW - 20, "dock_mm": [-950, -1950]})

    def test_given_a_live_pose_newer_than_the_path_when_read_then_the_robot_is_there_and_the_trail_stays(self):
        harness = self.robot()
        harness.tracker.pose = {"robot_mm": [-400, -1200], "posted_at": NOW - 5}

        self.assertEqual(harness.driver.positions()["robot_mm"], [-400, -1200])
        self.assertEqual(harness.driver.positions()["posted_at"], NOW - 5)
        self.assertEqual(harness.driver.map()["robot_mm"], [-400, -1200])
        self.assertEqual(harness.driver.trace(0)["points"], LIVE["points"])


class AlertPositionTest(unittest.TestCase):
    def setUp(self):
        self.fake = FakeTracker(NOW - 300)
        self.addCleanup(self.fake.close)
        self.fake.bodies["/map/"] = upload()
        self.tracker = tracker = roidmi_tracker.Tracker(self.fake.url, clock=lambda: NOW)
        tracker.refresh()
        self.harness = Harness(self, map_file=synthetic(), tracker=tracker)
        self.harness.watch.tick(self.harness.driver, self.harness.gate)
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.alerts = alerts.Alerts(directory.name, lambda robot: self.harness.driver.alert_positions(), clock=lambda: NOW)
        self.sent = []
        self.send = self.alerts.sending(self.sent.append)

    def error_push(self):
        self.send(push.error("roidmi-1", "job", 1, NOW))
        return self.alerts.get(self.sent[-1]["message"]["data"]["alert"])

    def test_given_a_live_pose_on_the_way_home_when_the_error_is_pushed_then_the_alert_has_it(self):
        self.fake.post(NOW - 20, pos=live_pose(x_m=-0.3, y_m=-1.1))

        self.assertEqual(self.error_push()["robot_mm"], [-300, -1100])

    def test_given_a_pose_burst_then_the_old_path_posted_again_mid_job_when_the_error_comes_45_s_later_then_the_alert_has_the_pose(self):
        for at, pose in ((NOW - 55, live_pose(x_m=-0.5, y_m=-1.2)), (NOW - 50, live_pose(x_m=-0.45, y_m=-1.2)), (NOW - 45, b"roidmi-pose 1 -0.4 -1.2\n")):
            self.fake.post(at, pos=pose)
            self.tracker.refresh()
        self.fake.post(NOW - 20, pos=path_and_pos())

        self.assertEqual(self.error_push()["robot_mm"], [-400, -1200])

    def test_given_the_tracker_hanging_when_the_error_is_pushed_then_it_goes_out_on_time_without_a_robot(self):
        self.fake.delay = alerts.WHERE_SECONDS + 2
        started = time.monotonic()

        with self.assertLogs("hub.roidmi", "WARNING"):
            alert = self.error_push()

        self.assertLess(time.monotonic() - started, alerts.WHERE_SECONDS)
        self.assertEqual((len(self.sent), alert["map"], alert["robot_mm"]), (1, str(MAP_ID), None))


def app_map_problems(found):
    def integer(v):
        return isinstance(v, int) and not isinstance(v, bool)

    def point(p):
        return isinstance(p, list) and len(p) == 2 and all(map(integer, p))

    cell, origin, width, height = found["cell_mm"], found["origin_mm"], found["width"], found["height"]
    rules = {
        "cells of 50 mm": cell == 50,
        "an origin on the cell lines": point(origin) and origin[0] % 50 == 0 and origin[1] % 50 == 0,
        "one byte per cell": integer(width) and integer(height) and width > 0 and height > 0 and len(base64.b64decode(found["cells"])) == width * height,
        "a map id": isinstance(found["map"], str),
        "rooms with an id and a centre": all(isinstance(r["id"], str) and point(r["center_mm"]) for r in found["rooms"]),
        "zones with an id and corners": all(isinstance(z["id"], str) and all(map(point, z["polygon_mm"])) for z in found["zones"]),
        "a robot and a dock, or none": all(p is None or point(p) for p in (found["robot_mm"], found["dock_mm"])),
    }
    return [rule for rule, kept in rules.items() if not kept]


class ApiTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.phones = Phones(directory.name)
        _, self.token = self.phones.pair("Phone 1")
        self.bumper = FakeBumper()
        self.names = RoomNames(directory.name)
        self.build(Harness(self))

    def build(self, harness):
        self.harness = harness
        names, link = self.names, self.bumper.link()
        robots = public.Robots(link, lambda device: ecovacs.Ecovacs(link, device, names), [harness.driver])
        self.underTest = public.Api(self.phones, robots, names, "https://hub.example.test")

    def call(self, method, path, body=None):
        return self.underTest.handle(method, path, f"Bearer {self.token}", json.dumps(body).encode() if body else b"")

    def test_given_both_robots_when_listed_then_the_roidmi_follows_bumpers(self):
        status, body = self.call("GET", "/api/v1/robots")

        self.assertEqual(status, 200)
        self.assertEqual([(r["id"], r["kind"]) for r in body["robots"]], [("did-1", "ecovacs"), ("roidmi-1", "roidmi")])
        self.assertEqual(body["robots"][1], {"id": "roidmi-1", "kind": "roidmi", "name": "ROIDMI 1", "model": "roidmi.vacuum.v60", "online": False, "capabilities": [], "map": None})

    def test_given_the_roidmi_when_routed_then_its_driver_answers_without_bumper(self):
        self.assertEqual(self.call("GET", "/api/v1/robots/roidmi-1/status")[1]["activity"], "charging")
        self.assertEqual(self.call("POST", "/api/v1/robots/roidmi-1/dock")[1]["activity"], "returning")
        self.assertEqual(self.call("GET", "/api/v1/robots/roidmi-1/map")[0], 404)
        self.assertEqual(self.bumper.requests, [])

    def test_given_bumper_down_when_robots_are_listed_then_the_roidmi_still_is(self):
        self.bumper.post = mock.Mock(side_effect=ConnectionRefusedError("down"))

        with self.assertLogs("hub.public", "WARNING"):
            status, body = self.call("GET", "/api/v1/robots")

        self.assertEqual((status, [r["id"] for r in body["robots"]]), (200, ["roidmi-1"]))
        self.assertEqual(self.call("GET", "/api/v1/robots/roidmi-1/status")[0], 200)

    def test_given_the_roidmi_without_rooms_when_rooms_are_named_then_unsupported_and_nothing_stored(self):
        for path, body in (("rooms/1", {"map": "mid-1", "name": "Room 1"}), ("room-names", {"map": "mid-1", "names": {"1": "Room 1"}})):
            with self.subTest(path=path):
                method = "PUT" if path.startswith("rooms/") else "POST"
                status, answer = self.call(method, f"/api/v1/robots/roidmi-1/{path}", body)
                self.assertEqual((status, answer["error"]), (404, "unsupported"))
        self.assertEqual(self.names.get("roidmi-1", "mid-1"), {})

    def test_given_a_corrupt_map_file_when_robots_are_listed_then_both_are_without_the_roidmis_map(self):
        self.build(Harness(self, map_file=b"\x1f\x8b" + bytes(range(64)), names=self.names))
        self.harness.watch.tick(self.harness.driver, self.harness.gate)

        with self.assertLogs("hub.roidmi", "ERROR"):
            status, body = self.call("GET", "/api/v1/robots")

        self.assertEqual((status, [(r["id"], r["capabilities"]) for r in body["robots"]][1]), (200, ("roidmi-1", [])))
        self.assertEqual(self.call("GET", "/api/v1/robots/roidmi-1/map")[0], 404)

    def test_given_the_roidmi_with_its_map_when_a_room_is_renamed_then_kept_in_the_hub_and_nothing_sent(self):
        self.build(Harness(self, map_file=synthetic(), names=self.names))
        self.harness.watch.tick(self.harness.driver, self.harness.gate)
        sent = len(self.harness.robot.requests)

        status, _ = self.call("PUT", "/api/v1/robots/roidmi-1/rooms/2", {"map": str(MAP_ID), "name": "Study"})
        _, found = self.call("GET", "/api/v1/robots/roidmi-1/map")

        self.assertEqual(status, 200)
        self.assertEqual([(r["id"], r["name"]) for r in found["rooms"]], [("1", "Room B"), ("2", "Study")])
        self.assertEqual((found["live"], len(self.harness.robot.requests)), (False, sent))


    def test_given_a_map_off_the_cell_lines_when_served_then_it_keeps_every_rule_the_app_reads_it_by(self):
        frame = (0.05, -1.123, 0.524)
        fake = FakeTracker(NOW - 300)
        self.addCleanup(fake.close)
        fake.bodies["/map/"] = upload({**members(), "LastRecord/Grid.map": grid_map(frame=frame), "LastRecord/segMapFram": seg_map(frame=frame)})
        tracker = roidmi_tracker.Tracker(fake.url, clock=lambda: NOW)
        tracker.refresh()
        sources = {
            "the robot's upload": Harness(self, tracker=tracker, names=self.names),
            "the map file": Harness(self, map_file=synthetic({"x_min": 0.977, "y_min": -2.026}), names=self.names),
        }
        for source, harness in sources.items():
            with self.subTest(source=source):
                self.build(harness)
                harness.watch.tick(harness.driver, harness.gate)

                status, found = self.call("GET", "/api/v1/robots/roidmi-1/map")

                self.assertEqual(status, 200)
                self.assertTrue(found["rooms"])
                self.assertEqual(app_map_problems(found), [])


class StartTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.addCleanup(self.directory.cleanup)
        self.token_file = Path(self.directory.name) / "token"
        self.names = RoomNames(self.directory.name)
        self.threads = mock.patch("hub.threading.Thread")
        self.started = self.threads.start()
        self.addCleanup(self.threads.stop)

    def start(self, **env):
        with mock.patch.dict(os.environ, {"ROIDMI_TOKEN_FILE": str(self.token_file), **env}, clear=False):
            for key in ("ROIDMI_HOST", "ROIDMI_ID", "ROIDMI_PUSHES", "ROIDMI_RESUME", "ROIDMI_MAP_CLEANING", "ROIDMI_MAP_FILE", "ROIDMI_TRACKER_URL"):
                if key not in env:
                    os.environ.pop(key, None)
            return hub.start_roidmi(mock.Mock(), lambda m: None, self.directory.name, self.names)

    def test_given_an_address_and_a_token_when_started_then_one_roidmi_polled_on_its_thread(self):
        self.token_file.write_text(TOKEN + "\n")

        with self.assertLogs("hub", "INFO") as logs:
            robots = self.start(ROIDMI_HOST="127.0.0.1", ROIDMI_ID="roidmi-7")

        self.assertEqual([r.id for r in robots], ["roidmi-7"])
        self.started.return_value.start.assert_called_once_with()
        self.assertIn("pushes off, auto-resume off, map cleaning off", logs.output[-1])
        self.assertFalse([line for line in logs.output if TOKEN in line])

    def test_given_the_map_settings_when_started_then_the_driver_gets_the_flag_the_map_file_and_the_names(self):
        self.token_file.write_text(TOKEN)
        default = os.path.join(self.directory.name, "roidmi-map.gz")
        cases = (({}, default, False), ({"ROIDMI_MAP_CLEANING": "true"}, default, True), ({"ROIDMI_MAP_FILE": "/maps/roidmi.gz"}, "/maps/roidmi.gz", False))
        for env, path, map_cleaning in cases:
            with self.subTest(env=env), mock.patch("hub.roidmi.Roidmi") as driver, mock.patch("hub.roidmi_map.StaticMap") as static_map:
                with self.assertLogs("hub", "INFO") as logs:
                    self.start(ROIDMI_HOST="127.0.0.1", **env)
                static_map.assert_called_once_with(path)
                options = driver.call_args.kwargs
                self.assertEqual((options["map_cleaning"], options["static_map"], options["names"]), (map_cleaning, static_map.return_value, self.names))
                self.assertIn(f"map cleaning {'on' if map_cleaning else 'off'}", logs.output[-1])

    def test_given_a_tracker_url_when_started_then_the_driver_reads_it_on_its_own_thread_and_never_logs_it(self):
        self.token_file.write_text(TOKEN)
        url = "http://tracker.example.test:8080/"

        with mock.patch("hub.roidmi.Roidmi") as driver, self.assertLogs("hub", "INFO") as logs:
            self.start(ROIDMI_HOST="127.0.0.1", ROIDMI_TRACKER_URL=url)

        tracker = driver.call_args.kwargs["tracker"]
        self.assertIsInstance(tracker, roidmi_tracker.Tracker)
        self.assertIn(mock.call(target=tracker.run, args=mock.ANY, daemon=True), self.started.call_args_list)
        self.assertIn("tracker on", logs.output[-1])
        self.assertFalse([line for line in logs.output if "tracker.example" in line])

    def test_given_no_or_a_bad_tracker_url_when_started_then_no_tracker_and_the_url_never_logged(self):
        self.token_file.write_text(TOKEN)
        for url in ("", "tracker.example.test:8080", "ftp://tracker.example.test/"):
            with self.subTest(url=url), mock.patch("hub.roidmi.Roidmi") as driver, self.assertLogs("hub", "INFO") as logs:
                self.start(ROIDMI_HOST="127.0.0.1", ROIDMI_TRACKER_URL=url)
                self.assertIsNone(driver.call_args.kwargs["tracker"])
                self.assertIn("tracker off", logs.output[-1])
                self.assertFalse([line for line in logs.output if "tracker.example" in line])

    def test_given_pushes_on_when_started_then_the_watch_sends(self):
        self.token_file.write_text(TOKEN)

        with self.assertLogs("hub", "INFO") as logs:
            self.start(ROIDMI_HOST="127.0.0.1", ROIDMI_PUSHES="true")

        self.assertIn("pushes on", logs.output[-1])

    def test_given_auto_resume_on_when_started_then_the_watch_resumes(self):
        self.token_file.write_text(TOKEN)

        with mock.patch("hub.roidmi.Watch") as watch, self.assertLogs("hub", "INFO") as logs:
            self.start(ROIDMI_HOST="127.0.0.1", ROIDMI_RESUME="true")

        self.assertTrue(watch.call_args.kwargs["resumes"])
        self.assertIn("auto-resume on", logs.output[-1])

    def test_given_no_address_or_no_token_or_a_bad_token_when_started_then_no_roidmi(self):
        for env, token in (({}, TOKEN), ({"ROIDMI_HOST": "127.0.0.1"}, None), ({"ROIDMI_HOST": "127.0.0.1"}, "not-a-token"), ({"ROIDMI_HOST": "127.0.0.1"}, TOKEN[:30])):
            with self.subTest(env=env, token=token):
                if token is None:
                    self.token_file.unlink(missing_ok=True)
                else:
                    self.token_file.write_text(token)
                with self.assertLogs("hub", "INFO"):
                    self.assertEqual(self.start(**env), [])
        self.started.assert_not_called()


class SecretTest(unittest.TestCase):
    def test_given_failures_and_retries_when_logged_then_the_token_never_appears(self):
        harness = Harness(self)
        harness.robot.script = [drop, error(-9999)]
        root = logging.getLogger()
        with self.assertLogs(root, "DEBUG") as logs:
            harness.driver.status()
            harness.robot.script = [error(-9999)]
            with self.assertRaises(errors.ApiError):
                harness.driver.control("pause")

        self.assertFalse([line for line in logs.output if TOKEN in line or "never-read" in line])


if __name__ == "__main__":
    unittest.main()
