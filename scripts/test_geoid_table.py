"""Tests of geoid_table.py, with a small made-up TIFF: the file of the grid is not needed."""
import struct
import unittest
import zlib

import geoid_table


def tiff(grid, tile=16, sha=None):
    """A TIFF of the kind of the grid's: tiled, deflated, with the floating point predictor."""
    high, wide = len(grid), len(grid[0])
    tiles = []
    for top in range(0, high, tile):
        for left in range(0, wide, tile):
            raw = bytearray()
            for y in range(top, top + tile):
                numbers = [struct.pack(">f", grid[y][x] if y < high and x < wide else 0.0) for x in range(left, left + tile)]
                row = bytearray(number[byte] for byte in range(4) for number in numbers)
                raw += bytes((row[i] - (row[i - 1] if i else 0)) & 255 for i in range(len(row)))
            tiles.append(zlib.compress(bytes(raw)))
    tags = [(256, 3, [wide]), (257, 3, [high]), (258, 3, [32]), (259, 3, [8]), (317, 3, [3]), (322, 3, [tile]), (323, 3, [tile])]
    start = 8 + 2 + 12 * (len(tags) + 2) + 4
    arrays = start + 8 * len(tiles)
    offsets = [arrays + sum(map(len, tiles[:i])) for i in range(len(tiles))]
    out = bytearray(b"II*\x00" + struct.pack("<I", 8) + struct.pack("<H", len(tags) + 2))
    for tag, kind, values in tags:
        out += struct.pack("<HHI", tag, kind, 1) + struct.pack("<HH", values[0], 0)
    for i, (tag, values) in enumerate(((324, offsets), (325, [len(t) for t in tiles]))):
        where = struct.pack("<I", values[0]) if len(values) == 1 else struct.pack("<I", start + 4 * len(tiles) * i)
        out += struct.pack("<HHI", tag, 4, len(values)) + where
    out += struct.pack("<I", 0)
    out += struct.pack("<%dI" % len(offsets), *offsets) + struct.pack("<%dI" % len(tiles), *map(len, tiles))
    return bytes(out) + b"".join(tiles)


class GeoidTableTest(unittest.TestCase):
    grid = [[(y * 40 + x) / 8 - 100 for x in range(21)] for y in range(19)]

    def test_the_grid_is_read_as_it_was_written_over_more_tiles_than_one(self):
        self.assertEqual(self.grid, geoid_table.grid_of(tiff(self.grid)))

    def test_the_table_has_every_other_node_in_whole_metres_row_by_row(self):
        table = geoid_table.table_of([[-106.6, 9.0, 85.4], [1.0, 2.0, 3.0], [-0.4, 9.0, 0.6]])
        self.assertEqual([-107, 85, 0, 1], list(struct.unpack("4b", table)))

    def test_another_kind_of_file_is_refused(self):
        self.assertRaises(ValueError, geoid_table.grid_of, b"MM\x00*" + bytes(20))

    def test_the_table_of_the_app_has_all_the_nodes_and_the_known_ones(self):
        table = struct.unpack("%db" % (361 * 720), geoid_table.OUT.read_bytes())
        # Far from zero on both sides: Sri Lanka's sea is the lowest of all, New Guinea about the highest.
        at = lambda lat, lon: table[int((90 - lat) * 2) * 720 + int((lon + 180) * 2) % 720]  # noqa: E731
        self.assertLess(at(5, 79), -90)
        self.assertGreater(at(-5, 145), 60)
        self.assertEqual({at(90, lon) for lon in range(-180, 180, 30)}, {at(90, 0)})


if __name__ == "__main__":
    unittest.main()
