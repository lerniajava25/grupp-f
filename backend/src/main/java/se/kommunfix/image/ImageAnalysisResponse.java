package se.kommunfix.image;

import java.time.LocalDateTime;
import se.kommunfix.ai.CaseSuggestion;

/**
 * Result of POST /api/images/analyze. Metadata values are null when the image has none.
 *
 * @param suggestion AI suggestion (title, description, category, isIssue), or null if none
 */
public record ImageAnalysisResponse(
        String objectKey,
        String contentType,
        long size,
        Double latitude,
        Double longitude,
        LocalDateTime capturedAt,
        Integer orientation,
        CaseSuggestion suggestion) {}
