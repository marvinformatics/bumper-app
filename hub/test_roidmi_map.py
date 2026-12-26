import base64
import gzip
import os
import tempfile
import unittest
from pathlib import Path

import roidmi_map
from ecovacs_map import zones_etag
from roidmi_map_fake import MAP_ID, synthetic

ZONE = {"id": "10", "kind": "no_go", "polygon_mm": [[-900, -1900], [-800, -1900], [-800, -1800], [-900, -1800]], "editable": False}
EXPECTED = {
    "map": str(MAP_ID),
    "cell_mm": 50,
    "origin_mm": [-1000, -2000],
    "width": 4,
    "height": 3,
    "cells": base64.b64encode(bytes([2, 4, 4, 1, 2, 4, 1, 1, 0, 5, 5, 0])).decode(),
    "rooms": [{"id": "1", "name": "Room B", "center_mm": [-908, -1958]}, {"id": "2", "name": "Room A", "center_mm": [-900, -1875]}],
    "zones": [ZONE],
    "zones_etag": zones_etag(str(MAP_ID), [ZONE]),
    "dock_mm": [-950, -1950],
    "robot_mm": None,
    "live": False,
}


PLAIN = synthetic(compress=False)
CORRUPT = {
    "not gzip inside": b"\x1f\x8b" + bytes(range(64)),
    "bad crc": synthetic()[:-8] + bytes(8),
    "resolution true": synthetic({"resolution": True}),
    "resolution huge": synthetic({"resolution": 1e308}),
    "origin huge": synthetic({"x_min": 1e300}),
    "origin nan": synthetic({"x_min": float("nan")}),
    "origin past float": gzip.compress(PLAIN.replace(b'"x_min": -1.0', b'"x_min": 1e400')),
    "dock inf": synthetic({"chargeHandlePos": [float("inf"), 1]}),
    "unused nan": synthetic({"posPhi": float("nan")}),
    "unused past float": gzip.compress(PLAIN.replace(b'"posX": -900', b'"posX": 1e400')),
    "corner nan": synthetic({"area": [{"id": 1, "active": "forbid", "forbidType": "all", "vertexs": [[float("nan"), 0]] * 4}]}),
}


class DecodeTest(unittest.TestCase):
    def test_given_a_map_file_when_decoded_then_the_neutral_map_with_rooms_as_cells_4_and_up(self):
        with self.assertLogs("hub.roidmi", "INFO") as logs:
            underTest = roidmi_map.decode(synthetic())

        self.assertEqual(underTest, EXPECTED)
        self.assertTrue(any("map zone 12 left out" in line for line in logs.output))

    def test_given_a_plain_or_wrapped_trailer_when_decoded_then_the_same_map(self):
        for data in (synthetic(compress=False), synthetic(wrap=True)):
            with self.subTest(data=data[:4]), self.assertLogs("hub.roidmi", "INFO"):
                self.assertEqual(roidmi_map.decode(data), EXPECTED)

    def test_given_a_corner_off_the_cell_lines_when_decoded_then_the_origin_moves_to_the_nearest_line_and_positions_stay(self):
        cases = {
            "x below, negative": ({"x_min": -1.023}, [-1000, -2000]),
            "y below, negative": ({"y_min": -2.026}, [-1000, -2050]),
            "x above, positive": ({"x_min": 0.977}, [1000, -2000]),
            "y above, positive": ({"y_min": 1.524}, [-1000, 1500]),
            "half a cell, up": ({"x_min": -1.025}, [-1000, -2000]),
        }
        for why, (corner, origin) in cases.items():
            with self.subTest(why=why), self.assertLogs("hub.roidmi", "INFO"):
                underTest = roidmi_map.decode(synthetic(corner))

                self.assertEqual(underTest["origin_mm"], origin)
                shift = [o - a for o, a in zip(origin, EXPECTED["origin_mm"])]
                self.assertEqual([r["center_mm"] for r in underTest["rooms"]], [[c + s for c, s in zip(r["center_mm"], shift)] for r in EXPECTED["rooms"]])
                self.assertEqual((underTest["dock_mm"], underTest["zones"], underTest["cells"]), (EXPECTED["dock_mm"], EXPECTED["zones"], EXPECTED["cells"]))

    def test_given_a_map_the_hub_cant_read_when_decoded_then_a_map_error(self):
        broken = {
            "cells and size apart": synthetic({"width": 5}),
            "no map id": synthetic({"mapId": "m-1"}),
            "no resolution": synthetic({"resolution": None}),
            "zero resolution": synthetic({"resolution": 0.0001}),
            "trailer not json": gzip.compress(synthetic(compress=False)[:-1]),
            "trailer a list": gzip.compress(synthetic(compress=False)[:28] + b"[]"),
            "no header": gzip.compress(b"\x01\x00"),
            "cut off": synthetic()[:-12],
            "gzip trailer cut off": synthetic()[:-4],
            **CORRUPT,
        }
        for why, data in broken.items():
            with self.subTest(why=why), self.assertRaises(roidmi_map.MapError):
                roidmi_map.decode(data)

    def test_given_a_map_inflating_past_the_limit_when_decoded_then_refused(self):
        with self.assertRaises(roidmi_map.MapError):
            roidmi_map.decode(gzip.compress(bytes(roidmi_map.SIZE_LIMIT + 1)))

    def test_given_zones_with_bad_corners_when_decoded_then_each_left_out_and_logged(self):
        for corners in ([[0, 0], [1, 1]], [[0, 0], [1, 1], [2, 2], ["x", 3]]):
            with self.subTest(corners=corners), self.assertLogs("hub.roidmi", "INFO"):
                found = roidmi_map.decode(synthetic({"area": [{"id": 10, "active": "forbid", "forbidType": "all", "vertexs": corners}]}))
            self.assertEqual(found["zones"], [])

    def test_given_room_and_zone_lists_of_the_wrong_type_when_decoded_then_left_out_not_failed(self):
        found = roidmi_map.decode(synthetic({"autoAreaValue": 5, "area": [{"id": 1, "active": "forbid", "forbidType": "all", "vertexs": 7}]}))
        named = roidmi_map.decode(synthetic({"autoAreaValue": [{"id": 1, "name": None}]}))

        self.assertEqual((found["rooms"], found["zones"], base64.b64decode(found["cells"])), ([], [], bytes([2, 1, 1, 1, 2, 1, 1, 1, 0, 1, 1, 0])))
        self.assertEqual([(r["id"], r["name"]) for r in named["rooms"]], [("1", "")])

    def test_given_no_zone_list_when_decoded_then_no_zones(self):
        for area in ("none", None):
            with self.subTest(area=area):
                self.assertEqual(roidmi_map.decode(synthetic({"area": area}))["zones"], [])


class StaticMapTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "roidmi-map.gz"
        self.underTest = roidmi_map.StaticMap(str(self.path))

    def write(self, data, stamp):
        self.path.write_bytes(data)
        os.utime(self.path, ns=(stamp, stamp))

    def test_given_no_file_when_loaded_then_none(self):
        self.assertIsNone(self.underTest.load())

    def test_given_the_file_when_it_changes_then_decoded_again_and_otherwise_kept(self):
        self.write(synthetic(), 1)
        with self.assertLogs("hub.roidmi", "INFO"):
            first = self.underTest.load()
        self.assertIs(self.underTest.load(), first)

        self.write(synthetic({"mapId": MAP_ID + 1}), 2)
        with self.assertLogs("hub.roidmi", "INFO"):
            second = self.underTest.load()

        self.assertEqual((first["map"], second["map"]), (str(MAP_ID), str(MAP_ID + 1)))

    def test_given_an_unreadable_file_when_loaded_then_none_and_logged(self):
        self.write(b"not a map", 1)

        with self.assertLogs("hub.roidmi", "ERROR"):
            self.assertIsNone(self.underTest.load())

    def test_given_a_good_map_replaced_by_a_bad_one_when_loaded_then_none_and_not_the_old_map(self):
        for bad in (b"not a map", *CORRUPT.values()):
            with self.subTest(bad=bad[:12]):
                self.write(synthetic(), 1)
                self.assertIsNotNone(self.underTest.load())
                self.write(bad, 2)

                with self.assertLogs("hub.roidmi", "ERROR"):
                    self.assertIsNone(self.underTest.load())
                self.assertIsNone(self.underTest.load())
