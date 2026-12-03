# Image API

## `POST /api/images/analyze`

Uploads one image, reads its metadata (EXIF/GPS) and stores it **privately** in object storage
(Garage, S3 API). Returns the stored object and the metadata. The AI suggestion (title,
description, category) comes later; until then `suggestion` is always `null`.

Implementation: `se.kommunfix.image` (`ImageController` → `ImageAnalysisService` →
`MetadataService` + `StorageService`).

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
  "suggestion": null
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
| `suggestion` | `null` | Reserved for the AI suggestion. |

Missing metadata is `null`, never an absent field. GPS position and capture time are personal data:
they are returned only to the uploader and never logged.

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
