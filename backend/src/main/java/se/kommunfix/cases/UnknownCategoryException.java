package se.kommunfix.cases;

/** The request's category is not one of the known categories. Becomes 400 (CaseProblemHandler). */
public class UnknownCategoryException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public UnknownCategoryException() {
        super("Unknown category.");
    }
}
