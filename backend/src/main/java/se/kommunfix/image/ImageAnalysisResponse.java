package se.kommunfix.image;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDateTime;
import se.kommunfix.ai.CaseSuggestion;

/**
 * Result of POST /api/images/analyze. Metadata values are null when the image has none.
 *
 * @param suggestion AI suggestion (title, description, category, isIssue), or null if none
 */
@Schema(description = "Stored image, its metadata and the AI suggestion")
public record ImageAnalysisResponse(
        @Schema(
                        description = "Random UUID key of the privately stored object",
                        example = "00000000-0000-4000-8000-000000000001")
                String objectKey,
        @Schema(
                        description =
                                "Format of the stored image: always a JPEG (the original is never"
                                        + " stored)",
                        allowableValues = {"image/jpeg"})
                String contentType,
        @Schema(description = "Size of the stored JPEG in bytes", example = "482113") long size,
        @Schema(
                        description = "WGS84 latitude from EXIF GPS, null if missing",
                        nullable = true,
                        example = "57.7066")
                Double latitude,
        @Schema(
                        description = "WGS84 longitude from EXIF GPS, null if missing",
                        nullable = true,
                        example = "11.9668")
                Double longitude,
        @Schema(
                        description = "EXIF DateTimeOriginal, local time without time zone",
                        nullable = true,
                        example = "2026-11-20T14:30:15")
                LocalDateTime capturedAt,
        @Schema(description = "EXIF orientation 1–8", nullable = true, example = "6")
                Integer orientation,
        @Schema(description = "Suggested position and where it comes from") ImageLocation location,
        @Schema(
                        description =
                                "AI suggestion; null if the AI failed, timed out or is out of"
                                        + " quota (also after the retries and the fallback model)")
                CaseSuggestion suggestion) {}
