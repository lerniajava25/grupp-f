package se.kommunfix.municipality;

/**
 * The answer of POST /api/municipalities/lookup (docs/api-municipalities.md). The contact address
 * is deliberately not part of it.
 *
 * @param code four-digit kommunkod, e.g. "1480"
 * @param name e.g. "Göteborg"
 */
public record MunicipalityResponse(String code, String name) {

    public static MunicipalityResponse from(Municipality municipality) {
        return new MunicipalityResponse(municipality.getCode(), municipality.getName());
    }
}
