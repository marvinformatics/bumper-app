import json
import tempfile
import unittest
from pathlib import Path

import names
from names import RoomNames


class RoomNamesTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.underTest = RoomNames(self.directory.name)

    def tearDown(self):
        self.directory.cleanup()

    def test_given_names_when_set_then_kept_per_robot_and_map_across_restarts(self):
        self.underTest.set("r1", "m1", {"1": " Kitchen "})
        self.underTest.set("r1", "m2", {"1": "Other"})

        self.assertEqual(RoomNames(self.directory.name).get("r1", "m1"), {"1": "Kitchen"})
        self.assertEqual(RoomNames(self.directory.name).get("r2", "m1"), {})
        self.assertEqual(json.loads((Path(self.directory.name) / "rooms.json").read_text())["r1"]["m2"], {"1": "Other"})

    def test_given_only_missing_when_set_then_existing_names_stay(self):
        self.underTest.set("r1", "m1", {"1": "Kitchen"})

        self.assertEqual(self.underTest.set("r1", "m1", {"1": "Hall", "2": "Den"}, only_missing=True), {"1": "Kitchen", "2": "Den"})

    def test_given_bad_names_when_set_then_value_error_and_nothing_stored(self):
        for mid, names in (("m1", {"1": 5}), ("m1", {"": "x"}), ("m1", {"1": "x" * 65}), ("m1", {"1" * 65: "x"}), ("m" * 65, {"1": "x"}), ("", {"1": "x"})):
            with self.subTest(mid=mid, names=names):
                with self.assertRaises(ValueError):
                    self.underTest.set("r1", mid, names)
        self.assertFalse((Path(self.directory.name) / "rooms.json").exists())

    def test_given_too_many_rooms_when_set_then_value_error_and_the_file_unchanged(self):
        self.underTest.set("r1", "m1", {str(i): "x" for i in range(names.ROOMS)})
        before = (Path(self.directory.name) / "rooms.json").read_bytes()

        with self.assertRaises(ValueError):
            self.underTest.set("r1", "m1", {"extra": "x"})

        self.assertEqual((Path(self.directory.name) / "rooms.json").read_bytes(), before)

    def test_given_more_maps_than_kept_when_set_then_the_oldest_dropped(self):
        for i in range(names.MAPS + 1):
            self.underTest.set("r1", f"m{i}", {"1": "x"})
        self.underTest.set("r1", "m1", {"2": "y"})
        self.underTest.set("r1", "m9", {"1": "x"})

        stored = json.loads((Path(self.directory.name) / "rooms.json").read_text())["r1"]
        self.assertEqual(list(stored), ["m3", "m4", "m5", "m6", "m7", "m8", "m1", "m9"])

    def test_given_an_unreadable_file_when_read_or_set_then_raises_and_never_overwrites(self):
        path = Path(self.directory.name) / "rooms.json"
        for content in (b"{broken", b"[]"):
            with self.subTest(content=content):
                path.write_bytes(content)
                with self.assertRaises(names.Unreadable):
                    self.underTest.get("r1", "m1")
                with self.assertRaises(names.Unreadable):
                    self.underTest.set("r1", "m1", {"1": "x"})
                self.assertEqual(path.read_bytes(), content)


if __name__ == "__main__":
    unittest.main()
