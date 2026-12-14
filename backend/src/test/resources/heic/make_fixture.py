#!/usr/bin/env python3
"""Creates iphone-like.heic (macOS only: needs ImageMagick and sips).

A drawn image, no photo: no people or licence plates. Landscape pixels, left half red and right half
blue, with the rotation an iPhone uses for a portrait photo, plus GPS and capture time.
"""
import os
import struct
import subprocess

os.chdir(os.path.dirname(os.path.abspath(__file__)))


def ifd(entries, offset):
    """Big-endian IFD: entries are (tag, type, count, data); long data goes after the table."""
    table, extra = b"", b""
    data_at = offset + 2 + 12 * len(entries) + 4
    for tag, kind, count, data in entries:
        if len(data) > 4:
            value = struct.pack(">I", data_at + len(extra))
            extra += data + b"\0" * (len(data) % 2)
        else:
            value = data.ljust(4, b"\0")
        table += struct.pack(">HHI", tag, kind, count) + value
    return struct.pack(">H", len(entries)) + table + b"\0" * 4 + extra


def text(tag, value):
    data = value.encode() + b"\0"
    return tag, 2, len(data), data


def degrees(tag, value):
    minutes = value % 1 * 60
    data = struct.pack(">6I", int(value), 1, int(minutes), 1, round(minutes % 1 * 60 * 10000), 10000)
    return tag, 5, 3, data


def long(tag, value):
    return tag, 4, 1, struct.pack(">I", value)


main_size = 2 + 12 * 3 + 4
exif = ifd([text(0x9003, "2026:11:20 14:30:15"), text(0x9011, "+01:00")], 8 + main_size)
gps_at = 8 + main_size + len(exif)
# Gustaf Adolfs torg, Gothenburg (public square)
gps = ifd(
    [text(1, "N"), degrees(2, 57.7066), text(3, "E"), degrees(4, 11.9668)], gps_at
)
orientation = (0x0112, 3, 1, struct.pack(">H", 6))
main = ifd([orientation, long(0x8769, 8 + main_size), long(0x8825, gps_at)], 8)
body = b"Exif\0\0MM\0\x2a" + struct.pack(">I", 8) + main + exif + gps

subprocess.run(
    ["magick", "-size", "160x240", "xc:#d02020", "xc:#2020d0", "+append", "-strip", "tmp.jpg"], check=True
)
jpeg = open("tmp.jpg", "rb").read()
open("tmp.jpg", "wb").write(
    jpeg[:2] + b"\xff\xe1" + struct.pack(">H", len(body) + 2) + body + jpeg[2:]
)
subprocess.run(["sips", "-s", "format", "heic", "tmp.jpg", "--out", "iphone-like.heic"], check=True)
os.remove("tmp.jpg")
