package se.kommunfix.cases;

/** No case has the requested id. Becomes 404 (CaseProblemHandler). */
public class CaseNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CaseNotFoundException() {
        super("No case with this id.");
    }
}
