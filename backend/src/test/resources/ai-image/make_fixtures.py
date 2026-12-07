#!/usr/bin/env python3
"""Synthetic fixtures for se.kommunfix.ai.AiImageConverterTest. No real photos, no personal data:
the GPS position is a public square (Gustaf Adolfs torg, Gothenburg). Every image is blue with a
red block in its top-left corner as DISPLAYED, so a test can check orientation by pixel colour.

Needs ImageMagick (magick), libheif (heif-enc, heif-info) and libwebp (cwebp):
  brew install imagemagick libheif webp      (macOS)
Run: python3 make_fixtures.py
"""
import os
import subprocess
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "metadata"))
from make_fixtures import exif_segment, with_app1  # noqa: E402

GPS = (57.7066, 11.9668)
TAKEN = "2026:11:20 14:30:15"
BLUE, RED = "#1f4fbf", "#e02020"


def run(*args):
    subprocess.run(list(args), check=True, stdout=subprocess.DEVNULL)


def blue_with_red_corner(name, width, height, block_w, block_h, quality="90"):
    run("magick", "-size", f"{width}x{height}", f"xc:{BLUE}", "-fill", RED,
        "-draw", f"rectangle 0,0 {block_w - 1},{block_h - 1}", "-strip", "-quality", quality, name)


def main():
    os.chdir(HERE)
    # Stored 200x100 with the red block bottom-left; EXIF orientation 6 (rotate 90 degrees
    # clockwise to display) gives a 100x200 portrait image with the red block top-left.
    run("magick", "-size", "200x100", f"xc:{BLUE}", "-fill", RED,
        "-draw", "rectangle 0,60 39,99", "-strip", "-quality", "90", "stored.jpg")
    stored = open("stored.jpg", "rb").read()
    open("jpeg-rotated-6.jpg", "wb").write(with_app1(stored, exif_segment(6, TAKEN, GPS)))

    # Large photo-sized JPEG (4000x3000), orientation 1, with GPS: must be downscaled to 1600x1200.
    blue_with_red_corner("large.jpg", 4000, 3000, 400, 300, quality="85")
    large = open("large.jpg", "rb").read()
    open("jpeg-large-4000x3000.jpg", "wb").write(with_app1(large, exif_segment(1, TAKEN, GPS)))

    # WebP 300x150 (lossy) with EXIF incl. GPS, copied by cwebp.
    blue_with_red_corner("webp-src.jpg", 300, 150, 60, 40)
    src = open("webp-src.jpg", "rb").read()
    open("webp-src-exif.jpg", "wb").write(with_app1(src, exif_segment(1, TAKEN, GPS)))
    run("cwebp", "-quiet", "-q", "80", "-metadata", "exif", "webp-src-exif.jpg", "-o", "webp-with-gps.webp")

    # HEIC like an iPhone: heif-enc turns the EXIF orientation into an HEIF rotation (irot) and
    # keeps the EXIF block (with GPS). Displayed it is 100x200 with the red block top-left.
    run("heif-enc", "-q", "80", "jpeg-rotated-6.jpg", "-o", "heic-rotated.heic")

    for tmp in ("stored.jpg", "large.jpg", "webp-src.jpg", "webp-src-exif.jpg"):
        os.remove(tmp)


if __name__ == "__main__":
    main()
