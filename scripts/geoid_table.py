#!/usr/bin/env python3
"""Writes the small table of the EGM96 geoid that the app carries (app/src/main/resources/geoid/egm96_half.bin).

The source is the 15' grid of the PROJ project, which this script does not download: it takes the path of the file.
  URL:     https://cdn.proj.org/us_nga_egm96_15.tif
  sha256:  db493027562c9b004d7220fa881f5603adada4e1c5029b933fa7de4547b0e78d
  License: Public Domain (NGA), as https://cdn.proj.org/us_nga_README.txt says.

The table is every other node of the grid, 0.5 degrees apart, in whole metres, one signed byte each: from the north pole to the south pole, and in each row from 180 degrees west eastwards. Only the standard
library is used: the GeoTIFF is read by hand, as much of it as this file has.

    python3 scripts/geoid_table.py <us_nga_egm96_15.tif>
"""
import hashlib
import struct
import sys
import zlib
from pathlib import Path

SHA256 = "db493027562c9b004d7220fa881f5603adada4e1c5029b933fa7de4547b0e78d"
STEP = 2
OUT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "resources" / "geoid" / "egm96_half.bin"

# The sizes and the letters of struct of the TIFF types that the tags read here have.
TYPES = {3: (2, "H"), 4: (4, "I")}
WIDTH, HEIGHT, BITS, COMPRESSION, PREDICTOR, TILE_WIDTH, TILE_HEIGHT, OFFSETS, COUNTS = 256, 257, 258, 259, 317, 322, 323, 324, 325
DEFLATE, FLOATING_POINT = 8, 3


def tags_of(data):
    """The tags of the first image of a little-endian TIFF, those of whole numbers."""
    if data[:4] != b"II*\x00":
        raise ValueError("not a little-endian TIFF")
    start = struct.unpack_from("<I", data, 4)[0]
    tags = {}
    for i in range(struct.unpack_from("<H", data, start)[0]):
        tag, kind, count, value = struct.unpack_from("<HHI4s", data, start + 2 + 12 * i)
        if kind not in TYPES:
            continue
        size, letter = TYPES[kind]
        if size * count > 4:
            value = data[struct.unpack("<I", value)[0]:]
        tags[tag] = struct.unpack("<%d%s" % (count, letter), value[:size * count])
    return tags


def grid_of(data):
    """The rows of a tiled TIFF of 32-bit floats, deflated with the floating point predictor."""
    tags = tags_of(data)
    if (tags[BITS], tags[COMPRESSION], tags[PREDICTOR]) != ((32,), (DEFLATE,), (FLOATING_POINT,)):
        raise ValueError("not the kind of TIFF that the grid is")
    wide, high, tile_wide, tile_high = (tags[t][0] for t in (WIDTH, HEIGHT, TILE_WIDTH, TILE_HEIGHT))
    grid = [[0.0] * wide for _ in range(high)]
    across = (wide + tile_wide - 1) // tile_wide
    for tile, (offset, length) in enumerate(zip(tags[OFFSETS], tags[COUNTS])):
        raw = zlib.decompress(data[offset:offset + length])
        for r in range(tile_high):
            y = tile // across * tile_high + r
            if y >= high:
                break
            # The predictor: each byte of a row is the difference from the one before, and the row has the first bytes of all its numbers, then the second ones, and so on.
            row = bytearray(raw[r * tile_wide * 4:(r + 1) * tile_wide * 4])
            for i in range(1, len(row)):
                row[i] = (row[i] + row[i - 1]) & 255
            for k in range(tile_wide):
                x = tile % across * tile_wide + k
                if x < wide:
                    grid[y][x] = struct.unpack(">f", bytes(row[k::tile_wide]))[0]
    return grid


def table_of(grid, step=STEP):
    """Every [step]th node of the grid in whole metres, a signed byte each."""
    nodes = [round(value) for row in grid[::step] for value in row[::step]]
    return struct.pack("%db" % len(nodes), *nodes)


def main(argv):
    if len(argv) != 2:
        print(__doc__)
        return 2
    data = Path(argv[1]).read_bytes()
    if hashlib.sha256(data).hexdigest() != SHA256:
        print("this is not the file of the sha256 above")
        return 1
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_bytes(table_of(grid_of(data)))
    print(OUT, OUT.stat().st_size, "bytes")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
