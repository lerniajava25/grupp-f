package se.kommunfix.cases;

/**
 * The case has no reporter (only a case from before migration V7), so there is no email to verify.
 */
public class MissingReporterException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public MissingReporterException() {
        super("The case has no reporter to verify");
    }
}
