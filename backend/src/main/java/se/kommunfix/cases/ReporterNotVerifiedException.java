package se.kommunfix.cases;

/** The reporter's email address is not verified, so the case cannot be submitted (403). */
public class ReporterNotVerifiedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ReporterNotVerifiedException() {
        super("The reporter's email address must be verified with a code before submitting.");
    }
}
