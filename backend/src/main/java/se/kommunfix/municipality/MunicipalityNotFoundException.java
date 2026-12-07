package se.kommunfix.municipality;

/** No municipality covers the position. Becomes 404 (MunicipalityProblemHandler). */
public class MunicipalityNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public MunicipalityNotFoundException() {
        super("No Swedish municipality covers this position.");
    }
}
