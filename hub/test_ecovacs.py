import base64
import http.client
import json
import threading
import unittest
import urllib.error
from pathlib import Path

import ecovacs
import errors
from bumper_fake import DEVICE, Fail, FakeBumper, Names, blob, fixture, map_answers, piece, robot, trace_answers

CONTRACT = Path(__file__).resolve().parent.parent / "contract" / "api" / "v1"


def contract(name):
    return json.loads((CONTRACT / f"{name}.json").read_text())


class LinkTest(unittest.TestCase):
    def test_given_a_command_when_sent_then_bumper_gets_the_apps_request(self):
        fake = FakeBumper({"getBattery": {"value": 80}})

        self.assertEqual(fake.link().command(DEVICE, "getBattery", {}), {"value": 80})
        self.assertEqual(
            fake.requests,
            [
                (
                    "http://bumper.test/api/iot/devmanager.do",
                    {
                        "cmdName": "getBattery",
                        "payload": {
                            "header": {"ts": "1700000000000", "tzm": 330, "pri": "1", "ver": "0.0.50"},
                            "body": {"data": {}},
                        },
                        "toId": "did-1",
                        "toRes": "res-1",
                        "toType": "cls-1",
                        "payloadType": "j",
                        "td": "q",
                    },
                )
            ],
        )

    def test_given_bumper_down_or_failing_when_called_then_unreachable(self):
        for failure in (
            ConnectionRefusedError("down"),
            urllib.error.HTTPError("u", 500, "boom", {}, None),
            ValueError("not json"),
            http.client.IncompleteRead(b"{"),
            http.client.RemoteDisconnected("gone"),
        ):
            with self.subTest(failure=failure):
                fake = FakeBumper({"getBattery": failure})
                with self.assertRaises(errors.ApiError) as raised:
                    fake.link().command(DEVICE, "getBattery", {})
                self.assertEqual((raised.exception.status, raised.exception.code), (502, "unreachable"))

    def test_given_a_refusal_when_called_then_refused_with_the_detail(self):
        for answer, detail in ((Fail("wait for response timed out"), "wait for response timed out"), (Fail("busy", code=3), "busy (3)")):
            with self.subTest(detail=detail):
                with self.assertRaises(ecovacs.Refused) as raised:
                    FakeBumper({"getBattery": answer}).link().command(DEVICE, "getBattery", {})
                self.assertEqual(raised.exception.detail, detail)


class StatusTest(unittest.TestCase):
    def test_given_a_room_clean_when_read_then_matches_the_contract(self):
        self.assertEqual(robot(FakeBumper(fixture("status_cleaning"))).status(), contract("status"))

    def test_given_a_full_robot_on_the_dock_when_read_then_docked_without_job_figures(self):
        status = robot(FakeBumper(fixture("status_docked"))).status()

        self.assertEqual((status["activity"], status["charging"], status["errors"]), ("docked", True, []))
        self.assertEqual(status["clean"], {"mode": None, "area_m2": None, "seconds": None})

    def test_given_each_state_when_read_then_the_apps_activity(self):
        for clean, charge, battery, activity in (
            ({"state": "clean", "cleanState": {"motionState": "pause"}}, None, None, "paused"),
            ({"state": "goCharging"}, None, None, "returning"),
            ({"state": "idle"}, {"isCharging": 1, "mode": "slot"}, {"value": 99}, "charging"),
            ({"state": "idle"}, {"isCharging": 0, "mode": "slot"}, {"value": 99}, "docked"),
            ({"state": "idle"}, {"isCharging": 0}, {"value": 99}, "idle"),
            ({"state": "idle"}, None, None, "idle"),
            ({"state": "relocating"}, None, None, "unknown"),
        ):
            with self.subTest(activity=activity):
                answers = {"getCleanInfo_V2": clean}
                answers.update({k: v for k, v in (("getChargeState", charge), ("getBattery", battery)) if v})
                self.assertEqual(robot(FakeBumper(answers)).status()["activity"], activity)

    def test_given_optional_reads_refused_when_read_then_status_still_answers(self):
        status = robot(FakeBumper({"getCleanInfo_V2": {"state": "idle"}})).status()

        self.assertEqual((status["battery"], status["charging"], status["errors"]), (None, False, []))

    def test_given_the_clean_info_refused_when_read_then_refused(self):
        with self.assertRaises(errors.ApiError) as raised:
            robot(FakeBumper()).status()

        self.assertEqual((raised.exception.status, raised.exception.code), (409, "refused"))

    def test_given_a_robot_timeout_when_read_then_unreachable(self):
        with self.assertRaises(errors.ApiError) as raised:
            robot(FakeBumper({"getCleanInfo_V2": Fail("Timed Out")})).status()

        self.assertEqual(raised.exception.code, "unreachable")


class CleanTest(unittest.TestCase):
    def clean(self, request):
        fake = FakeBumper({"getCleanInfo_V2": {"state": "clean"}, "clean_V2": {}})
        robot(fake).clean(request)
        return fake.sent("clean_V2")

    def test_given_each_mode_when_started_then_the_apps_command(self):
        self.assertEqual(self.clean(contract("clean_auto_request")), [{"act": "start", "content": {"type": "auto"}}])
        self.assertEqual(
            self.clean(contract("clean_rooms_request")), [{"act": "start", "content": {"type": "spotArea", "value": "6,1"}}]
        )
        self.assertEqual(
            self.clean(contract("clean_area_request")),
            [{"act": "start", "content": {"type": "customArea", "value": "-300,200,100,600;"}}],
        )

    def test_given_a_small_area_when_started_then_sent_as_it_is(self):
        self.assertEqual(
            self.clean({"mode": "area", "area_mm": [[-20000, 20000], [-19975, 19990]]}),
            [{"act": "start", "content": {"type": "customArea", "value": "-20000,19990,-19975,20000;"}}],
        )

    def test_given_spot_when_started_then_unsupported(self):
        with self.assertRaises(errors.ApiError) as raised:
            self.clean({"mode": "spot"})

        self.assertEqual((raised.exception.status, raised.exception.code), (404, "unsupported"))

    def test_given_bad_requests_when_started_then_400_and_nothing_sent(self):
        for request in (
            {},
            {"mode": "edge"},
            {"mode": "rooms"},
            {"mode": "rooms", "rooms": []},
            {"mode": "rooms", "rooms": [6]},
            {"mode": "area", "area_mm": [[1, 2]]},
            {"mode": "area", "area_mm": [[1, 2], [3, "4"]]},
            {"mode": "area", "area_mm": [[1, 2], [3, True]]},
            {"mode": "area", "area_mm": [[5, 0], [5, 300]]},
            {"mode": "area", "area_mm": [[0, 7], [300, 7]]},
            {"mode": "area", "area_mm": [[0, 0], [300, 20050]]},
        ):
            with self.subTest(request=request):
                fake = FakeBumper()
                with self.assertRaises(errors.ApiError) as raised:
                    robot(fake).clean(request)
                self.assertEqual((raised.exception.status, fake.requests), (400, []))

    def test_given_each_control_when_sent_then_the_apps_command(self):
        for action, name, data in (
            ("pause", "clean_V2", {"act": "pause"}),
            ("resume", "clean_V2", {"act": "resume"}),
            ("stop", "clean_V2", {"act": "stop"}),
            ("dock", "charge", {"act": "go"}),
            ("locate", "playSound", {}),
        ):
            with self.subTest(action=action):
                fake = FakeBumper({"getCleanInfo_V2": {"state": "idle"}, name: {}})
                robot(fake).control(action)
                self.assertEqual((fake.names()[0], fake.sent()[0]), (name, data))


class SettingsTest(unittest.TestCase):
    def test_given_the_robots_settings_when_read_then_matches_the_contract(self):
        self.assertEqual(robot(FakeBumper(fixture("settings"))).settings(), contract("settings"))

    def test_given_settings_the_robot_refuses_when_read_then_left_out(self):
        settings = robot(FakeBumper()).settings()

        self.assertEqual(
            settings,
            {
                "fan": None,
                "water": None,
                "mop_attached": False,
                "passes": None,
                "dnd": None,
                "volume": None,
                "volume_max": 10,
                "switches": {},
                "network": None,
            },
        )

    def test_given_each_value_when_read_then_the_apps_mapping(self):
        for speed, fan in ((1000, "quiet"), (0, "standard"), (1, "max"), (2, "max_plus"), (7, None)):
            with self.subTest(fan=fan):
                self.assertEqual(robot(FakeBumper({"getSpeed": {"speed": speed}})).settings()["fan"], fan)
        for amount, water in ((1, "low"), (2, "medium"), (3, "high"), (4, "ultra")):
            with self.subTest(water=water):
                settings = robot(FakeBumper({"getWaterInfo": {"enable": 1, "amount": amount}})).settings()
                self.assertEqual((settings["water"], settings["mop_attached"]), (water, True))

    def test_given_a_dnd_window_the_hub_cannot_read_when_read_then_the_apps_defaults(self):
        dnd = robot(FakeBumper({"getBlock": {"enable": 1, "start": "25:0", "end": "x"}})).settings()["dnd"]

        self.assertEqual(dnd, {"enabled": True, "start": "22:00", "end": "08:00"})

    def test_given_a_patch_when_sent_then_the_apps_commands_in_order(self):
        fake = FakeBumper(fixture("settings"), {n: {} for n in ("setSpeed", "setBlock", "setAutoEmpty")})

        robot(fake).patch_settings(contract("settings_request"))

        writes = [(n, d) for n, d in zip(fake.names(), fake.sent()) if n.startswith("set")]
        self.assertEqual(
            writes,
            [
                ("setSpeed", {"speed": 1}),
                ("setBlock", {"enable": 1, "start": "22:0", "end": "8:5"}),
                ("setAutoEmpty", {"enable": 0}),
            ],
        )

    def test_given_every_writable_setting_when_patched_then_each_command(self):
        for change, write in (
            ({"water": "ultra"}, ("setWaterInfo", {"amount": 4})),
            ({"passes": 2}, ("setCleanCount", {"count": 2})),
            ({"volume": 0}, ("setVolume", {"volume": 0})),
            ({"switches": {"continuous_cleaning": False}}, ("setBreakPoint", {"enable": 0})),
            ({"switches": {"advanced_mode": True}}, ("setAdvancedMode", {"enable": 1})),
            ({"switches": {"true_detect": True}}, ("setTrueDetect", {"enable": 1})),
        ):
            with self.subTest(change=change):
                fake = FakeBumper({write[0]: {}})
                robot(fake).patch_settings(change)
                self.assertEqual((fake.names()[0], fake.sent()[0]), write)

    def test_given_a_bad_patch_when_sent_then_400_and_nothing_written(self):
        for change in (
            {"fan": "turbo"},
            {"passes": 0},
            {"passes": True},
            {"volume": -1},
            {"mop_attached": True},
            {"volume_max": 5},
            {"dnd": {"enabled": True, "start": "24:00", "end": "08:00"}},
            {"dnd": {"enabled": 1, "start": "22:00", "end": "08:00"}},
            {"dnd": {"start": "22:00", "end": "08:00"}},
            {"switches": {"auto_empty": 1}},
            {"switches": {"child_lock": True}},
            {"fan": "max", "water": "flood"},
        ):
            with self.subTest(change=change):
                fake = FakeBumper()
                with self.assertRaises(errors.ApiError) as raised:
                    robot(fake).patch_settings(change)
                self.assertEqual((raised.exception.status, fake.requests), (400, []))


class ConsumablesTest(unittest.TestCase):
    def test_given_the_robots_parts_when_read_then_matches_the_contract(self):
        fake = FakeBumper(fixture("consumables"))

        self.assertEqual(robot(fake).consumables(), contract("consumables"))
        self.assertEqual(fake.sent("getLifeSpan"), [["brush", "sideBrush", "heap", "unitCare", "dModule"]])

    def test_given_odd_numbers_when_read_then_percent_clamped(self):
        fake = FakeBumper({"getLifeSpan": [{"type": "brush", "left": 500, "total": 400}, {"type": "dModule", "left": 5, "total": 0}]})

        self.assertEqual([c["percent"] for c in robot(fake).consumables()["consumables"]], [100, 0])

    def test_given_a_reset_when_sent_then_the_apps_command(self):
        for name, kind in (("main_brush", "brush"), ("side_brush", "sideBrush"), ("filter", "heap"), ("unit_care", "unitCare"), ("fragrance", "dModule")):
            with self.subTest(name=name):
                fake = FakeBumper({"resetLifeSpan": {}})
                robot(fake).reset_consumable(name)
                self.assertEqual(fake.sent("resetLifeSpan"), [{"type": kind}])

    def test_given_an_unknown_part_when_reset_then_unsupported(self):
        with self.assertRaises(errors.ApiError) as raised:
            robot(FakeBumper()).reset_consumable("mop")

        self.assertEqual(raised.exception.code, "unsupported")


class MapTest(unittest.TestCase):
    def test_given_the_map_pieces_when_read_then_matches_the_contract(self):
        fake = FakeBumper(map_answers())

        self.assertEqual(robot(fake, Names({("did-1", "mid-1"): {"1": "Room 1"}})).map(), contract("map"))
        self.assertEqual(fake.sent("getMinorMap"), [{"mid": "mid-1", "pieceIndex": 36, "type": "ol"}])
        self.assertIn({"mid": "mid-1", "mssid": "1", "type": "ar", "msid": "77"}, fake.sent("getMapSubSet"))
        self.assertIn({"mid": "mid-1", "mssid": "0", "type": "vw"}, fake.sent("getMapSubSet"))

    def test_given_the_apps_two_piece_map_when_read_then_the_empty_pieces_skipped_and_the_room_drawn(self):
        fake = FakeBumper(map_answers({27: piece(lambda r, c: 1), 36: piece(lambda r, c: 2)}))
        fake.answers["getMapSet"] = lambda d: {"msid": "77", "subsets": [{"mssid": "4"}]} if d["type"] == "ar" else {"subsets": []}
        fake.answers["getMapSubSet"] = {"compress": 1, "center": "0,0", "value": blob(b"-500,-500;500,-500;500,500;-500,500")}

        answer = robot(fake).map()

        raw = base64.b64decode(answer["cells"])
        self.assertEqual((answer["width"], answer["height"], answer["origin_mm"]), (200, 200, [-5000, -5000]))
        self.assertEqual([raw[95 * 200 + 95], raw[50 * 200 + 50], raw[150 * 200 + 150], raw[50 * 200 + 150]], [4, 1, 2, 0])
        self.assertEqual(raw.count(4), 100)
        self.assertEqual(sorted(d["pieceIndex"] for d in fake.sent("getMinorMap")), [27, 36])
        self.assertEqual(answer["rooms"], [{"id": "4", "name": "", "center_mm": [0, 0]}])

    def test_given_no_map_in_use_when_read_then_none(self):
        self.assertIsNone(robot(FakeBumper({"getCachedMapInfo": {"info": [{"mid": "9", "using": 0}]}})).map())

    def test_given_a_compressed_room_without_a_center_when_read_then_decoded_and_centred(self):
        fake = FakeBumper(map_answers())
        fake.answers["getMapSet"] = lambda d: {"subsets": [{"mssid": "4"}]} if d["type"] == "ar" else {"subsets": []}
        fake.answers["getMapSubSet"] = {"compress": 1, "value": blob(b"0,0;100,0;100,50;0,50")}

        rooms = robot(fake).map()["rooms"]

        self.assertEqual(rooms, [{"id": "4", "name": "", "center_mm": [50, 25]}])

    def test_given_a_piece_the_hub_cannot_read_when_read_then_unreachable(self):
        fake = FakeBumper(map_answers())
        fake.answers["getMinorMap"] = {"pieceValue": "bm90IGx6bWE="}

        with self.assertRaises(errors.ApiError) as raised:
            robot(fake).map()

        self.assertEqual(raised.exception.code, "unreachable")

    def test_given_positions_when_read_then_matches_the_contract(self):
        self.assertEqual(robot(FakeBumper(map_answers())).positions(), contract("positions"))

    def test_given_invalid_positions_when_read_then_none(self):
        fake = FakeBumper(map_answers())
        fake.answers["getPos_V2"] = {"deebotPos": {"x": 1, "y": 2, "invalid": 1}, "chargePos": []}

        self.assertEqual(robot(fake).positions(), {"map": "mid-1", "robot_mm": None, "dock_mm": None})

    def test_given_positions_without_an_invalid_flag_when_read_then_valid_as_in_the_app(self):
        fake = FakeBumper(map_answers())
        fake.answers["getPos_V2"] = {"deebotPos": {"x": 1, "y": 2}, "chargePos": [{"x": 3, "y": 4}]}

        self.assertEqual(robot(fake).positions(), {"map": "mid-1", "robot_mm": [1, 2], "dock_mm": [3, 4]})


def walk(count, start=0):
    return [(start + i, -i, i % 7 != 0) for i in range(count)]


class TraceTest(unittest.TestCase):
    def starts(self, fake):
        return [d["traceStart"] for d in fake.sent("getMapTrace")]

    def test_given_the_robots_trace_when_read_then_matches_the_contract(self):
        fake = FakeBumper(trace_answers([(10, 20, True), (15, 20, True), (40, 60, False)]))

        self.assertEqual(robot(fake).trace(0), contract("trace"))

    def test_given_points_in_centimetres_when_read_then_millimetres_with_the_pen_up_flag(self):
        fake = FakeBumper(trace_answers([(-300, 1234, False), (32767, -32768, True)]))

        self.assertEqual(robot(fake).trace(0)["points"], [[-3000, 12340, False], [327670, -327680, True]])

    def test_given_more_than_a_page_when_read_then_pages_are_joined_in_order(self):
        fake = FakeBumper(trace_answers(walk(450)))

        answer = robot(fake).trace(0)

        self.assertEqual(answer["points"], [[x * 10, y * 10, c] for x, y, c in walk(450)])
        self.assertEqual(self.starts(fake), [0, 200, 400])

    def test_given_points_already_seen_when_read_since_then_only_the_new_pages_are_asked(self):
        fake = FakeBumper(trace_answers(walk(450)))

        answer = robot(fake).trace(400, "trace-1")

        self.assertEqual((answer["start"], answer["total"], len(answer["points"])), (400, 450, 50))
        self.assertEqual(self.starts(fake), [400])

    def test_given_nothing_new_when_read_since_the_end_then_no_points(self):
        fake = FakeBumper(trace_answers(walk(450)))

        answer = robot(fake).trace(450, "trace-1")

        self.assertEqual((answer["start"], answer["points"]), (450, []))
        self.assertEqual(self.starts(fake), [450])

    def test_given_a_long_trace_when_read_then_one_answer_holds_at_most_the_limit(self):
        fake = FakeBumper(trace_answers(walk(ecovacs.TRACE_POINTS + 250)))

        first = robot(fake).trace(0)
        rest = robot(fake).trace(first["start"] + len(first["points"]), first["trace"])

        self.assertEqual(len(first["points"]), ecovacs.TRACE_POINTS)
        self.assertEqual((rest["start"], len(rest["points"])), (ecovacs.TRACE_POINTS, 250))
        self.assertEqual(self.starts(fake), [0, 200, 400, 600, 800, 1000, 1200])

    def test_given_bumper_counting_more_points_than_it_sends_when_read_then_stops_at_the_first_empty_page(self):
        pages = trace_answers(walk(250))["getMapTrace"]
        fake = FakeBumper({"getMapTrace": lambda data: {**pages(data), "totalCount": 900}})

        answer = robot(fake).trace(0)

        self.assertEqual((answer["total"], len(answer["points"])), (900, 250))
        self.assertEqual(self.starts(fake), [0, 200, 250])

    def test_given_the_robot_timing_out_mid_job_when_the_trace_is_read_then_unreachable_and_the_trail_is_not_restarted(self):
        fake = FakeBumper({"getMapTrace": Fail("wait for response timed out")})

        with self.assertRaises(errors.ApiError) as raised:
            robot(fake).trace(400, "trace-1")

        self.assertEqual(raised.exception.code, "unreachable")
        self.assertEqual(self.starts(fake), [400])

    def test_given_a_later_page_timing_out_when_read_then_the_pages_before_it_are_sent(self):
        pages = trace_answers(walk(450))["getMapTrace"]
        fake = FakeBumper({"getMapTrace": lambda d: Fail("wait for response timed out") if d["traceStart"] == 200 else pages(d)})

        answer = robot(fake).trace(0)

        self.assertEqual((answer["start"], len(answer["points"])), (0, 200))

    def test_given_the_app_caught_up_when_the_robot_refuses_or_drops_the_id_then_nothing_new_at_the_same_point(self):
        pages = trace_answers(walk(600))["getMapTrace"]
        for label, at_end in (
            ("refused", lambda d: Fail("no data")),
            ("no id", lambda d: {k: v for k, v in pages(d).items() if k != "tid"}),
        ):
            with self.subTest(label):
                fake = FakeBumper({"getMapTrace": lambda d, at_end=at_end: at_end(d) if d["traceStart"] >= 600 else pages(d)})

                answer = robot(fake).trace(600, "trace-1")

                self.assertEqual(answer, {"trace": "trace-1", "start": 600, "total": 600, "points": []})
                self.assertEqual(self.starts(fake), [600])

    def test_given_the_app_caught_up_when_the_robot_answers_with_its_id_then_nothing_new_and_no_restart(self):
        fake = FakeBumper(trace_answers(walk(600)))

        answer = robot(fake).trace(600, "trace-1")

        self.assertEqual(answer, {"trace": "trace-1", "start": 600, "total": 600, "points": []})

    def test_given_bumper_slow_to_answer_when_many_pages_are_due_then_the_answer_has_what_was_read_within_the_budget(self):
        ticks = iter(range(0, 1000, 4))
        fake = FakeBumper(trace_answers(walk(1000)))
        underTest = ecovacs.Ecovacs(fake.link(), DEVICE, Names(), monotonic=lambda: next(ticks))

        answer = underTest.trace(0)

        self.assertEqual((answer["start"], len(answer["points"]), answer["total"]), (0, 600, 1000))
        self.assertEqual(self.starts(fake), [0, 200, 400])

    def test_given_a_trace_shorter_than_since_when_read_without_its_id_then_starts_again_from_zero(self):
        fake = FakeBumper(trace_answers(walk(30)))

        answer = robot(fake).trace(400)

        self.assertEqual((answer["start"], len(answer["points"])), (0, 30))

    def test_given_the_robot_moving_while_pages_are_read_then_the_total_is_the_latest(self):
        points = walk(450)
        answer = trace_answers(points)["getMapTrace"]

        def growing(data):
            points.extend(walk(10, start=len(points)))
            return answer(data)

        answer_read = robot(FakeBumper({"getMapTrace": growing})).trace(0)

        self.assertEqual((answer_read["total"], len(answer_read["points"])), (480, 480))

    def test_given_a_new_job_starting_while_pages_are_read_then_only_the_first_jobs_points(self):
        first, second = trace_answers(walk(450))["getMapTrace"], trace_answers(walk(450, 7), tid="trace-2")["getMapTrace"]
        fake = FakeBumper({"getMapTrace": lambda data: first(data) if data["traceStart"] == 0 else second(data)})

        answer = robot(fake).trace(0)

        self.assertEqual((answer["trace"], answer["total"], len(answer["points"])), ("trace-1", 450, 200))

    def test_given_a_new_job_with_a_shorter_trace_when_read_since_then_starts_again_from_zero(self):
        fake = FakeBumper(trace_answers(walk(30), tid="trace-2"))

        answer = robot(fake).trace(400, "trace-1")

        self.assertEqual((answer["trace"], answer["start"], len(answer["points"])), ("trace-2", 0, 30))

    def test_given_a_new_job_with_a_longer_trace_when_read_since_then_starts_again_from_zero(self):
        fake = FakeBumper(trace_answers(walk(450), tid="trace-2"))

        answer = robot(fake).trace(100, "trace-1")

        self.assertEqual((answer["trace"], answer["start"], len(answer["points"])), ("trace-2", 0, 450))

    def test_given_no_trace_when_read_then_empty(self):
        for answers in ({}, trace_answers([], tid=""), {"getMapTrace": {"tid": "", "totalCount": "x"}}):
            with self.subTest(answers=answers):
                self.assertEqual(robot(FakeBumper(answers)).trace(0), {"trace": None, "start": 0, "total": 0, "points": []})

    def test_given_a_trace_bumper_cant_send_whole_when_read_then_unreachable(self):
        fake = FakeBumper({"getMapTrace": {"tid": "trace-1", "totalCount": 3, "traceValue": blob(bytes(5 * (ecovacs.TRACE_PAGE + 1)))}})

        with self.assertRaises(errors.ApiError) as raised:
            robot(fake).trace(0)

        self.assertEqual(raised.exception.code, "unreachable")

    def test_given_the_robots_capabilities_when_listed_then_it_has_a_trace(self):
        self.assertIn("trace", robot(FakeBumper()).summary()["capabilities"])


class ZonesTest(unittest.TestCase):
    def setUp(self):
        self.stored = {"0": "[0,0,0,100,100,100,100,0]", "2": "[0,0,50,100,100,0]"}
        self.next_id = 10
        self.fake = FakeBumper(map_answers())
        self.fake.answers["getMapSet"] = lambda d: {"subsets": [{"mssid": m} for m in self.stored]} if d["type"] == "vw" else {"subsets": []}
        self.fake.answers["getMapSubSet"] = lambda d: {"value": self.stored[d["mssid"]]}
        self.fake.answers["setMapSubSet"] = self.set_subset
        self.underTest = robot(self.fake)

    def set_subset(self, data):
        if data["act"] == "add":
            mssid = str(self.next_id)
            self.next_id += 1
            self.stored[mssid] = data["value"]
            return {"mssid": mssid}
        del self.stored[data["mssid"]]
        return {}

    def writes(self):
        return self.fake.sent("setMapSubSet")

    def raised(self, request):
        with self.assertRaises(errors.ApiError) as raised:
            self.underTest.put_zones(request)
        return raised.exception

    def test_given_the_zones_when_read_then_matches_the_contract(self):
        self.assertEqual(self.underTest.zones(), contract("zones"))

    def test_given_a_resize_and_an_add_when_put_then_add_verify_delete_and_the_read_back(self):
        answer = self.underTest.put_zones(contract("zones_request"))

        self.assertEqual(
            self.writes(),
            [
                {"act": "add", "mid": "mid-1", "type": "vw", "value": "[0,0,0,300,300,300,300,0]"},
                {"act": "del", "mid": "mid-1", "type": "vw", "mssid": "0"},
                {"act": "add", "mid": "mid-1", "type": "vw", "value": "[400,0,400,300,700,300,700,0]"},
                {"act": "del", "mid": "mid-1", "type": "vw", "mssid": "2"},
            ],
        )
        self.assertEqual(
            [(z["id"], z["polygon_mm"]) for z in answer["zones"]],
            [("10", [[0, 0], [0, 300], [300, 300], [300, 0]]), ("11", [[400, 0], [400, 300], [700, 300], [700, 0]])],
        )
        self.assertEqual(answer["etag"], self.underTest.zones()["etag"])

    def test_given_an_add_answered_without_an_id_when_put_then_verified_by_its_corners(self):
        def add_without_id(data):
            self.set_subset(data)
            return None

        self.fake.answers["setMapSubSet"] = add_without_id

        answer = self.underTest.put_zones(contract("zones_request"))

        self.assertEqual(len(answer["zones"]), 2)
        self.assertEqual([w["act"] for w in self.writes()], ["add", "del", "add", "del"])

    def test_given_the_same_list_when_put_then_nothing_written(self):
        current = self.underTest.zones()

        self.assertEqual(self.underTest.put_zones(current), current)
        self.assertEqual(self.writes(), [])

    def test_given_a_rectangle_listed_from_another_corner_when_put_then_nothing_written(self):
        current = self.underTest.zones()
        current["zones"][0]["polygon_mm"] = [[100, 100], [100, 0], [0, 0], [0, 100]]

        self.underTest.put_zones(current)

        self.assertEqual(self.writes(), [])

    def test_given_a_stale_etag_when_put_then_changed_with_the_zones_now(self):
        request = contract("zones_request")
        self.stored["5"] = "[0,0,0,10,10,10,10,0]"

        error = self.raised(request)

        self.assertEqual((error.status, error.code, error.detail), (409, "changed", "zones_changed"))
        self.assertEqual(error.body()["etag"], self.underTest.zones()["etag"])
        self.assertEqual(self.writes(), [])

    def test_given_another_map_in_use_when_put_then_map_changed(self):
        self.fake.answers["getCachedMapInfo"] = {"info": [{"mid": "mid-2", "using": 1}]}

        error = self.raised(contract("zones_request"))

        self.assertEqual((error.status, error.detail, error.body()["map"]), (409, "map_changed", "mid-2"))
        self.assertEqual(self.writes(), [])

    def test_given_a_zone_the_robot_did_not_keep_when_put_then_refused_and_the_original_stays(self):
        self.fake.answers["setMapSubSet"] = lambda d: {"mssid": "10"} if d["act"] == "add" else {}

        error = self.raised(contract("zones_request"))

        self.assertEqual((error.status, error.code, error.detail), (409, "refused", "zone_not_stored"))
        self.assertEqual([w["act"] for w in self.writes()], ["add"])
        self.assertEqual(set(self.stored), {"0", "2"})

    def test_given_the_original_gone_after_the_add_when_put_then_changed_without_deleting(self):
        def add_and_lose(data):
            answer = self.set_subset(data)
            self.stored.pop("0", None)
            return answer

        self.fake.answers["setMapSubSet"] = add_and_lose

        error = self.raised(contract("zones_request"))

        self.assertEqual((error.code, error.detail), ("changed", "zones_changed"))
        self.assertEqual([w["act"] for w in self.writes()], ["add"])

    def test_given_a_write_that_times_out_when_put_then_unreachable_zones_unknown_with_the_read_back(self):
        self.fake.answers["setMapSubSet"] = Fail("wait for response timed out")

        error = self.raised(contract("zones_request"))

        self.assertEqual((error.status, error.code, error.detail), (502, "unreachable", "zones_unknown"))
        self.assertEqual(error.body()["zones"], contract("zones")["zones"])

    def test_given_bumper_gone_after_a_write_when_put_then_unreachable_without_a_read_back(self):
        def add_then_down(data):
            self.fake.answers["getMapSet"] = ConnectionRefusedError("down")
            return self.set_subset(data)

        self.fake.answers["setMapSubSet"] = add_then_down

        with self.assertLogs("hub.ecovacs", "WARNING"):
            error = self.raised(contract("zones_request"))

        self.assertEqual((error.code, error.detail), ("unreachable", "zones_unknown"))
        self.assertNotIn("zones", error.body())

    def test_given_two_puts_at_once_when_sent_then_the_second_waits_for_the_first(self):
        entered = threading.Event()
        release = threading.Event()

        order = []

        def slow_add(data):
            order.append(("in", threading.current_thread().name))
            entered.set()
            release.wait(5)
            order.append(("out", threading.current_thread().name))
            return self.set_subset(data)

        self.fake.answers["setMapSubSet"] = slow_add
        first = threading.Thread(target=self.underTest.put_zones, args=(contract("zones_request"),))
        first.start()
        entered.wait(5)
        second = {}
        other = threading.Thread(target=lambda: second.update(error=self.raised(contract("zones_request"))))
        other.start()
        other.join(0.3)
        self.assertTrue(other.is_alive())
        release.set()
        first.join(5)
        other.join(5)

        self.assertEqual((second["error"].code, second["error"].detail), ("changed", "zones_changed"))
        self.assertEqual({name for _, name in order}, {first.name})
        self.assertEqual([step for step, _ in order], ["in", "out"] * 4)

    def test_given_a_cut_off_answer_during_a_write_when_put_then_zones_unknown_with_the_read_back(self):
        def add_then_cut(data):
            self.set_subset(data)
            raise http.client.IncompleteRead(b"{")

        self.fake.answers["setMapSubSet"] = add_then_cut

        error = self.raised(contract("zones_request"))

        self.assertEqual((error.status, error.detail), (502, "zones_unknown"))
        self.assertEqual(error.body()["etag"], self.underTest.zones()["etag"])

    def test_given_any_other_failure_during_a_write_when_put_then_zones_unknown_logged_with_the_read_back(self):
        self.fake.answers["setMapSubSet"] = RuntimeError("bug")

        with self.assertLogs("hub.ecovacs", "ERROR"):
            error = self.raised(contract("zones_request"))

        self.assertEqual((error.status, error.detail), (502, "zones_unknown"))
        self.assertEqual(error.body()["zones"], contract("zones")["zones"])

    def test_given_a_refused_write_when_put_then_refused(self):
        self.fake.answers["setMapSubSet"] = Fail("full", code=5)

        self.assertEqual(self.raised(contract("zones_request")).code, "refused")

    def test_given_a_polygon_zone_when_kept_then_left_alone_and_when_changed_then_400(self):
        current = self.underTest.zones()
        current["zones"] = current["zones"][1:]

        self.underTest.put_zones(current)

        self.assertEqual(self.writes(), [{"act": "del", "mid": "mid-1", "type": "vw", "mssid": "0"}])
        current = self.underTest.zones()
        current["zones"][0]["polygon_mm"] = [[0, 0], [60, 100], [100, 0]]
        self.assertEqual(self.raised(current).status, 400)

    def test_given_bad_requests_when_put_then_400_and_nothing_written(self):
        etag = contract("zones")["etag"]
        square = [[0, 0], [0, 300], [300, 300], [300, 0]]
        good = {"polygon_mm": [[400, 0], [400, 300], [700, 300], [700, 0]]}
        for request in (
            {"zones": []},
            {"etag": etag},
            {"etag": etag, "zones": [{"kind": "no_mop", "polygon_mm": square}]},
            {"etag": etag, "zones": [{"polygon_mm": [[0, 0], [300, 300], [600, 0]]}]},
            {"etag": etag, "zones": [{"polygon_mm": [[0, 0], [0, "1"]]}]},
            {"etag": etag, "zones": [{"id": "9", "polygon_mm": square}]},
            {"etag": etag, "zones": [{"id": 0, "polygon_mm": square}]},
            {"etag": etag, "zones": [{"id": "", "polygon_mm": square}]},
            {"etag": etag, "zones": [{"id": "0", "polygon_mm": square}, {"id": "0", "polygon_mm": square}]},
            {"etag": etag, "zones": [good, {"polygon_mm": [[0, 0], [0, 250], [300, 250], [300, 0]]}]},
            {"etag": etag, "zones": [good, {"id": "0", "polygon_mm": [[0, 0], [0, 100], [90, 100], [90, 0]]}]},
            {"etag": etag, "zones": [good, {"polygon_mm": [[0, 0], [0, 300], [299, 300], [299, 0]]}]},
            {"etag": etag, "zones": [good, {"polygon_mm": [[19800, 0], [19800, 300], [20050, 300], [20050, 0]]}]},
            {"etag": etag, "zones": [{"polygon_mm": [[x, 0], [x, 300], [x + 300, 300], [x + 300, 0]]} for x in range(0, 21 * 400, 400)]},
        ):
            with self.subTest(request=request):
                self.assertEqual(self.raised(request).status, 400)
        self.assertEqual(self.writes(), [])


class OffsetZonesTest(unittest.TestCase):
    def setUp(self):
        self.stored = {"0": "[-1625,-875,-1625,-375,-1125,-375,-1125,-875]", "1": "[-2025,100,-2025,325,-1825,325,-1825,100]"}
        self.next_id = 10
        self.fake = FakeBumper(map_answers())
        self.fake.answers["getMapSet"] = lambda d: {"subsets": [{"mssid": m} for m in self.stored]} if d["type"] == "vw" else {"subsets": []}
        self.fake.answers["getMapSubSet"] = lambda d: {"value": self.stored[d["mssid"]]}
        self.fake.answers["setMapSubSet"] = self.set_subset
        self.underTest = robot(self.fake)

    def set_subset(self, data):
        if data["act"] == "add":
            mssid = str(self.next_id)
            self.next_id += 1
            self.stored[mssid] = data["value"]
            return {"mssid": mssid}
        del self.stored[data["mssid"]]
        return {}

    def edit(self, index, left, bottom, right, top):
        current = self.underTest.zones()
        current["zones"][index]["polygon_mm"] = [[left, bottom], [left, top], [right, top], [right, bottom]]
        self.underTest.put_zones(current)
        return self.stored

    def test_given_a_zone_on_25_mm_offsets_when_moved_by_a_snapped_237_then_stored(self):
        self.assertIn("10", self.edit(0, -1625 + 250, -875, -1125 + 250, -375))
        self.assertEqual(self.stored["10"], "[-1375,-875,-1375,-375,-875,-375,-875,-875]")
        self.assertNotIn("0", self.stored)

    def test_given_a_zone_on_25_mm_offsets_when_its_corner_is_resized_then_stored(self):
        self.assertEqual(self.edit(0, -1625, -875, -1000, -300)["10"], "[-1625,-875,-1625,-300,-1000,-300,-1000,-875]")

    def test_given_a_zone_on_25_mm_offsets_when_grown_by_50_then_stored(self):
        self.assertEqual(self.edit(0, -1675, -925, -1075, -325)["10"], "[-1675,-925,-1675,-325,-1075,-325,-1075,-925]")

    def test_given_an_existing_200_mm_wide_zone_when_moved_then_stored(self):
        self.assertEqual(self.edit(1, -1925, 100, -1725, 325)["10"], "[-1925,100,-1925,325,-1725,325,-1725,100]")


class SchedulesTest(unittest.TestCase):
    def setUp(self):
        self.fake = FakeBumper(fixture("schedules"), map_answers(), {"setSched_V2": {}})
        self.underTest = robot(self.fake)

    def writes(self):
        return self.fake.sent("setSched_V2")

    def test_given_the_robots_schedules_when_read_then_matches_the_contract(self):
        self.assertEqual(self.underTest.schedules(), contract("schedules"))

    def test_given_a_change_and_an_add_when_put_then_mod_with_the_changed_field_and_add_like_the_app(self):
        self.underTest.put_schedules(contract("schedules_request"))

        stored = fixture("schedules")["getSched_V2"]
        self.assertEqual(
            self.writes(),
            [
                {**stored[0], "act": "mod", "enable": 0},
                {
                    "act": "add",
                    "sid": "17663160000001",
                    "mid": "mid-1",
                    "trigger": "app",
                    "state": 0,
                    "content": {"name": "clean", "jsonStr": '{"router":"plan","content":{"type":"spotArea","value":"5,7","subtype":"0","areaName":""}}'},
                    "enable": 1,
                    "repeat": "0111110",
                    "hour": 8,
                    "minute": 0,
                },
                {"act": "del", "sid": "17000000000020"},
            ],
        )

    def test_given_new_rooms_when_put_then_the_plan_keeps_the_robots_keys(self):
        current = self.underTest.schedules()
        current["schedules"][1]["rooms"] = ["5", "8"]

        self.underTest.put_schedules(current)

        plan = json.loads(self.writes()[0]["content"]["jsonStr"])
        self.assertEqual(plan, {"router": "plan", "bdTaskID": "7", "content": {"type": "spotArea", "value": "5,8", "subtype": "1", "areaName": "Den"}})

    def test_given_rooms_turned_to_auto_when_put_then_the_room_keys_go(self):
        current = self.underTest.schedules()
        current["schedules"][1].update(mode="auto", rooms=[])

        self.underTest.put_schedules(current)

        self.assertEqual(json.loads(self.writes()[0]["content"]["jsonStr"]), {"router": "plan", "bdTaskID": "7", "content": {"type": "auto"}})

    def test_given_a_new_time_when_put_then_only_hour_and_minute_change(self):
        current = self.underTest.schedules()
        current["schedules"][0]["time"] = "07:05"

        self.underTest.put_schedules(current)

        self.assertEqual(self.writes(), [{**fixture("schedules")["getSched_V2"][0], "act": "mod", "hour": 7, "minute": 5}])

    def test_given_the_same_list_when_put_then_nothing_written(self):
        self.underTest.put_schedules(self.underTest.schedules())

        self.assertEqual(self.writes(), [])

    def test_given_a_stale_etag_when_put_then_changed_and_nothing_written(self):
        request = contract("schedules_request")
        request["etag"] = "0"

        with self.assertRaises(errors.ApiError) as raised:
            self.underTest.put_schedules(request)

        self.assertEqual((raised.exception.status, raised.exception.detail), (409, "schedules_changed"))
        self.assertEqual(raised.exception.body()["schedules"], contract("schedules")["schedules"])
        self.assertEqual(self.writes(), [])

    def test_given_a_write_the_robot_refuses_when_put_then_refused_with_the_list_read_back(self):
        self.fake.answers["setSched_V2"] = Fail("full", code=5)

        with self.assertRaises(errors.ApiError) as raised:
            self.underTest.put_schedules(contract("schedules_request"))

        self.assertEqual(raised.exception.code, "refused")
        self.assertEqual(raised.exception.body()["etag"], contract("schedules")["etag"])

    def test_given_a_failure_with_no_answer_during_a_write_when_put_then_schedules_unknown_with_the_read_back(self):
        self.fake.answers["setSched_V2"] = RuntimeError("bug")

        with self.assertLogs("hub.ecovacs", "ERROR"):
            with self.assertRaises(errors.ApiError) as raised:
                self.underTest.put_schedules(contract("schedules_request"))

        self.assertEqual((raised.exception.status, raised.exception.detail), (502, "schedules_unknown"))
        self.assertEqual(raised.exception.body()["schedules"], contract("schedules")["schedules"])

    def test_given_an_add_with_no_map_when_put_then_refused_no_map(self):
        self.fake.answers["getCachedMapInfo"] = {"info": []}
        request = self.underTest.schedules()
        request["schedules"].append({"enabled": True, "days": "1111111", "time": "01:00", "mode": "auto"})

        with self.assertRaises(errors.ApiError) as raised:
            self.underTest.put_schedules(request)

        self.assertEqual((raised.exception.code, raised.exception.detail), ("refused", "no_map"))

    def test_given_an_add_with_no_map_named_when_put_then_the_map_in_use(self):
        request = self.underTest.schedules()
        request["schedules"].append({"enabled": True, "days": "1111111", "time": "01:00", "mode": "auto"})

        self.underTest.put_schedules(request)

        self.assertEqual(self.writes()[0]["mid"], "mid-1")

    def test_given_bad_schedules_when_put_then_400_and_nothing_written(self):
        etag = contract("schedules")["etag"]
        good = {"enabled": True, "days": "1111111", "time": "01:00", "mode": "auto"}
        for schedule in (
            "x",
            {**good, "days": "111111"},
            {**good, "days": "1111112"},
            {**good, "time": "1:00pm"},
            {**good, "enabled": 1},
            {**good, "mode": "edge"},
            {**good, "mode": "other"},
            {**good, "mode": "rooms", "rooms": []},
            {**good, "id": "999"},
            {**good, "id": 17000000000010},
            {**good, "id": ""},
            {**good, "map": 5},
        ):
            with self.subTest(schedule=schedule):
                with self.assertRaises(errors.ApiError) as raised:
                    self.underTest.put_schedules({"etag": etag, "schedules": [good, schedule]})
                self.assertEqual(raised.exception.status, 400)
        self.assertEqual(self.writes(), [])


if __name__ == "__main__":
    unittest.main()
