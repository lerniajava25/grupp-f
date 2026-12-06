package se.kommunfix.cases;

/**
 * A status change that {@link CaseStatus#canChangeTo} does not allow, e.g. submitting a case that
 * is already SENT. Becomes 409 Conflict (CaseProblemHandler).
 */
public class IllegalStatusChangeException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final CaseStatus current;
    private final CaseStatus requested;

    public IllegalStatusChangeException(CaseStatus current, CaseStatus requested) {
        super("A " + current + " case cannot become " + requested + ".");
        this.current = current;
        this.requested = requested;
    }

    public CaseStatus current() {
        return current;
    }

    public CaseStatus requested() {
        return requested;
    }
}
