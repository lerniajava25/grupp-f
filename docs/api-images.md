# Image API

## `POST /api/images/analyze`

Uploads one image, reads its metadata (EXIF/GPS), stores a **normalised JPEG** of it **privately**
in object storage (Garage, S3 API) and asks the AI for a case suggestion (title, description,
category). Returns the stored object, the metadata and the suggestion. **The original upload is
never stored** (GDPR data minimisation). **An image with a recognisable face or a readable licence
plate is refused** with `422` and nothing is stored ([rejection](#images-with-a-person-or-a-licence-plate)).
A new suggestion for a stored image: [`POST /api/images/{objectKey}/suggestion`](#post-apiimagesobjectkeysuggestion).

Implementation: `se.kommunfix.image` (`ImageController` → `ImageAnalysisService` →
`MetadataService` + `se.kommunfix.imaging.JpegNormalizer` + `StorageService` +
`se.kommunfix.ai.CaseSuggestionService`).

**Try it:** with the frontend or with curl, see README, "Testa själv". There is no Swagger UI or
OpenAPI document (removed, see [security.md](security.md)): this page is the API's documentation.

**Rate limit:** at most 20 uploads a minute per client, counted together with
[`POST /api/images/{objectKey}/suggestion`](#post-apiimagesobjectkeysuggestion). Over the limit: `429` with the title
`För många försök, vänta en stund` and a `Retry-After` header in seconds ([security.md](security.md)).

### Request

`Content-Type: multipart/form-data`:

| Field | Type | Required | Notes |
|-------|------|----------|-------|
| `file` | file | yes | JPEG, PNG, WebP or HEIC (the iPhone camera's format), at most **10 MB**. The format is checked by the file's signature (magic bytes), and the part's declared content type must match it. Phones often get the type wrong for HEIC, so there only the signature counts. |
| `latitude` | number | no | The device's position at the upload, WGS84, -90 to 90. Send it together with `longitude`. |
| `longitude` | number | no | -180 to 180. |
| `accuracyMeters` | number | no | Accuracy of that position, at least 0. Only together with the position. |

Send the device's position whenever the user allows it: the backend decides if it can be used, see
[`location`](#location). Send it as form fields, never in the URL, where it could end up in logs. An
empty field counts as missing.

The client's filename is never used or stored (it can contain personal data). The object gets a
random UUID as key.

### Response `200 OK`

`Content-Type: application/json`

```json
{
  "objectKey": "00000000-0000-4000-8000-000000000001",
  "contentType": "image/jpeg",
  "size": 482113,
  "latitude": 57.7066,
  "longitude": 11.9668,
  "capturedAt": "2026-11-20T14:30:15",
  "orientation": 6,
  "location": {
    "source": "EXIF",
    "latitude": 57.7066,
    "longitude": 11.9668,
    "accuracyMeters": null
  },
  "suggestion": {
    "title": "Trasig gatlykta",
    "description": "Gatlyktan vid gångvägen lyser inte och glaset är krossat.",
    "category": "Gatubelysning",
    "isIssue": true
  }
}
```

| Field | Type | Notes |
|-------|------|-------|
| `objectKey` | string (UUID) | Key of the stored object. Read it later through a short-lived presigned URL; objects are never public. |
| `contentType` | string | Format of the stored object: always `image/jpeg` (also for PNG, WebP and HEIC uploads). |
| `size` | number | Bytes of the stored JPEG (not of the upload). |
| `latitude`, `longitude` | number or `null` | WGS84 decimal degrees from EXIF GPS (south/west negative). Both `null` if missing, impossible or 0,0. |
| `capturedAt` | string or `null` | EXIF `DateTimeOriginal`, ISO-8601 local date-time **without time zone** (EXIF stores the camera's local time). |
| `orientation` | number or `null` | EXIF orientation 1–8. |
| `location` | object | The position to start from on the map, see below. |
| `suggestion` | object or `null` | AI suggestion, see below. |

Missing metadata is `null`, never an absent field. GPS position and capture time are personal data:
they are returned only to the uploader and never logged.

#### `location`

iPhones often remove GPS from a photo that is uploaded from the browser. For a photo taken just
before the upload, the device's position is then a good replacement. For an old photo it is not: the
user has probably left the place.

| `source` | When | Position |
|----------|------|----------|
| `EXIF` | The image has GPS. Always wins. | From the image. |
| `DEVICE` | No GPS in the image, a device position was sent, and the photo was taken **at most 15 minutes before** the upload. | From the request, with `accuracyMeters` if sent. |
| `NONE` | Everything else: an old photo, no capture time, a capture time in the future, or no device position. | All `null`. The user places the pin on the map. |

- The capture time is EXIF `DateTimeOriginal` with `OffsetTimeOriginal`. Without an offset it is read
  as Swedish time. No other date in the image is used.
- The limit is `kommunfix.image.device-position-max-age` (default `15m`) in `application.properties`.
- The top-level `latitude` and `longitude` are still only the GPS in the image. Use `location` for
  the map.

#### `suggestion`

| Field | Type | Notes |
|-------|------|-------|
| `title` | string | Swedish, at most 60 characters. |
| `description` | string | Swedish, neutral and factual, at most 400 characters. |
| `category` | string | One of: `Gator och vägar`, `Gatubelysning`, `Parker och grönområden`, `Träd och vegetation`, `Klotter och skadegörelse`, `Nedskräpning och avfall`, `Skyltar och trafiksignaler`, `Vatten och avlopp`, `Snö och halka`, `Övrigt`. Unknown answers become `Övrigt`. |
| `isIssue` | boolean | `false` if the image shows no problem in a public space. |

The suggestion is only a suggestion: the user reviews and edits it before sending the case. The
model's answer also has `containsFace` and `containsLicensePlate` (see [the
rejection](#images-with-a-person-or-a-licence-plate)); they are never in the response, because an
image where either is `true` is refused.

- **AI provider:** Gemini (Google GenAI through Spring AI, model `GEMINI_MODEL`, default
  `gemini-3.8-flash`) when `GOOGLE_API_KEY` is set. See the README for keys and GDPR.
- **No `GOOGLE_API_KEY`:** a fixed placeholder suggestion (`category: "Övrigt"`, `isIssue: true`,
  the description says no AI is configured). Nothing is sent to Google.
- **Busy Gemini:** on HTTP 503 (overloaded), HTTP 429 (rate limit or quota) or a timeout (20 s per
  call) the backend retries twice (after 1 s, then 2 s), then asks `GEMINI_FALLBACK_MODEL`
  (default `gemini-2.5-flash`) once. Other errors (e.g. an invalid key) are not retried.
- **`suggestion: null`** (the request still succeeds with `200`) when the AI still fails after the
  retries and the fallback model, gives no usable answer, or on any other AI error. An AI problem
  never causes an error response.

**What is stored: a normalised JPEG, never the original.** `ImageAnalysisService`:

1. **Validates** the upload: JPEG, PNG, WebP or HEIC by file signature, at most 10 MB.
2. **Reads EXIF/GPS from the upload** (`MetadataService`). These values go into the response only.
   HEIC is then **converted to JPEG** (`HeicConverter`): it runs `heif-convert` from libheif, which is
   in the backend's Docker image, for at most 20 s. The program needs the image as a file, so the
   original is briefly in a private temporary folder, which is always deleted.
3. **Normalises** it with `JpegNormalizer.forStorage()`: decodes it (JPEG, PNG, and WebP through
   TwelveMonkeys, all pure Java), turns it upright with the EXIF orientation (all 8 values),
   downscales it to at most **2560 px** on the longest side (never upscaled, aspect ratio kept)
   and writes a **JPEG, quality 88**. Transparent areas become white. Decoded pixels carry no
   metadata, so the JPEG has no EXIF, GPS, XMP or ICC. A file that has a valid signature but
   cannot be decoded is rejected (400, `UNREADABLE`).
4. **Stores only that JPEG** in Garage (`image/jpeg`). `contentType` and `size` in the response
   describe it.

**What the AI gets: an "AI copy" of the stored JPEG.** `se.kommunfix.ai.AiImageConverter` makes it
from the stored JPEG with the same `JpegNormalizer`: at most **1600 px**, **JPEG quality 85**. As a
final safety net, `MetadataStripper` checks it before it is sent. The AI gets the copy as
`image/jpeg`, plus the prompt, and never the GPS position, capture time or any other metadata.

**Logging** (never the key, image data or metadata values):
- the stored image, e.g. `Stored image: image/png 4032x3024 -> JPEG 2560x1920, 612345 bytes
  (original not stored)`
- the AI copy, e.g. `AI copy: image/jpeg 2560x1920 -> JPEG 1600x1200, 245113 bytes`
- the Gemini call and which model answered, e.g. `Gemini answered in 2140 ms (sent 245113 bytes),
  model gemini-3.8-flash, attempt 1`
- each retry, e.g. `Gemini gemini-3.8-flash attempt 1 failed: ServerException, HTTP 503,
  UNAVAILABLE: …; retrying in 1000 ms`, and the switch to the fallback model (`trying the fallback
  model gemini-2.5-flash`)
- on failure, the time, the root cause class, the HTTP status and Google's error code and message,
  e.g. `Gemini analysis failed after 312 ms: ClientException, HTTP 429, RESOURCE_EXHAUSTED: Quota
  exceeded …`. Anything that looks like an API key is masked.

The instruction (`ai/case-suggestion-prompt.txt`)
tells the model never to describe or identify people, faces or licence plates, and Swedish licence
plate numbers in the answer are replaced by `[registreringsnummer]`.

### Errors

Errors are [RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) problem details with
`Content-Type: application/problem+json`:

```json
{
  "type": "about:blank",
  "title": "Ogiltig bild",
  "status": 400,
  "detail": "The file content is image/png but was declared as image/jpeg.",
  "instance": "/api/images/analyze",
  "reason": "CONTENT_MISMATCH"
}
```

| Status | `title` | When | `reason` |
|--------|---------|------|----------|
| 400 | `Fil saknas` | No `file` part, or the request is not `multipart/form-data`. | – |
| 400 | `Ogiltig bild` | Empty file. | `EMPTY` |
| 400 | `Ogiltig position` | `latitude`, `longitude` or `accuracyMeters` is not a number in range, or only one of the coordinates is sent. | – |
| 400 | `Ogiltig bild` | Not JPEG/PNG/WebP/HEIC by its signature (or an unsupported declared type). | `UNSUPPORTED_TYPE` |
| 400 | `Ogiltig bild` | The declared content type does not match the file's content. | `CONTENT_MISMATCH` |
| 400 | `Ogiltig bild` | Valid signature, but the image cannot be decoded (e.g. a truncated file). | `UNREADABLE` |
| 413 | `Bilden är för stor` | Larger than 10 MB. Usually rejected while uploading (multipart limit, no `reason`); `reason: TOO_LARGE` if it got through to validation. | – / `TOO_LARGE` |
| 422 | `Bilden visar en person eller en registreringsskylt` | The AI saw a recognisable face or a readable licence plate. Nothing was stored ([rejection](#images-with-a-person-or-a-licence-plate)). | – |
| 503 | `HEIC kan inte konverteras just nu` | `heif-convert` is missing (e.g. the backend runs outside Docker) or took too long. JPEG, PNG and WebP still work. | – |

`detail` explains the problem in English and never echoes client input (no filenames or positions).
Nothing is stored when a request fails.

Limits (`application.properties`): `spring.servlet.multipart.max-file-size=10MB` (the same limit as
`StorageService`), `max-request-size=11MB`, `server.tomcat.max-swallow-size=12MB` (so an oversized
upload gets the 413 response instead of a reset connection).

### Resizing in the browser before upload

The 10 MB limit stays on the server. The frontend (`frontend/src/resize.ts`) makes a photo fit
**before** uploading it, so that e.g. an iPhone ProRAW DNG of 30 MB can still be reported:

| The chosen file | What is uploaded |
|-----------------|------------------|
| JPEG, PNG, WebP or HEIC (also `image/jpg`, `image/heif`, or no type but a `.heic`/`.heif` name) of at most 10 MB | The file, unchanged, as before. |
| Larger than 10 MB, or a format the backend refuses that the browser can decode (DNG, GIF, …) | A new JPEG, made in the browser (below). |
| A format the browser cannot decode (e.g. DNG outside Safari) | Nothing. The page says "Bildformatet kan inte läsas. Ta bilden som JPEG eller HEIC och försök igen." |

The new JPEG:

1. **Metadata is read from the original** with [exifr](https://github.com/MikeKovarik/exifr)
   (JPEG, HEIC, DNG/TIFF): the GPS position and `DateTimeOriginal`.
2. The browser **decodes** it (`createImageBitmap` with `imageOrientation: "from-image"`, so the
   pixels are turned upright by the original's Orientation), **scales** it so that the long edge
   is at most **4032 px** (never larger than the original), and **encodes a JPEG at quality 0.85**.
   If that is over 10 MB it tries 0.75, 0.65 and 0.55. A JPEG still over 10 MB at 0.55 is refused
   before the upload with the usual 10 MB message.
3. **Only the GPS position and `DateTimeOriginal` are written back** (with
   [piexifjs](https://github.com/hMatoba/piexifjs)), plus Orientation 1. Every other tag (camera,
   lens, software, `OffsetTimeOriginal`, thumbnails) is left out. Browsers may add a colour profile
   (ICC), which holds no personal data.

So the backend sees the same position and capture time as in the original, and the rule for the
[device's position](#location) still works: `DateTimeOriginal` is copied exactly, and without an
offset the backend reads it as Swedish time, as for any photo taken in Sweden. While the browser
works the page shows "Förminskar bilden…". The EXIF libraries are loaded only when an image is
chosen.

### Examples

```bash
# Success
curl -sS -X POST http://localhost:8080/api/images/analyze \
  -F "file=@photo.jpg;type=image/jpeg"

# A photo without GPS, with the device's position
curl -sS -X POST http://localhost:8080/api/images/analyze \
  -F "file=@photo.heic;type=image/heic" \
  -F "latitude=57.7066" -F "longitude=11.9668" -F "accuracyMeters=12"

# 400: wrong declared type
curl -sS -X POST http://localhost:8080/api/images/analyze \
  -F "file=@photo.png;type=image/jpeg"
```

The backend needs the storage settings from `.env` (`S3_*`, see `infra/garage/README.md`).
`GOOGLE_API_KEY` is optional (without it the placeholder suggestion is returned).

### Images with a person or a licence plate

The model answers two more booleans besides the suggestion:

| Field | `true` when |
|-------|-------------|
| `containsFace` | The image shows a **recognisable human face**. A person far away or from behind does not count. |
| `containsLicensePlate` | The image shows a **readable licence plate**. |

If either is `true`, on an upload or on [`POST /api/images/{objectKey}/suggestion`](#post-apiimagesobjectkeysuggestion):

- **On an upload**, the image is **never stored**. The AI looks at it before storage, so nothing is
  written to Garage.
- **On "Kör AI igen"**, the **stored image is deleted** from Garage (never the image of a case:
  that retry is refused with `409` before the AI is asked). It is the only object: the AI
  copy is never stored, it is made again from the stored JPEG for each call.
- **No case is created.** The answer is `422` problem+json with the title `Bilden visar en person
  eller en registreringsskylt`. The page says "Bilden visar en person eller en registreringsskylt. Ta
  en ny bild utan dem och försök igen.", removes the image and lets the user choose a new one.
- **If the AI gives no usable answer**, nothing is rejected: `suggestion: null` as before, and the page
  offers "Kör AI igen".
- **An answer without the two fields** counts as `false` for both, so an answer in the old format
  works as before. A value that is not a boolean makes the whole answer unusable (`suggestion: null`).
- The licence plate redaction in the suggestion's text (`LicensePlateRedactor`) is unchanged.

Tests never send an image of a person or a plate to Gemini: they use a stub analyzer that returns
the flags without looking at the image. The backend logs only that an image was rejected, never
which flag or the object key.

### The prompt

The instruction is `backend/src/main/resources/ai/case-suggestion-prompt.txt` (Swedish). Besides
the format rules (JSON only, title at most 60 and description at most 400 characters, no people or
licence plates in the text, and `containsFace`/`containsLicensePlate` as defined
[above](#images-with-a-person-or-a-licence-plate)), it asks the model to pick **the single most serious defect**:

- **Safety risks first:** holes, cracks, potholes, trip hazards, broken paving, missing covers.
- **Cosmetic wear** (faded markings, dirt) only when there is no safety risk.
- The **title names that defect**; the **description** says where in the image it is and mentions
  other issues only briefly at the end.

### Prompt evaluation (opt-in)

`se.kommunfix.ai.PromptEvaluation` runs your own test images through the real pipeline (stored
JPEG → AI copy → Gemini with retries and the fallback model) and prints a short report. Like the
smoke test it **never runs in CI or in `./mvnw verify`** (the name does not match `*Test`, and it
needs `GOOGLE_API_KEY`).

1. Put test images (JPEG, PNG or WebP, **no people, faces or licence plates**) in `prompt-eval/` in
   the repository root. The folder is git-ignored: never commit the images. Another folder:
   `PROMPT_EVAL_DIR=/path/to/folder`.
2. Describe each image in `prompt-eval/cases.yaml`:

   ```yaml
   cases:
     - image: pothole.jpg              # relative to the folder
       focus: [potthål, hål, grop]     # the title should name one of these (case-insensitive)
       category: Gator och vägar       # optional: shown when the answer differs
     - image: kerb/crack.png
       focus: spricka
   ```

3. Run it:

   ```bash
   GOOGLE_API_KEY=... ./mvnw -pl backend test \
     -Dtest=PromptEvaluation -Dsurefire.failIfNoSpecifiedTests=false
   ```

The report has one line per image, then a summary:

```
pothole.jpg | Potthål i körbanan | Gator och vägar | focus: yes
kerb/crack.png | Blekta vägmarkeringar | Gator och vägar | focus: no
dark.jpg | no suggestion (see the log) | focus: no

Focus matched: 1 of 3
```

"focus: yes" means the suggested **title** contains one of the focus words; the description does
not count, because the title should name the most serious defect. The YAML is read as plain data
(no Java types), and images outside the folder are rejected. Every image costs one or more Gemini
calls from your free quota.

### Manual Gemini smoke test

The automated tests never call Gemini: they use a mocked `ChatModel` and a local HTTP stub of the
Gemini API. To check a real key and model by hand, run the opt-in smoke test
`se.kommunfix.ai.GeminiSmokeIT`. It is excluded from CI: its name does not match Surefire's test
pattern (`*Test`), and it is skipped unless `GOOGLE_API_KEY` is set.

```bash
# Uses your own free key (README, "AI analysis with Gemini"). Use only test images without
# people or licence plates: on the free tier Google may use what is sent.
GOOGLE_API_KEY=... ./mvnw -pl backend test \
  -Dtest=GeminiSmokeIT -Dsurefire.failIfNoSpecifiedTests=false

# Optional: another model, or your own JPEG/PNG test image instead of the built-in 16×16 one
GOOGLE_API_KEY=... GEMINI_MODEL=gemini-3.5-flash-lite GEMINI_SMOKE_IMAGE=/path/to/test.jpg \
  ./mvnw -pl backend test -Dtest=GeminiSmokeIT -Dsurefire.failIfNoSpecifiedTests=false
```

It passes when Gemini returns a usable suggestion and prints it. A failure means an invalid key,
an unknown model, a timeout or a used-up quota (HTTP 429); the log names the exception type only.

## `POST /api/images/{objectKey}/suggestion`

**"Kör AI igen":** asks the AI again for a suggestion about an image that is already stored, for
when the AI did not answer or the user is not happy with the suggestion. Nothing is uploaded and
nothing new is stored: the AI copy is made again from the stored JPEG, as on upload. No body.

```bash
curl -sS -X POST http://localhost:8080/api/images/<objectKey>/suggestion
```

`200 OK`:

```json
{ "suggestion": { "title": "Potthål i körbanan", "description": "…", "category": "Gator och vägar", "isIssue": true } }
```

`suggestion` is the same object as in the upload's answer, or `null` when the AI gave no usable
answer (the image is kept). The page replaces only category, title and description with it, never
the place, the time or the reporter's details.

| Status | `title` | When |
|--------|---------|------|
| 400 | `Ogiltig bildnyckel` | The key is not a canonical UUID. Storage is not asked. |
| 404 | `Bilden finns inte` | No stored image with this key (e.g. already rejected and deleted). |
| 409 | `Bilden hör redan till ett ärende` | A case already uses this image. Refused before the AI or storage is asked, and **the image is never deleted**. |
| 422 | `Bilden visar en person eller en registreringsskylt` | The AI saw a recognisable face or a readable licence plate: the stored image **has been deleted** ([rejection](#images-with-a-person-or-a-licence-plate)). |
| 429 | `För många försök, vänta en stund` | **Counts toward the same limit as uploads:** 20 a minute per client for both together. |
| 503 | `Bildlagringen svarar inte` | Garage failed, also while deleting a rejected image (then no suggestion is returned). |

Like `GET /api/images/{objectKey}`, anyone who knows the key may call it (no login yet,
[security.md](security.md)). An image that a case already uses gets `409` (checked in the case
table through `se.kommunfix.image.ImageUse`, implemented by `cases/CaseImageUse.java`), so a
retry can never delete the image of a case.

## `GET /api/images/{objectKey}`

Returns a stored image: the normalised JPEG from `POST /api/images/analyze` (never the original
upload). The backend streams it from Garage, so **Garage stays internal** (no public bucket, no
presigned URL handed to the browser).

| Part | Value |
|------|-------|
| `objectKey` | The `objectKey` from `POST /api/images/analyze`: a **UUID** in its canonical lower-case form. Anything else is `400` and is never sent to storage. |
| `200` | The JPEG bytes. `Content-Type: image/jpeg`, `Content-Length`, `Cache-Control: private` (browsers may cache it, shared caches may not), `X-Content-Type-Options: nosniff`. |
| `400` `Ogiltig bildnyckel` | The key is not a UUID. The problem's `instance` is `/api/images`, so the input is never echoed. |
| `404` `Bilden finns inte` | No stored image has this key. |
| `502` `Bildlagringen svarar inte` | Garage could not be reached or answered with an error. Details are logged (exception class only), never returned. |

Errors are problem details (`application/problem+json`), like for the upload.

> **Not protected yet.** There is no login, so anyone who knows a key can fetch the image. The key
> is a random UUID (it cannot be guessed, but it can leak). When login arrives this endpoint
> **must be protected**: see [security.md](security.md), section 3.

```bash
curl -sS -o image.jpg http://localhost:8080/api/images/00000000-0000-4000-8000-000000000001
```

Implementation: `ImageController.view` → `ImageAnalysisService.open` → `StorageService.open`.
