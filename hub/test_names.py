import json
import tempfile
import unittest
from pathlib import Path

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
        for names in ({"1": 5}, {"": "x"}, {"1": "x" * 65}):
            with self.subTest(names=names):
                with self.assertRaises(ValueError):
                    self.underTest.set("r1", "m1", names)
        self.assertEqual(self.underTest.get("r1", "m1"), {})


if __name__ == "__main__":
    unittest.main()
