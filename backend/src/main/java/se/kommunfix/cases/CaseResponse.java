package se.kommunfix.cases;

import java.time.Instant;
import java.util.UUID;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityResponse;

/**
 * A case as the API returns it (docs/api-cases.md). {@code category} is written as its Swedish
 * display name, {@code status} as its enum name and {@code createdAt} as an ISO-8601 UTC instant.
 * {@code municipality} is the code and name of the municipality at the case's position, never its
 * contact address; null only for a case from before migration V6 outside every municipality. {@code
 * recipient} is who the case is sent to: Trafikverket for a road case on a state road, otherwise
 * the municipality (docs/api-road-owners.md).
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
        MunicipalityResponse municipality,
        RecipientResponse recipient) {

    /** A case sent to its municipality, not about a road. */
    public CaseResponse(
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
        this(
                id,
                title,
                category,
                description,
                latitude,
                longitude,
                imageKey,
                status,
                createdAt,
                municipality,
                municipality == null
                        ? null
                        : new RecipientResponse(municipality.name(), null, null));
    }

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
                        : MunicipalityResponse.from(found.getMunicipality()),
                RecipientResponse.from(found));
    }
}
