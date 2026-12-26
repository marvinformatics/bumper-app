import hashlib
import logging
import os
import struct
import threading
import time
import unittest
from unittest import mock

import roidmi_tracker
from roidmi_map_fake import MAP_ID
from roidmi_robot_map import decode_upload
from roidmi_tracker_fake import POINTS, SESSION, FakeTracker, live_pose, map_upload, path_and_pos

NOW = 1766316000


def resealed(body):
    return body + hashlib.md5(body).hexdigest().encode() + b"\0"


class DecodeTest(unittest.TestCase):
    def test_given_a_path_and_pos_when_decoded_then_the_position_in_mm_the_session_and_the_path(self):
        underTest = roidmi_tracker.decode_pos(path_and_pos())

        self.assertEqual(underTest, {"robot_mm": [-850, -1850], "session": str(SESSION), "points": [[x, y, True] for x, y in POINTS]})

    def test_given_no_points_when_decoded_then_an_empty_path(self):
        self.assertEqual(roidmi_tracker.decode_pos(path_and_pos(points=[]))["points"], [])

    def test_given_a_broken_path_and_pos_when_decoded_then_refused(self):
        good = path_and_pos()
        body = good[:-33]
        cases = {
            "short": good[:40],
            "no closing zero": good[:-1] + b"x",
            "wrong digest": body + b"0" * 32 + b"\0",
            "count off": resealed(body[:16] + struct.pack("<I", len(POINTS) + 1) + body[20:]),
            "cut point": resealed(body[:-4]),
            "not finite": resealed(struct.pack("<f", float("nan")) + body[4:]),
            "far away": resealed(struct.pack("<f", 2000.0) + body[4:]),
            "far point": resealed(body[:24] + struct.pack("<2i", 2_000_000, 0) + body[32:]),
        }
        for why, data in cases.items():
            with self.subTest(why=why), self.assertRaises(roidmi_tracker.TrackerError):
                roidmi_tracker.decode_pos(data)

    def test_given_a_live_pose_with_or_without_a_heading_when_decoded_then_the_position_in_mm(self):
        for data in (b"roidmi-pose 1 -0.4 1.25 -3.1\n", b"roidmi-pose 1 -0.4 1.25\n"):
            with self.subTest(data=data):
                self.assertEqual(roidmi_tracker.decode_pose(data), {"robot_mm": [-400, 1250]})

    def test_given_a_broken_live_pose_when_decoded_then_refused(self):
        cases = {
            "empty": b"",
            "no newline": b"roidmi-pose 1 0.5 0.5 0.5",
            "crlf": b"roidmi-pose 1 0.5 0.5 0.5\r\n",
            "two lines": b"roidmi-pose 1 0.5 0.5 0.5\nroidmi-pose 1 0.5 0.5 0.5\n",
            "another version": b"roidmi-pose 2 0.5 0.5 0.5\n",
            "no version": b"roidmi-pose 0.5 0.5 0.5\n",
            "only x": b"roidmi-pose 1 0.5\n",
            "trailing space without a heading": b"roidmi-pose 1 0.5 0.5 \n",
            "extra field": b"roidmi-pose 1 0.5 0.5 0.5 0.5\n",
            "double space": b"roidmi-pose 1 0.5  0.5 0.5\n",
            "trailing space": b"roidmi-pose 1 0.5 0.5 0.5 \n",
            "exponent": b"roidmi-pose 1 1e3 0.5 0.5\n",
            "not finite": b"roidmi-pose 1 nan 0.5 0.5\n",
            "plus sign": b"roidmi-pose 1 +0.5 0.5 0.5\n",
            "far away": b"roidmi-pose 1 1000.5 0.5 0.5\n",
            "heading out of range": b"roidmi-pose 1 0.5 0.5 7.5\n",
            "too many digits": b"roidmi-pose 1 0.1234567 0.5 0.5\n",
            "too long": b"roidmi-pose 1 0.5 0.5 0.5" + b"0" * roidmi_tracker.POSE_LIMIT + b"\n",
        }
        for why, data in cases.items():
            with self.subTest(why=why), self.assertRaises(roidmi_tracker.TrackerError):
                roidmi_tracker.decode_pose(data)


class TrackerTest(unittest.TestCase):
    def setUp(self):
        self.now = NOW
        self.fake = FakeTracker(NOW - 30)
        self.addCleanup(self.fake.close)
        self.underTest = roidmi_tracker.Tracker(self.fake.url, clock=lambda: self.now)

    def test_given_the_tracker_when_refreshed_then_the_newest_position_with_its_post_time_and_the_map_id(self):
        self.underTest.refresh()

        pos, mid = self.underTest.fresh()
        self.assertEqual((pos["robot_mm"], pos["posted_at"], mid), ([-850, -1850], NOW - 30, str(MAP_ID)))

    def test_given_a_map_upload_when_refreshed_then_the_robots_map_with_its_post_time(self):
        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.underTest.refresh()

        self.assertEqual(self.underTest.robot_map(), (decode_upload(map_upload()), NOW - 30))
        self.assertIn(f"INFO:hub.roidmi:tracker map {MAP_ID}, 2 rooms", logs.output)

    def test_given_no_map_upload_read_yet_when_asked_then_no_robot_map(self):
        self.assertIsNone(self.underTest.robot_map())

    def test_given_nothing_new_when_refreshed_again_then_only_the_listing_is_read(self):
        self.underTest.refresh()
        self.fake.requests.clear()

        self.underTest.refresh()

        self.assertEqual(self.fake.requests, ["/"])

    def test_given_a_new_post_when_refreshed_then_it_replaces_the_old(self):
        self.underTest.refresh()
        self.fake.post(NOW, pos=path_and_pos(x_m=1.0, y_m=2.0), upload=map_upload(42))

        self.underTest.refresh()

        pos, mid = self.underTest.fresh()
        self.assertEqual((pos["robot_mm"], pos["posted_at"], mid), ([1000, 2000], NOW, "42"))

    def test_given_a_position_older_than_five_minutes_when_read_then_none_but_the_map_stays(self):
        self.underTest.refresh()
        self.now = NOW - 30 + 300
        self.assertIsNotNone(self.underTest.fresh()[0])

        self.now += 1

        self.assertEqual(self.underTest.fresh(), (None, str(MAP_ID)))
        self.assertIsNotNone(self.underTest.latest()[0])

    def test_given_failures_when_refreshed_then_the_last_position_is_kept_and_each_failure_is_logged_once(self):
        self.underTest.refresh()
        self.fake.status = 503
        self.fake.post(NOW, pos=path_and_pos(x_m=1.0))

        with self.assertLogs("hub.roidmi", "INFO") as logs:
            self.underTest.refresh()
            self.underTest.refresh()
            self.fake.status = 200
            self.underTest.refresh()

        self.assertEqual(self.underTest.fresh()[0]["robot_mm"], [1000, -1850])
        self.assertEqual([line.split(":", 2)[2] for line in logs.output], ["tracker not read, the last position and map are kept: HTTP 503", "tracker read again"])

    def test_given_a_bad_position_when_refreshed_then_the_map_id_is_still_read_and_the_upload_not_fetched_again(self):
        self.fake.bodies["/pos/"] = b"garbage"

        with self.assertLogs("hub.roidmi", "INFO"):
            self.underTest.refresh()
        self.fake.requests.clear()
        self.underTest.refresh()

        self.assertEqual(self.underTest.latest(), (None, str(MAP_ID)))
        self.assertEqual(self.fake.requests, ["/"])

    def test_given_a_bad_map_upload_when_refreshed_again_then_it_is_not_fetched_again(self):
        self.fake.bodies["/map/"] = b"garbage"
        with self.assertLogs("hub.roidmi", "WARNING"):
            self.underTest.refresh()
        self.fake.requests.clear()

        self.underTest.refresh()

        self.assertEqual(self.fake.requests, ["/"])

    def test_given_one_upload_still_failing_when_refreshed_again_then_no_read_again_and_no_second_warning(self):
        self.fake.statuses = {"/pos/": 503}
        with self.assertLogs("hub.roidmi", "WARNING"):
            self.underTest.refresh()

        with self.assertNoLogs("hub.roidmi", "INFO"):
            self.underTest.refresh()

        self.assertEqual(self.underTest.latest()[1], str(MAP_ID))

    def test_given_a_bad_upload_when_a_newer_one_is_posted_then_that_is_read(self):
        self.fake.bodies["/pos/"] = b"garbage"
        self.fake.bodies["/map/"] = b"garbage"
        with self.assertLogs("hub.roidmi", "WARNING"):
            self.underTest.refresh()

        self.fake.post(NOW, pos=path_and_pos(), upload=map_upload(42))
        with self.assertLogs("hub.roidmi", "INFO"):
            self.underTest.refresh()

        pos, mid = self.underTest.latest()
        self.assertEqual((pos["robot_mm"], mid), ([-850, -1850], "42"))

    def test_given_a_network_failure_on_an_upload_when_refreshed_again_then_it_is_fetched_again(self):
        self.fake.status = 503
        with self.assertLogs("hub.roidmi", "WARNING"):
            self.underTest.refresh()
        self.fake.status = 200

        with self.assertLogs("hub.roidmi", "INFO"):
            self.underTest.refresh()

        self.assertEqual(self.underTest.latest()[1], str(MAP_ID))
        self.assertIsNotNone(self.underTest.latest()[0])

    def test_given_one_clean_when_its_path_grows_then_the_trace_keeps_its_id(self):
        self.underTest.refresh()
        self.fake.post(NOW, pos=path_and_pos(points=POINTS + [[-800, -1850]]))

        self.underTest.refresh()

        self.assertEqual(self.underTest.latest()[0]["trace"], str(SESSION))

    def test_given_one_clean_when_its_path_shrinks_or_shifts_then_the_trace_gets_a_new_id(self):
        self.underTest.refresh()
        self.fake.post(NOW - 20, pos=path_and_pos(points=POINTS[1:]))
        self.underTest.refresh()
        first = self.underTest.latest()[0]["trace"]
        self.fake.post(NOW - 10, pos=path_and_pos(points=POINTS[:1]))
        self.underTest.refresh()
        second = self.underTest.latest()[0]["trace"]
        self.fake.post(NOW, pos=path_and_pos(session=SESSION + 1))
        self.underTest.refresh()

        self.assertEqual((first, second, self.underTest.latest()[0]["trace"]), (f"{SESSION}.1", f"{SESSION}.2", str(SESSION + 1)))

    def test_given_a_listing_without_valid_names_when_refreshed_then_nothing_is_read(self):
        for listing in ({}, {"pos": "x"}, {"pos": [1, "nope.bin"]}, []):
            with self.subTest(listing=listing):
                self.fake.listing = listing
                self.fake.requests.clear()
                self.underTest.refresh()
                self.assertEqual(self.fake.requests, ["/"])
        self.assertEqual(self.underTest.latest(), (None, None))

    def test_given_an_answer_too_large_when_refreshed_then_it_is_left_out(self):
        self.fake.bodies["/pos/"] = b"x" * (roidmi_tracker.POS_LIMIT + 1)

        with self.assertLogs("hub.roidmi", "WARNING") as logs:
            self.underTest.refresh()

        self.assertIsNone(self.underTest.latest()[0])
        self.assertIn("larger than", logs.output[0])

    def test_given_a_tracker_that_hangs_when_refreshed_then_it_gives_up_within_the_timeout(self):
        self.fake.delay = roidmi_tracker.TIMEOUT_SECONDS + 1
        self.addCleanup(setattr, self.fake, "delay", 0)
        stopped = threading.Event()

        def refresh():
            with self.assertLogs("hub.roidmi", "WARNING"):
                self.underTest.refresh()
            stopped.set()

        threading.Thread(target=refresh, daemon=True).start()

        self.assertTrue(stopped.wait(roidmi_tracker.TIMEOUT_SECONDS + 0.9))

    def test_given_failures_when_logged_then_the_url_never_appears(self):
        root = logging.getLogger()
        with self.assertLogs(root, "DEBUG") as logs:
            for status in (503, 200):
                self.fake.status = status
                self.fake.bodies["/pos/"] = b"garbage"
                self.underTest.refresh()
            self.fake.close()
            self.underTest.refresh()

        self.assertFalse([line for line in logs.output if "127.0.0.1" in line or self.fake.url in line])

    def test_given_urls_when_checked_then_only_http_with_a_host_is_usable(self):
        for url, usable in (("http://t.example.test:8080/", True), ("https://t.example.test", True), ("t.example.test:80", False), ("ftp://t.example.test", False), ("http://", False), ("", False), (None, False)):
            with self.subTest(url=url):
                self.assertIs(roidmi_tracker.usable_url(url), usable)

    def test_given_an_answer_dripping_in_when_fetched_then_it_gives_up_at_the_deadline(self):
        self.fake.piece, self.fake.drip = 4, 0.2

        with self.assertRaises(roidmi_tracker.TrackerError) as raised:
            roidmi_tracker._get(self.fake.url + "pos/", roidmi_tracker.POS_LIMIT, fetch_seconds=0.5)

        self.assertIn("longer than", str(raised.exception))

    def test_given_a_redirect_when_fetched_then_it_isnt_followed(self):
        self.fake.status = 302
        self.fake.headers = {"Location": self.fake.url + "map/"}

        with self.assertLogs("hub.roidmi", "WARNING") as logs:
            self.underTest.refresh()

        self.assertEqual(self.fake.requests, ["/"])
        self.assertIn("HTTP 302", logs.output[0])

    def test_given_a_proxy_in_the_environment_when_fetched_then_it_is_ignored(self):
        with mock.patch.dict(os.environ, {"http_proxy": "http://127.0.0.1:9", "HTTP_PROXY": "http://127.0.0.1:9"}):
            self.underTest.refresh()

        self.assertEqual(self.underTest.latest()[1], str(MAP_ID))

    def test_given_a_path_and_pos_when_a_live_pose_follows_then_it_is_the_position_and_the_trail_stays(self):
        self.underTest.refresh()
        trail = self.underTest.latest()[0]
        self.fake.post(NOW, pos=live_pose(x_m=-0.4, y_m=-1.2))

        self.underTest.refresh()

        self.assertEqual(self.underTest.where(), {"robot_mm": [-400, -1200], "posted_at": NOW})
        self.assertEqual(self.underTest.latest()[0], trail)
        self.assertEqual(self.underTest.fresh()[0], trail)

    def test_given_only_live_poses_when_refreshed_then_a_position_and_no_trail(self):
        self.fake.bodies["/pos/"] = live_pose(x_m=0.25, y_m=0.5)

        self.underTest.refresh()

        self.assertEqual(self.underTest.where()["robot_mm"], [250, 500])
        self.assertIsNone(self.underTest.fresh()[0])

    def test_given_a_live_pose_when_a_path_and_pos_follows_then_it_is_the_position_again(self):
        self.fake.post(NOW - 10, pos=live_pose())
        self.underTest.refresh()
        self.fake.post(NOW, pos=path_and_pos(x_m=1.0, y_m=2.0))

        self.underTest.refresh()

        self.assertEqual(self.underTest.where()["robot_mm"], [1000, 2000])

    def test_given_a_job_ended_and_live_poses_on_the_way_home_when_an_alert_comes_then_the_last_pose_not_the_job_end(self):
        self.underTest.refresh()
        self.fake.post(NOW + 100, pos=live_pose(x_m=-0.6, y_m=-1.4))
        self.underTest.refresh()
        self.fake.post(NOW + 250, pos=live_pose(x_m=-0.3, y_m=-1.1))
        self.now = NOW + 260

        robot = self.underTest.alert_pose()

        self.assertEqual(robot, {"robot_mm": [-300, -1100], "posted_at": NOW + 250})
        self.assertNotEqual(robot["robot_mm"], self.underTest.latest()[0]["robot_mm"])

    def test_given_no_live_pose_since_the_job_ended_when_an_alert_comes_then_no_robot(self):
        self.fake.post(NOW - 10, pos=live_pose())
        self.underTest.refresh()
        self.fake.post(NOW, pos=path_and_pos())
        self.underTest.refresh()
        self.now = NOW + 5

        self.assertIsNone(self.underTest.alert_pose())

    def test_given_poses_in_bursts_when_the_last_path_and_pos_is_posted_again_mid_job_then_the_map_and_the_alert_keep_the_pose(self):
        self.underTest.refresh()
        trail = self.underTest.latest()[0]
        for at, pose in ((NOW + 4, live_pose(x_m=0.2, y_m=1.3)), (NOW + 9, live_pose(x_m=0.5, y_m=1.3)), (NOW + 15, b"roidmi-pose 1 0.9 1.3\n")):
            self.fake.post(at, pos=pose)
            self.underTest.refresh()
        self.fake.post(NOW + 40, pos=path_and_pos())
        self.underTest.refresh()
        self.now = NOW + 15 + 45

        self.assertEqual(self.underTest.alert_pose(), {"robot_mm": [900, 1300], "posted_at": NOW + 15})
        self.assertEqual(self.underTest.where(), {"robot_mm": [900, 1300], "posted_at": NOW + 15})
        self.assertEqual(self.underTest.latest()[0], trail)

    def test_given_a_live_pose_when_a_different_path_and_pos_follows_then_the_job_ended_and_the_pose_is_dropped(self):
        self.underTest.refresh()
        cases = {
            "a new session": path_and_pos(session=SESSION + 1),
            "the same session, its path grown": path_and_pos(points=POINTS + [[-800, -1850]]),
            "the same session, another position": path_and_pos(x_m=-0.75),
        }
        for i, (why, ended) in enumerate(cases.items()):
            with self.subTest(why=why):
                self.fake.post(NOW + 10 * i + 1, pos=live_pose(x_m=0.6, y_m=1.1))
                self.underTest.refresh()
                self.fake.post(NOW + 10 * i + 5, pos=ended)
                self.underTest.refresh()
                self.now = NOW + 10 * i + 6

                self.assertIsNone(self.underTest.alert_pose())
                self.assertEqual(self.underTest.where()["posted_at"], NOW + 10 * i + 5)

    def test_given_a_hub_restart_mid_job_when_a_path_and_pos_comes_before_any_other_then_it_still_ends_the_job(self):
        self.fake.post(NOW, pos=live_pose(x_m=0.6, y_m=1.1))
        self.underTest.refresh()
        self.fake.post(NOW + 60, pos=path_and_pos())
        self.underTest.refresh()
        self.now = NOW + 61

        self.assertIsNone(self.underTest.alert_pose())

    def test_given_a_live_pose_when_an_alert_comes_then_it_counts_for_three_minutes(self):
        self.fake.post(NOW, pos=live_pose())
        for age, robot in ((roidmi_tracker.ALERT_POSE_SECONDS, {"robot_mm": [-400, -1200], "posted_at": NOW}), (roidmi_tracker.ALERT_POSE_SECONDS + 1, None)):
            with self.subTest(age=age):
                self.now = NOW + age
                self.assertEqual(self.underTest.alert_pose(), robot)

    def test_given_the_tracker_down_or_hanging_when_an_alert_comes_then_it_answers_within_the_read_limit(self):
        self.fake.post(NOW, pos=live_pose())
        self.underTest.refresh()
        self.now = NOW + 10
        for why, down in (("hanging", lambda: setattr(self.fake, "delay", roidmi_tracker.ALERT_READ_SECONDS + 2)), ("down", self.fake.close)):
            with self.subTest(why=why):
                down()
                started = time.monotonic()

                with self.assertLogs("hub.roidmi", "WARNING"):
                    robot = self.underTest.alert_pose()

                self.assertLess(time.monotonic() - started, roidmi_tracker.ALERT_READ_SECONDS + 1)
                self.assertEqual(robot["robot_mm"], [-400, -1200])
                self.underTest._failing = None

    def test_given_pose_and_map_posts_when_read_then_the_last_post_is_the_newest_of_either_even_one_that_fails_to_decode(self):
        self.fake.post(NOW + 30, pos=live_pose())
        self.underTest.refresh()
        self.assertEqual(self.underTest.last_post(), NOW + 30)

        with self.assertLogs("hub.roidmi", "WARNING"):
            self.fake.post(NOW + 90, upload=b"not a tar")
            self.underTest.refresh()

        self.assertEqual(self.underTest.last_post(), NOW + 90)

    def test_given_no_listing_read_when_asked_then_no_last_post(self):
        self.assertIsNone(self.underTest.last_post())

    def test_given_a_new_tracker_when_its_first_read_fails_then_it_counts_as_tried(self):
        self.fake.status = 503
        self.assertFalse(self.underTest.tried())

        with self.assertLogs("hub.roidmi", "WARNING"):
            self.underTest.refresh()

        self.assertTrue(self.underTest.tried())

    def test_given_an_old_pose_when_the_job_pose_is_asked_then_it_comes_whatever_its_age_but_not_from_before_the_job(self):
        self.fake.post(NOW + 30, pos=live_pose(x_m=0.6, y_m=1.1))
        self.underTest.refresh()
        self.now = NOW + 6 * 3600

        self.assertEqual(self.underTest.last_pose(NOW), {"robot_mm": [600, 1100], "posted_at": NOW + 30})
        self.assertIsNone(self.underTest.last_pose(NOW + 31))

    def test_given_a_path_and_pos_after_the_poses_when_the_job_pose_is_asked_then_the_newest_wins(self):
        self.fake.post(NOW + 30, pos=live_pose(x_m=0.6, y_m=1.1))
        self.underTest.refresh()
        self.fake.post(NOW + 40, pos=path_and_pos(x_m=-0.75))
        self.underTest.refresh()

        self.assertEqual(self.underTest.last_pose(NOW), {"robot_mm": [-750, -1850], "posted_at": NOW + 40})

    def test_given_a_stop_when_running_then_the_loop_ends(self):
        stopping = threading.Event()
        stopping.set()

        self.underTest.run(stopping)

        self.assertEqual(self.fake.requests, [])


if __name__ == "__main__":
    unittest.main()
