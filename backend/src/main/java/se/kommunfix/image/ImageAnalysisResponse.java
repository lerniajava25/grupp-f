package se.kommunfix.image;

import java.time.LocalDateTime;
import se.kommunfix.ai.CaseSuggestion;

/**
 * Result of POST /api/images/analyze (docs/api-images.md). Metadata values are null when the image
 * has none.
 *
 * @param objectKey random UUID key of the privately stored object
 * @param contentType always image/jpeg: only a normalised JPEG is stored, never the original
 * @param size size of the stored JPEG in bytes
 * @param capturedAt EXIF DateTimeOriginal, local time without time zone
 * @param orientation EXIF orientation 1–8
 * @param suggestion AI suggestion (title, description, category, isIssue), or null if the AI
 *     failed, timed out or is out of quota
 */
public record ImageAnalysisResponse(
        String objectKey,
        String contentType,
        long size,
        Double latitude,
        Double longitude,
        LocalDateTime capturedAt,
        Integer orientation,
        ImageLocation location,
        CaseSuggestion suggestion) {}
