#!/usr/bin/env python3
"""Generates the donation QR code of the app: app/src/main/res/drawable/donate_qr.xml, a vector drawable.

It needs `segno` (pure Python, no other dependency), which is not part of the repository's requirements: it is only used here, to write the
drawable, and the app has no QR library at all. Run it without installing anything:

    uv run --with segno python3 scripts/dev/qr_doacao.py            # writes the drawable
    uv run --with segno python3 scripts/dev/qr_doacao.py --check    # exit 0 when the file in the repository is what this script writes, 1 when not

The code carries the BIP 21 address of the Bitcoin wallet, `bitcoin:BC1Q...` (the scheme in lower case, the address in capitals, as the wallets' own
codes do; the address is the same in any case, bech32), error correction M, a margin of 2 modules, dark modules #121212 on #ECE7DD (Marfim).
The drawable has one path with the dark modules, a run of contiguous modules of a row per line (one subpath each): it is one path, and not one per
row, so that the screen draws no seam between a row and the next at a scale that is not a whole number of pixels per module (a long path is what the
lint's VectorPath warns about; this one is a QR code, so the warning is turned off on that path). The unit test `DonationQrTest` reads the file back, rebuilds the matrix and checks it (size, finder patterns, timing lines, format bits, and the text the code carries).
"""
import argparse
import sys
from pathlib import Path

try:
    import segno
except ImportError:  # pragma: no cover - the message is the point
    sys.exit("segno is not installed: run  uv run --with segno python3 scripts/dev/qr_doacao.py [--check]")

ROOT = Path(__file__).resolve().parents[2]
TARGET = ROOT / "app/src/main/res/drawable/donate_qr.xml"

ADDRESS = "bc1qy9hkl6gdr279hhfsymqfyfqy7qwl59azld2852"
# The scheme in lower case and the address in capitals, the form the approved prototype has (version 4, byte mode).
PAYLOAD = "bitcoin:" + ADDRESS.upper()
MARGIN = 2
DARK = "#121212"
LIGHT = "#ECE7DD"


def runs(row):
    """The runs of contiguous dark modules of a row: (first column, length)."""
    found, start = [], None
    for x, bit in enumerate(list(row) + [0]):
        if bit and start is None:
            start = x
        elif not bit and start is not None:
            found.append((start, x - start))
            start = None
    return found


def drawable():
    code = segno.make(PAYLOAD, error="m", boost_error=False)
    rows = [list(r) for r in code.matrix_iter(border=MARGIN)]
    size = len(rows)
    lines = []
    for y, row in enumerate(rows):
        pieces = [f"M{x},{y}h{n}v1h-{n}z" for x, n in runs(row)]
        if pieces:
            lines.append(" ".join(pieces))
    path = "\n            ".join(lines)
    return (
        '<?xml version="1.0" encoding="utf-8"?>\n'
        f"<!-- The donation QR code: {PAYLOAD}\n"
        f"     version {code.version}, error correction M, mask {code.mask}, a margin of {MARGIN} modules. Written by scripts/dev/qr_doacao.py; do not edit by hand. -->\n"
        '<vector xmlns:android="http://schemas.android.com/apk/res/android" xmlns:tools="http://schemas.android.com/tools"\n'
        f'    android:width="{size}dp" android:height="{size}dp"\n'
        f'    android:viewportWidth="{size}" android:viewportHeight="{size}">\n'
        f'    <path android:fillColor="{LIGHT}" android:pathData="M0,0h{size}v{size}h-{size}z" />\n'
        f'    <path tools:ignore="VectorPath" android:fillColor="{DARK}" android:pathData="{path}" />\n'
        "</vector>\n"
    )


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--check", action="store_true", help="compare, write nothing")
    args = parser.parse_args(argv)
    text = drawable()
    if args.check:
        if TARGET.is_file() and TARGET.read_text(encoding="utf-8") == text:
            print(f"{TARGET.relative_to(ROOT)}: as the script writes it")
            return 0
        print(f"{TARGET.relative_to(ROOT)}: differs from what the script writes (or is missing); run it without --check")
        return 1
    TARGET.write_text(text, encoding="utf-8")
    print(f"wrote {TARGET.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
