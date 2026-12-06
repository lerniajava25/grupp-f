package se.kommunfix.cases;

/**
 * A retry was requested, but the case has already used all {@link Case#MAX_DELIVERY_ATTEMPTS}
 * delivery attempts. The case stays DELIVERY_FAILED. Becomes 409 Conflict (CaseProblemHandler).
 */
public class DeliveryAttemptsExhaustedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DeliveryAttemptsExhaustedException() {
        super(
                "The case has already had "
                        + Case.MAX_DELIVERY_ATTEMPTS
                        + " delivery attempts, the maximum.");
    }
}
