package se.kommunfix.cases;

import java.util.List;

/**
 * No Swedish municipality covers the case's position (abroad, or the open sea outside the
 * territorial sea). Becomes 400 naming latitude and longitude (CaseProblemHandler), and the
 * category as well if that is unknown too, so the client hears about every invalid field at once.
 */
public class PositionOutsideMunicipalityException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final boolean categoryAlsoUnknown;

    public PositionOutsideMunicipalityException(boolean categoryAlsoUnknown) {
        super("No municipality at the position.");
        this.categoryAlsoUnknown = categoryAlsoUnknown;
    }

    /** The invalid fields, sorted. */
    public List<String> fields() {
        return categoryAlsoUnknown
                ? List.of("category", "latitude", "longitude")
                : List.of("latitude", "longitude");
    }
}
