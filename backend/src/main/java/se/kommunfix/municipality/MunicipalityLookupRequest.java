package se.kommunfix.municipality;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/**
 * The JSON body of POST /api/municipalities/lookup: a WGS84 position in decimal degrees, the same
 * rules as a case's position. The numbers are {@code Double}, so a missing value is {@code null}
 * (rejected) instead of silently becoming 0. It is a body, not URL parameters, so the position
 * never ends up in browser history or server logs.
 */
public record MunicipalityLookupRequest(
        @NotNull @DecimalMin("-90") @DecimalMax("90") Double latitude,
        @NotNull @DecimalMin("-180") @DecimalMax("180") Double longitude) {}
