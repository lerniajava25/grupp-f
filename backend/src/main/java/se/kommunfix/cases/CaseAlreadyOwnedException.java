package se.kommunfix.cases;

/** A claim of a case that is already in the caller's account (409 in the API). */
public class CaseAlreadyOwnedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public CaseAlreadyOwnedException() {
        super("The case already belongs to an account.");
    }
}
