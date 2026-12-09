package se.kommunfix.cases;

import java.time.Instant;
import java.util.UUID;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityResponse;

/**
 * A case as the API returns it (docs/api-cases.md). {@code category} is written as its Swedish
 * display name, {@code status} as its enum name and {@code createdAt} as an ISO-8601 UTC instant.
 * {@code municipality} is the code and name of the municipality the case is sent to, never its
 * contact address; null only for a case from before migration V6 outside every municipality.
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
        Instant createdAt,
        MunicipalityResponse municipality) {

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
                found.getCreatedAt(),
                found.getMunicipality() == null
                        ? null
                        : MunicipalityResponse.from(found.getMunicipality()));
    }
}
