# Image API

## `POST /api/images/analyze`

Uploads one image, reads its metadata (EXIF/GPS), stores it **privately** in object storage
(Garage, S3 API) and asks the AI for a case suggestion (title, description, category). Returns the
stored object, the metadata and the suggestion.

Implementation: `se.kommunfix.image` (`ImageController` → `ImageAnalysisService` →
`MetadataService` + `StorageService` + `se.kommunfix.ai.CaseSuggestionService`).

### Request

`Content-Type: multipart/form-data` with one field:

| Field | Type | Required | Notes |
|-------|------|----------|-------|
| `file` | file | yes | JPEG, PNG, HEIC or WebP, at most **10 MB**. The format is checked by the file's signature (magic bytes), and the part's declared content type must match it. |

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
| `contentType` | string | Detected format: `image/jpeg`, `image/png`, `image/heic` or `image/webp`. |
| `size` | number | Bytes. |
| `latitude`, `longitude` | number or `null` | WGS84 decimal degrees from EXIF GPS (south/west negative). Both `null` if missing, impossible or 0,0. |
| `capturedAt` | string or `null` | EXIF `DateTimeOriginal`, ISO-8601 local date-time **without time zone** (EXIF stores the camera's local time). |
| `orientation` | number or `null` | EXIF orientation 1–8. |
| `suggestion` | object or `null` | AI suggestion, see below. |

Missing metadata is `null`, never an absent field. GPS position and capture time are personal data:
they are returned only to the uploader and never logged.

#### `suggestion`

| Field | Type | Notes |
|-------|------|-------|
| `title` | string | Swedish, at most 60 characters. |
| `description` | string | Swedish, neutral and factual, at most 400 characters. |
| `category` | string | One of: `Gator och vägar`, `Gatubelysning`, `Parker och grönområden`, `Träd och vegetation`, `Klotter och skadegörelse`, `Nedskräpning och avfall`, `Skyltar och trafiksignaler`, `Vatten och avlopp`, `Snö och halka`, `Övrigt`. Unknown answers become `Övrigt`. |
| `isIssue` | boolean | `false` if the image shows no problem in a public space. |

The suggestion is only a suggestion: the user reviews and edits it before sending the case.

- **AI provider:** Gemini (Google GenAI through Spring AI, model `GEMINI_MODEL`, default
  `gemini-3.8-flash`) when `GOOGLE_API_KEY` is set. See the README for keys and GDPR.
- **No `GOOGLE_API_KEY`:** a fixed placeholder suggestion (`category: "Övrigt"`, `isIssue: true`,
  the description says no AI is configured). Nothing is sent to Google.
- **`suggestion: null`** (the request still succeeds with `200`) when the AI fails, times out
  (after 20 s), is rate limited or out of quota (HTTP 429, not retried) or gives no usable answer, or for **HEIC and WebP** images (see below). An AI problem never causes an error
  response.

**What the AI gets:** only the image, with **all metadata removed** first (EXIF incl. GPS, XMP,
IPTC, comments, PNG text chunks), and its content type. Never the GPS position, capture time or
any other metadata from the response. Metadata removal is implemented for JPEG and PNG; HEIC and
WebP images are therefore not sent to the AI at all. The instruction (`ai/case-suggestion-prompt.txt`)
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
| 400 | `Ogiltig bild` | Not JPEG/PNG/HEIC/WebP by its signature (or an unsupported declared type). | `UNSUPPORTED_TYPE` |
| 400 | `Ogiltig bild` | The declared content type does not match the file's content. | `CONTENT_MISMATCH` |
| 413 | `Bilden är för stor` | Larger than 10 MB. Usually rejected while uploading (multipart limit, no `reason`); `reason: TOO_LARGE` if it got through to validation. | – / `TOO_LARGE` |

`detail` explains the problem in English and never echoes client input (no filenames).
Nothing is stored when a request fails.

Limits (`application.properties`): `spring.servlet.multipart.max-file-size=10MB` (the same limit as
`StorageService`), `max-request-size=11MB`, `server.tomcat.max-swallow-size=12MB` (so an oversized
upload gets the 413 response instead of a reset connection).

### Examples

```bash
# Success
curl -sS -X POST http://localhost:8080/api/images/analyze \
  -F "file=@photo.jpg;type=image/jpeg"

# 400: wrong declared type
curl -sS -X POST http://localhost:8080/api/images/analyze \
  -F "file=@photo.png;type=image/jpeg"
```

The backend needs the storage settings from `.env` (`S3_*`, see `infra/garage/README.md`).
`GOOGLE_API_KEY` is optional (without it the placeholder suggestion is returned).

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
