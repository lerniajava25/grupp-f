package se.kommunfix.cases;

import se.kommunfix.verification.VerificationResult;

/** The code was not accepted: wrong, expired or too many attempts. Nothing was submitted. */
public class CodeRejectedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final VerificationResult result;

    public CodeRejectedException(VerificationResult result) {
        super("The code was not accepted (" + result + ")");
        this.result = result;
    }

    public VerificationResult result() {
        return result;
    }
}
