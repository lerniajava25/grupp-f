package se.kommunfix.cases;

import java.time.Instant;
import java.util.UUID;
import se.kommunfix.ai.Category;

/**
 * A case as the API returns it (docs/api-cases.md). {@code category} is written as its Swedish
 * display name, {@code status} as its enum name and {@code createdAt} as an ISO-8601 UTC instant.
 */
public record CaseResponse(
        UUID id,
        String title,
        Category category,
        String description,
        double latitude,
        double longitude,
        UUID imageKey,
        CaseStatus status,
        Instant createdAt) {

    static CaseResponse from(Case found) {
        return new CaseResponse(
                found.getId(),
                found.getTitle(),
                found.getCategory(),
                found.getDescription(),
                found.getLatitude(),
                found.getLongitude(),
                found.getImageKey(),
                found.getStatus(),
                found.getCreatedAt());
    }
}
