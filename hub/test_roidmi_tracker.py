import hashlib
import io
import logging
import os
import struct
import tarfile
import threading
import unittest
from unittest import mock

import roidmi_tracker
from roidmi_map_fake import MAP_ID
from roidmi_tracker_fake import POINTS, SESSION, FakeTracker, map_upload, path_and_pos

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

    def test_given_a_map_upload_when_read_then_the_path_maps_id(self):
        self.assertEqual(roidmi_tracker.map_id(map_upload(1234)), "1234")

    def test_given_a_map_upload_with_too_many_or_too_large_members_first_when_read_then_refused(self):
        def upload(*before):
            out = io.BytesIO()
            with tarfile.open(fileobj=out, mode="w:gz") as archive:
                for name, size in before:
                    info = tarfile.TarInfo(name)
                    info.size = size
                    archive.addfile(info, io.BytesIO(bytes(size)))
                info = tarfile.TarInfo("LastRecord/path_map")
                info.size = 8
                archive.addfile(info, io.BytesIO(struct.pack("<2I", 7, 0)))
            return out.getvalue()

        many = upload(*[(f"LastRecord/f{i}", 8) for i in range(roidmi_tracker.MAP_MEMBERS)])
        large = upload(("LastRecord/Grid.map", roidmi_tracker.MAP_SKIP_LIMIT + 1))
        for why, data in {"many": many, "large": large}.items():
            with self.subTest(why=why), self.assertRaises(roidmi_tracker.TrackerError):
                roidmi_tracker.map_id(data)

    def test_given_the_path_map_as_the_last_allowed_member_when_read_then_its_id(self):
        data = io.BytesIO()
        with tarfile.open(fileobj=data, mode="w:gz") as archive:
            for i in range(roidmi_tracker.MAP_MEMBERS - 1):
                archive.addfile(tarfile.TarInfo(f"LastRecord/f{i}"))
            info = tarfile.TarInfo("LastRecord/path_map")
            info.size = 8
            archive.addfile(info, io.BytesIO(struct.pack("<2I", 7, 0)))

        self.assertEqual(roidmi_tracker.map_id(data.getvalue()), "7")

    def test_given_a_broken_map_upload_when_read_then_refused(self):
        directory = io.BytesIO()
        folder = tarfile.TarInfo("LastRecord/path_map")
        folder.type = tarfile.DIRTYPE
        with tarfile.open(fileobj=directory, mode="w:gz") as archive:
            archive.addfile(folder)
        cases = {"not gzip": b"nope", "no path map": map_upload(member="LastRecord/Charger2"), "cut": map_upload()[:30], "empty": b"", "a folder": directory.getvalue()}
        for why, data in cases.items():
            with self.subTest(why=why), self.assertRaises(roidmi_tracker.TrackerError):
                roidmi_tracker.map_id(data)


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
        self.assertEqual([line.split(":", 2)[2] for line in logs.output], ["tracker not read, the last position and map id are kept: HTTP 503", "tracker read again"])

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

    def test_given_a_stop_when_running_then_the_loop_ends(self):
        stopping = threading.Event()
        stopping.set()

        self.underTest.run(stopping)

        self.assertEqual(self.fake.requests, [])


if __name__ == "__main__":
    unittest.main()
