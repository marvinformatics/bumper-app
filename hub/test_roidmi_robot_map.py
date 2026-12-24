import base64
import gzip
import io
import json
import struct
import tarfile
import unittest

import roidmi_robot_map
from roidmi_map import MapError
from roidmi_map_fake import MAP_ID
from roidmi_robot_map import GRID_MARK
from roidmi_robot_map_fake import AREAS, FRAME, GRID, SEGMENTS, charger, grid_map, literals, members, seg_map, upload


def cells(found):
    return list(base64.b64decode(found["cells"]))


class Lz4Test(unittest.TestCase):
    def test_given_literals_and_matches_when_inflated_then_runs_and_copies_are_rebuilt(self):
        block = bytes([0x21, 7, 8, 2, 0, 0x10, 9])

        self.assertEqual(roidmi_robot_map.lz4_block(block, 8), bytes([7, 8, 7, 8, 7, 8, 7, 9]))

    def test_given_long_lengths_when_inflated_then_their_extra_bytes_count(self):
        block = bytes([0x1F, 5, 1, 0, 255, 1, 0xF0, 0] + [6] * 15)

        self.assertEqual(roidmi_robot_map.lz4_block(block, 1 + 275 + 15), bytes([5] * 276 + [6] * 15))

    def test_given_a_broken_block_when_inflated_then_refused(self):
        cases = {
            "offset zero": (bytes([0x10, 1, 0, 0, 0x10, 2]), 6, "point outside"),
            "offset before the start": (bytes([0x10, 1, 2, 0, 0x10, 2]), 6, "point outside"),
            "more than asked": (literals(bytes(5)), 4, "overrun"),
            "fewer than asked": (literals(bytes(3)), 4, "give 3 cells"),
            "a match past the size": (bytes([0x10, 1, 1, 0, 0x10, 2]), 4, "point outside"),
            "literals past the size": (bytes([0x10, 1, 1, 0, 0x10, 2]), 5, "overrun"),
            "cut literals": (bytes([0x50, 1, 2]), 5, "overrun"),
        }
        for why, (block, size, detail) in cases.items():
            with self.subTest(why=why), self.assertRaises(MapError) as raised:
                roidmi_robot_map.lz4_block(block, size)
            self.assertIn(detail, str(raised.exception))

    def test_given_a_cut_block_when_inflated_then_an_index_error_the_decoder_turns_into_a_map_error(self):
        with self.assertRaises(IndexError):
            roidmi_robot_map.lz4_block(bytes([0x10, 1, 1]), 8)
        grid = grid_map()
        header = grid[: grid.index(b"\0", grid.index(GRID_MARK)) + 1]
        with self.assertRaises(MapError):
            roidmi_robot_map.decode_upload(upload({"LastRecord/Grid.map": header + struct.pack("<I", 3) + bytes([0x10, 1, 1]) + struct.pack("<I", MAP_ID)}))


class DecodeTest(unittest.TestCase):
    def test_given_the_robots_upload_when_decoded_then_the_neutral_map_cropped_to_its_known_cells(self):
        underTest = roidmi_robot_map.decode_upload(upload())

        self.assertEqual(
            {k: v for k, v in underTest.items() if k not in ("cells", "zones_etag")},
            {
                "map": str(MAP_ID),
                "cell_mm": 50,
                "origin_mm": [-1050, -2000],
                "width": 4,
                "height": 2,
                "rooms": [{"id": "1", "name": "Room B", "center_mm": [-942, -1942]}, {"id": "2", "name": "Room A", "center_mm": [-1000, -1950]}],
                "zones": [{"id": "10", "kind": "no_go", "polygon_mm": [[-900, -1900], [-800, -1900], [-800, -1800], [-900, -1800]], "editable": False}],
                "dock_mm": [-950, -1950],
                "robot_mm": None,
                "live": False,
            },
        )
        self.assertEqual(cells(underTest), [2, 5, 4, 1, 5, 4, 4, 2])
        self.assertTrue(underTest["zones_etag"].startswith(f"{MAP_ID}:"))

    def test_given_a_corner_off_the_cell_lines_when_decoded_then_the_origin_moves_to_the_nearest_line_and_positions_stay(self):
        aligned = roidmi_robot_map.decode_upload(upload())
        cases = {
            "x below, negative": ((-1.123, -2.05), [-1050, -2000]),
            "y below, negative": ((-1.1, -2.074), [-1050, -2000]),
            "x above, positive": ((0.977, -2.05), [1050, -2000]),
            "y above, positive": ((-1.1, 0.524), [-1050, 550]),
            "half a cell, up": ((-1.125, -2.05), [-1050, -2000]),
        }
        for why, ((x_m, y_m), origin) in cases.items():
            with self.subTest(why=why):
                frame = (FRAME[0], x_m, y_m)
                files = {**members(), "LastRecord/Grid.map": grid_map(frame=frame), "LastRecord/segMapFram": seg_map(frame=frame)}

                underTest = roidmi_robot_map.decode_upload(upload(files))

                self.assertEqual(underTest["origin_mm"], origin)
                shift = [o - a for o, a in zip(origin, aligned["origin_mm"])]
                self.assertEqual([r["center_mm"] for r in underTest["rooms"]], [[c + s for c, s in zip(r["center_mm"], shift)] for r in aligned["rooms"]])
                self.assertEqual((underTest["dock_mm"], underTest["zones"], cells(underTest)), (aligned["dock_mm"], aligned["zones"], cells(aligned)))

    def test_given_grid_values_around_the_thresholds_when_decoded_then_walls_floor_and_unknown(self):
        grid = [0, 63, 64, 127, 191, 192, 255, 254]
        files = {"LastRecord/Grid.map": grid_map(cells=grid, width=8, height=1)}

        self.assertEqual(cells(roidmi_robot_map.decode_upload(upload(files))), [2, 2, 0, 0, 0, 1, 1, 1])

    def test_given_the_grid_alone_when_decoded_then_no_rooms_no_zones_and_no_dock(self):
        found = roidmi_robot_map.decode_upload(upload({"LastRecord/Grid.map": grid_map()}))

        self.assertEqual((found["rooms"], found["zones"], found["dock_mm"]), ([], [], None))
        self.assertEqual(cells(found), [2, 1, 1, 1, 1, 1, 1, 2])

    def test_given_rooms_of_another_map_or_frame_when_decoded_then_the_rooms_are_left_out_and_logged(self):
        cases = {
            "another map": seg_map(map_id=MAP_ID + 1),
            "another size": seg_map(cells=SEGMENTS[:-6], height=3),
            "another origin": seg_map(frame=(FRAME[0], FRAME[1] + 0.05, FRAME[2])),
            "cut": seg_map()[:-3],
            "too large": seg_map()[:8] + (roidmi_robot_map.CELL_LIMIT + 53).to_bytes(4, "little") + seg_map()[12:],
        }
        for why, rooms in cases.items():
            with self.subTest(why=why), self.assertLogs("hub.roidmi", "INFO") as logs:
                found = roidmi_robot_map.decode_upload(upload({**members(), "LastRecord/segMapFram": rooms}))
                self.assertEqual((found["rooms"], cells(found)), ([], [2, 1, 1, 1, 1, 1, 1, 2]))
                self.assertIn("rooms are left out", logs.output[0])
        self.assertIn(f"larger than {roidmi_robot_map.CELL_LIMIT} cells", logs.output[0])

    def test_given_broken_area_settings_when_decoded_then_the_grid_is_kept_without_rooms_and_zones(self):
        for why, areas in {"not json": b"{", "nan": b'{"value": NaN}'}.items():
            with self.subTest(why=why), self.assertLogs("hub.roidmi", "INFO") as logs:
                underTest = roidmi_robot_map.decode_upload(upload({**members(), "LastRecord/AreaSetting": areas}))
                self.assertEqual((underTest["rooms"], underTest["zones"], cells(underTest)), ([], [], [2, 1, 1, 1, 1, 1, 1, 2]))
                self.assertIn("rooms and zones are left out", logs.output[0])

    def test_given_no_listed_rooms_when_decoded_then_room_cells_are_floor(self):
        areas = json.dumps({**AREAS, "autoAreaValue": []}).encode()

        found = roidmi_robot_map.decode_upload(upload({**members(), "LastRecord/AreaSetting": areas}))

        self.assertEqual((found["rooms"], len(found["zones"]), cells(found)), ([], 1, [2, 1, 1, 1, 1, 1, 1, 2]))

    def test_given_a_listed_id_out_of_the_room_range_when_decoded_then_its_cells_are_no_room(self):
        segments = list(SEGMENTS)
        segments[8] = 63
        areas = json.dumps({**AREAS, "autoAreaValue": [{"id": 63, "name": "Out"}, *AREAS["autoAreaValue"]]}).encode()

        found = roidmi_robot_map.decode_upload(upload({**members(), "LastRecord/segMapFram": seg_map(cells=segments), "LastRecord/AreaSetting": areas}))

        self.assertEqual(([room["id"] for room in found["rooms"]], cells(found)), (["1", "2"], [2, 1, 4, 1, 5, 4, 4, 2]))

    def test_given_a_listed_room_only_on_walls_when_decoded_then_it_is_left_out_and_the_rest_keep_their_cells(self):
        segments = list(SEGMENTS)
        segments[7] = 7
        areas = json.dumps({**AREAS, "autoAreaValue": [{"id": 7, "name": "Wall"}, *AREAS["autoAreaValue"]]}).encode()

        found = roidmi_robot_map.decode_upload(upload({**members(), "LastRecord/segMapFram": seg_map(cells=segments), "LastRecord/AreaSetting": areas}))

        self.assertEqual(([room["id"] for room in found["rooms"]], cells(found)), (["1", "2"], [2, 5, 4, 1, 5, 4, 4, 2]))

    def test_given_a_dock_not_found_or_out_of_range_when_decoded_then_no_dock(self):
        for why, dock in {"not found": charger(found=0), "far": charger(x_m=5000.0), "not finite": charger(y_m=float("nan")), "short": b"\1"}.items():
            with self.subTest(why=why):
                self.assertIsNone(roidmi_robot_map.decode_upload(upload({**members(), "LastRecord/Charger": dock}))["dock_mm"])

    def test_given_the_map_id_when_decoded_then_it_is_the_grids_not_the_stale_path_maps(self):
        self.assertEqual(roidmi_robot_map.decode_upload(upload(members(1234)))["map"], "1234")


class RefusedTest(unittest.TestCase):
    def refused(self, data):
        with self.assertRaises(MapError) as raised:
            roidmi_robot_map.decode_upload(data)
        return str(raised.exception)

    def test_given_a_broken_upload_when_decoded_then_refused(self):
        unknown = grid_map(cells=[127] * len(GRID))
        cases = {
            "not gzip": b"nope",
            "empty": b"",
            "cut": upload()[:40],
            "no grid": upload({k: v for k, v in members().items() if not k.endswith("Grid.map")}),
            "no header": upload({"LastRecord/Grid.map": bytes(64)}),
            "no known cells": upload({"LastRecord/Grid.map": unknown}),
            "too fine": upload({"LastRecord/Grid.map": grid_map(frame=(0.0001, -1.0, -2.0))}),
            "far origin": upload({"LastRecord/Grid.map": grid_map(frame=(0.05, -1001.0, -2.0))}),
            "not finite": upload({"LastRecord/Grid.map": grid_map(frame=(0.05, float("inf"), -2.0))}),
            "too many cells": upload({"LastRecord/Grid.map": grid_map(width=roidmi_robot_map.CELL_LIMIT, height=2)}),
            "no width": upload({"LastRecord/Grid.map": grid_map(width=0)}),
            "cells cut": upload({"LastRecord/Grid.map": grid_map(width=7)}),
        }
        for why, data in cases.items():
            with self.subTest(why=why):
                self.refused(data)
        self.assertIn("size is out of range", self.refused(cases["too many cells"]))

    def test_given_a_grid_folder_when_decoded_then_refused(self):
        out = io.BytesIO()
        with tarfile.open(fileobj=out, mode="w:gz") as archive:
            folder = tarfile.TarInfo("LastRecord/Grid.map")
            folder.type = tarfile.DIRTYPE
            archive.addfile(folder)

        self.assertIn("no LastRecord/Grid.map", self.refused(out.getvalue()))

    def test_given_an_upload_inflating_past_the_limit_when_decoded_then_refused_before_the_tar_is_read(self):
        out = io.BytesIO()
        with tarfile.open(fileobj=out, mode="w|", format=tarfile.PAX_FORMAT) as archive:
            info = tarfile.TarInfo("LastRecord/Grid.map")
            info.pax_headers = {"comment": "x" * roidmi_robot_map.INFLATE_LIMIT}
            archive.addfile(info)

        self.assertIn("larger than", self.refused(gzip.compress(out.getvalue())))

    def test_given_a_member_over_its_limit_when_decoded_then_refused(self):
        large = bytes(roidmi_robot_map.LIMITS["LastRecord/Charger"] + 1)

        self.assertIn("larger than", self.refused(upload({**members(), "LastRecord/Charger": large})))

    def test_given_more_than_the_skip_limit_before_the_grid_when_decoded_then_refused(self):
        files = {"LastRecord/path_map": bytes(roidmi_robot_map.SKIP_LIMIT + 1), "LastRecord/Grid.map": grid_map()}

        self.assertIn("doesn't read", self.refused(upload(files)))

    def test_given_the_grid_as_the_last_allowed_member_when_decoded_then_it_is_read(self):
        skipped = {f"LastRecord/f{i}": b"" for i in range(roidmi_robot_map.MEMBERS - 2)}

        self.assertEqual(roidmi_robot_map.decode_upload(upload({**skipped, "LastRecord/Grid.map": grid_map()}))["map"], str(MAP_ID))
        self.assertIn("first 64 members", self.refused(upload({**skipped, "LastRecord/f": b"", "LastRecord/Grid.map": grid_map()})))
