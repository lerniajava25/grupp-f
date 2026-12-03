#!/usr/bin/env python3
"""Regenerates the metadata test fixtures in this folder (see README.md).

Needs ImageMagick (`magick`) for the plain 16x16 base images and macOS `sips` for the HEIC file.
The EXIF segment is built here from the EXIF 2.32 / TIFF 6.0 layout (big-endian), so every tag
value is known exactly. Coordinates are synthetic: public places, never a real person's location.
"""
import os
import struct
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
ASCII, SHORT, LONG, RATIONAL, BYTE = 2, 3, 4, 5, 1


def dms(value):
    """Decimal degrees -> three EXIF rationals (degrees, minutes, seconds with 1/1000 precision)."""
    value = abs(value)
    d = int(value)
    m = int((value - d) * 60)
    s = round(((value - d) * 60 - m) * 60 * 1000)
    return [(d, 1), (m, 1), (s, 1000)]


def ifd(entries, start):
    """Serializes one IFD placed at offset `start` (relative to the TIFF header)."""
    entries = sorted(entries, key=lambda e: e[0])
    data_offset = start + 2 + 12 * len(entries) + 4
    head, data = struct.pack(">H", len(entries)), b""
    for tag, typ, payload, count in entries:
        if len(payload) <= 4:
            value = payload.ljust(4, b"\0")
        else:
            value = struct.pack(">I", data_offset + len(data))
            data += payload + (b"\0" if len(payload) % 2 else b"")
        head += struct.pack(">HHI", tag, typ, count) + value
    return head + struct.pack(">I", 0) + data


def ascii_entry(tag, text):
    raw = text.encode("ascii") + b"\0"
    return (tag, ASCII, raw, len(raw))


def rationals_entry(tag, values):
    return (tag, RATIONAL, b"".join(struct.pack(">II", n, d) for n, d in values), len(values))


def exif_segment(orientation=None, taken=None, gps=None):
    """APP1 'Exif' segment with optional Orientation, DateTimeOriginal and GPS (lat, lon)."""
    ifd0_entries = []
    if orientation is not None:
        ifd0_entries.append((0x0112, SHORT, struct.pack(">H", orientation), 1))
    # Pointers are filled in after the sizes are known.
    n0 = len(ifd0_entries) + (1 if taken else 0) + (1 if gps else 0)
    ifd0_size = 2 + 12 * n0 + 4 + sum(len(e[2]) + len(e[2]) % 2 for e in ifd0_entries if len(e[2]) > 4)
    offset = 8 + ifd0_size
    exif_ifd = gps_ifd = b""
    if taken:
        ifd0_entries.append((0x8769, LONG, struct.pack(">I", offset), 1))
        exif_ifd = ifd([ascii_entry(0x9003, taken)], offset)
        offset += len(exif_ifd)
    if gps:
        lat, lon = gps
        ifd0_entries.append((0x8825, LONG, struct.pack(">I", offset), 1))
        gps_ifd = ifd(
            [
                (0x0000, BYTE, bytes([2, 3, 0, 0]), 4),
                ascii_entry(0x0001, "N" if lat >= 0 else "S"),
                rationals_entry(0x0002, dms(lat)),
                ascii_entry(0x0003, "E" if lon >= 0 else "W"),
                rationals_entry(0x0004, dms(lon)),
            ],
            offset,
        )
    tiff = b"MM\x00\x2a" + struct.pack(">I", 8) + ifd(ifd0_entries, 8) + exif_ifd + gps_ifd
    body = b"Exif\x00\x00" + tiff
    return b"\xff\xe1" + struct.pack(">H", len(body) + 2) + body


def with_app1(jpeg, segment):
    assert jpeg[:2] == b"\xff\xd8", "not a JPEG"
    return jpeg[:2] + segment + jpeg[2:]


def magick(*args):
    subprocess.run(["magick", *args], check=True)


def main():
    os.chdir(HERE)
    magick("-size", "16x16", "gradient:#3a7bd5-#00d2ff", "-strip", "-quality", "70", "base.jpg")
    magick("-size", "16x16", "gradient:#ff9a3c-#ff6a00", "-strip", "png-without-exif.png")
    base = open("base.jpg", "rb").read()
    fixtures = {
        # Gustaf Adolfs torg, Gothenburg (public square)
        "jpeg-with-gps.jpg": exif_segment(6, "2026:11:20 14:30:15", (57.7066, 11.9668)),
        # Sydney Opera House: southern latitude -> negative value
        "jpeg-gps-southern.jpg": exif_segment(1, "2025:06:01 09:00:00", (-33.8568, 151.2153)),
        # 0,0 "null island": a typical bogus GPS value -> must be ignored
        "jpeg-gps-null-island.jpg": exif_segment(1, "2026:01:02 03:04:05", (0.0, 0.0)),
        # Latitude 95 degrees is impossible -> must be ignored
        "jpeg-gps-invalid-latitude.jpg": exif_segment(1, None, (95.0, 11.9668)),
        # Orientation 9 is not a valid EXIF orientation (1..8)
        "jpeg-invalid-orientation.jpg": exif_segment(9, "2026:11:20 14:30:15", None),
    }
    for name, segment in fixtures.items():
        open(name, "wb").write(with_app1(base, segment))
    open("jpeg-without-exif.jpg", "wb").write(base)
    # A valid JPEG whose EXIF segment is garbage after the header.
    garbage = b"Exif\x00\x00MM\x00\x2a\x00\x00\x00\x08\xff\xff\x12\x34\x99\x99\x99\x99"
    open("jpeg-broken-exif.jpg", "wb").write(with_app1(base, b"\xff\xe1" + struct.pack(">H", len(garbage) + 2) + garbage))
    os.remove("base.jpg")
    if sys.platform == "darwin":
        subprocess.run(
            ["sips", "-s", "format", "heic", "jpeg-with-gps.jpg", "--out", "heic-with-gps.heic"],
            check=True,
            stdout=subprocess.DEVNULL,
        )


if __name__ == "__main__":
    main()
