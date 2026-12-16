package se.kommunfix.cases;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import se.kommunfix.ai.Category;

/**
 * The JSON body of POST /api/recipients/lookup: a WGS84 position (the same rules as a case's) and
 * the category, as its Swedish name. A body, not URL parameters, so the position never ends up in
 * browser history or server logs.
 */
public record RecipientLookupRequest(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @KnownCategory String category) {

    /** Only after validation. */
    Category knownCategory() {
        return Category.fromText(category).orElseThrow();
    }
}
