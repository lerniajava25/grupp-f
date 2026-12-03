# Metadata test fixtures

Tiny synthetic images for `se.kommunfix.metadata.MetadataServiceTest`. **No real photos and no personal
data:** every coordinate is a well-known public place, chosen only to have known values.

Regenerate with `python3 make_fixtures.py` (macOS; needs ImageMagick `magick` and the built-in `sips`).
The 16×16 base images come from ImageMagick with `-strip` (no metadata). The EXIF segment is written
by the script from the EXIF 2.32 / TIFF 6.0 layout (big-endian), so every tag value is exact. The
values were checked with a second, independent reader: `magick identify -format '%[EXIF:*]'`.

| File | Content | Expected |
|------|---------|----------|
| `jpeg-with-gps.jpg` | GPS 57.7066 N, 11.9668 E (Gustaf Adolfs torg, Gothenburg), DateTimeOriginal `2026:11:20 14:30:15`, Orientation 6 | all four values |
| `heic-with-gps.heic` | `jpeg-with-gps.jpg` converted to HEIC by macOS `sips` (metadata kept) | same values as the JPEG |
| `jpeg-gps-southern.jpg` | GPS 33.8568 S, 151.2153 E (Sydney Opera House), Orientation 1 | negative latitude |
| `jpeg-gps-null-island.jpg` | GPS 0, 0 ("null island", a typical bogus value), DateTimeOriginal set | no coordinates, date kept |
| `jpeg-gps-invalid-latitude.jpg` | GPS latitude 95 N (impossible) | no coordinates |
| `jpeg-invalid-orientation.jpg` | Orientation 9 (valid is 1–8) | no orientation |
| `jpeg-broken-exif.jpg` | valid JPEG, EXIF segment is garbage after its header | nothing, no exception |
| `jpeg-without-exif.jpg` | plain JPEG, no EXIF | nothing |
| `png-without-exif.png` | plain PNG, no metadata | nothing |
