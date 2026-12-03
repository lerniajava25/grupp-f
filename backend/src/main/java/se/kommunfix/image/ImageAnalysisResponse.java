package se.kommunfix.image;

import java.time.LocalDateTime;

/**
 * Result of POST /api/images/analyze. Metadata values are null when the image has none.
 *
 * @param suggestion AI suggestion (title, description, category); always null until the AI service
 *     exists
 */
public record ImageAnalysisResponse(
        String objectKey,
        String contentType,
        long size,
        Double latitude,
        Double longitude,
        LocalDateTime capturedAt,
        Integer orientation,
        Object suggestion) {}
