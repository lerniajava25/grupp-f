package se.kommunfix.cases;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The JSON body of POST /api/cases (docs/api-cases.md). Every field is required, the reporter too
 * (its phone and address are optional). The client can never set id, status or createdAt: they are
 * not fields here. The numbers are {@code Double}, not {@code double}, so a missing value is {@code
 * null} (rejected) instead of silently becoming 0.
 *
 * @param category Swedish display name, e.g. "Gatubelysning" (checked in {@link CaseService})
 * @param imageKey the {@code objectKey} from POST /api/images/analyze (format only, not looked up)
 * @param reporter who reports it; personal data, never logged ({@link ReporterRequest})
 */
public record CreateCaseRequest(
        @NotBlank @Size(max = 100) String title,
        @NotBlank String category,
        @NotBlank @Size(max = 1000) String description,
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude,
        @NotNull @Pattern(regexp = CreateCaseRequest.UUID_PATTERN) String imageKey,
        @NotNull @Valid ReporterRequest reporter) {

    /** A UUID in its standard form. Stricter than UUID.fromString, which accepts "1-1-1-1-1". */
    static final String UUID_PATTERN =
            "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$";
}
