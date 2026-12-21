import base64
import unittest

import ecovacs_map
from bumper_fake import blob, piece


def cells(answer):
    raw = base64.b64decode(answer["cells"])
    return [list(raw[r * answer["width"] : (r + 1) * answer["width"]]) for r in range(answer["height"])]


class DecodeTest(unittest.TestCase):
    def test_given_an_ecovacs_blob_when_decoded_then_the_bytes(self):
        data = bytes(range(256)) * 39

        self.assertEqual(ecovacs_map.decode(blob(data)), data)

    def test_given_bad_blobs_when_decoded_then_value_error(self):
        for text in ("!!!", base64.b64encode(b"short").decode(), base64.b64encode(b"\xff" * 40).decode()):
            with self.subTest(text=text):
                with self.assertRaises(ValueError):
                    ecovacs_map.decode(text)

    def test_given_a_blob_over_the_limit_when_decoded_then_value_error(self):
        with self.assertRaisesRegex(ValueError, "more than 10 bytes"):
            ecovacs_map.decode(blob(bytes(11)), limit=10)

        self.assertEqual(ecovacs_map.decode(blob(bytes(10)), limit=10), bytes(10))


class GridTest(unittest.TestCase):
    def test_given_a_piece_when_placed_then_its_cells_land_in_its_block(self):
        underTest = ecovacs_map.Grid()

        underTest.place(9, piece(lambda r, c: 1 if (r, c) == (2, 5) else 0))

        self.assertEqual(underTest.cells[(100 + 2) * 800 + 100 + 5], 1)
        self.assertEqual(underTest.frame(), (102, 102, 105, 105))

    def test_given_bad_pieces_when_placed_then_value_error(self):
        for index, data in ((64, bytes(10000)), (-1, bytes(10000)), (0, bytes(9999))):
            with self.subTest(index=index, size=len(data)):
                with self.assertRaises(ValueError):
                    ecovacs_map.Grid().place(index, data)

    def test_given_an_empty_grid_when_framed_then_none(self):
        self.assertIsNone(ecovacs_map.Grid().frame())


class ShapesTest(unittest.TestCase):
    def test_given_room_points_when_parsed_then_pairs_and_junk_skipped(self):
        self.assertEqual(ecovacs_map.parse_points("1,2;-3,4;x,5;6;--7,8;1,2,3; 9 ,10"), [[1, 2], [-3, 4], [9, 10]])

    def test_given_a_zone_when_parsed_then_pairs_and_odd_counts_rejected(self):
        self.assertEqual(ecovacs_map.parse_zone("[1,-2,3,4]"), [[1, -2], [3, 4]])
        with self.assertRaises(ValueError):
            ecovacs_map.parse_zone("[1,2,3]")

    def test_given_polygons_when_checked_then_only_exact_rectangles(self):
        self.assertEqual(ecovacs_map.rectangle([[0, 0], [0, 5], [9, 5], [9, 0]]), (0, 0, 9, 5))
        self.assertEqual(ecovacs_map.rectangle([[9, 5], [0, 0], [9, 0], [0, 5]]), (0, 0, 9, 5))
        for polygon in ([[0, 0], [0, 5], [9, 5]], [[0, 0], [0, 5], [9, 6], [9, 0]], [[0, 0], [0, 5], [0, 5], [9, 0]], [[0, 0]] * 4):
            with self.subTest(polygon=polygon):
                self.assertIsNone(ecovacs_map.rectangle(polygon))

    def test_given_a_rectangle_when_written_then_the_apps_value(self):
        self.assertEqual(ecovacs_map.zone_value((-1, 2, 3, 4)), "[-1,2,-1,4,3,4,3,2]")

    def test_given_zones_when_their_etag_is_made_then_order_free_and_tied_to_the_map(self):
        a = {"id": "1", "polygon_mm": [[0, 0]]}
        b = {"id": "2", "polygon_mm": [[1, 1]]}
        etag = ecovacs_map.zones_etag("m", [a, b])

        self.assertEqual(etag, ecovacs_map.zones_etag("m", [b, a]))
        self.assertTrue(etag.startswith("m:"))
        self.assertNotEqual(etag, ecovacs_map.zones_etag("m", [a]))
        self.assertNotEqual(etag[2:], ecovacs_map.zones_etag("n", [a, b])[2:])


class NeutralTest(unittest.TestCase):
    def grid(self, value, index=36):
        grid = ecovacs_map.Grid()
        grid.place(index, piece(value))
        return grid

    def test_given_cells_when_made_neutral_then_rows_follow_y_and_columns_x(self):
        def value(r, c):
            return {(0, 0): ecovacs_map.FLOOR, (1, 0): ecovacs_map.CARPET, (0, 1): ecovacs_map.WALL, (1, 1): 9}.get((r, c), 0)

        answer = ecovacs_map.neutral("m", self.grid(value, index=28), [], [], {}, {})

        self.assertEqual((answer["width"], answer["height"], answer["origin_mm"]), (2, 2, [-5000, 0]))
        self.assertEqual(cells(answer), [[1, 3], [2, 0]])

    def test_given_two_rooms_when_made_neutral_then_floor_inside_each_is_its_index(self):
        grid = self.grid(lambda r, c: 0 if r > 3 or c > 3 else ecovacs_map.WALL if c == 3 else ecovacs_map.FLOOR)
        rooms = [("7", [[0, 0], [100, 0], [100, 200], [0, 200]], [50, 100]), ("8", [[100, 0], [200, 0], [200, 200], [100, 200]], [150, 100])]

        answer = ecovacs_map.neutral("m", grid, rooms, [], {}, {"8": "Den"})

        self.assertEqual(cells(answer), [[4, 4, 5, 5], [4, 4, 5, 5], [4, 4, 5, 5], [2, 2, 2, 2]])
        self.assertEqual([(r["id"], r["name"]) for r in answer["rooms"]], [("7", ""), ("8", "Den")])

    def test_given_an_empty_grid_when_made_neutral_then_none(self):
        self.assertIsNone(ecovacs_map.neutral("m", ecovacs_map.Grid(), [], [], {}, {}))


if __name__ == "__main__":
    unittest.main()
