# Image conversion test fixtures

Synthetic images for `se.kommunfix.imaging.JpegNormalizerTest` (the stored JPEG, max 2560 px),
`se.kommunfix.ai.AiImageConverterTest` (the AI copy, max 1600 px) and the pipeline tests. **No real
photos, no people, no personal data.** The GPS position is a public square (Gustaf Adolfs torg,
Gothenburg). Displayed upright, every image is blue with a **red block in the top-left corner**, so
the tests can check orientation by pixel colour.

Regenerate with `python3 make_fixtures.py`. It needs ImageMagick (`magick`) and libwebp (`cwebp`),
e.g. `brew install imagemagick webp`. The EXIF writer is shared with
`../metadata/make_fixtures.py`.

| File | Content | Expected JPEG (stored and AI copy) |
|------|---------|------------------|
| `jpeg-rotated-6.jpg` | stored 200×100, EXIF orientation 6 (rotate 90° clockwise), GPS | 100×200, upright, no EXIF/GPS |
| `jpeg-large-4000x3000.jpg` | 4000×3000, orientation 1, GPS | stored 2560×1920, AI copy 1600×1200, no EXIF/GPS |
| `webp-with-gps.webp` | 300×150 lossy WebP with an EXIF chunk incl. GPS (`cwebp -metadata exif`) | 300×150 JPEG, no EXIF/GPS |
