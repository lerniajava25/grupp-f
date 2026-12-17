package se.kommunfix.notification;

/** A {@link CaseSender} could not deliver a case. The message never contains case content. */
public class DeliveryFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final DeliveryFailure failure;

    public DeliveryFailedException(String message) {
        this(message, DeliveryFailure.OTHER);
    }

    public DeliveryFailedException(String message, DeliveryFailure failure) {
        super(message);
        this.failure = failure;
    }

    /** The kind of failure; {@link DeliveryFailure#OTHER} unless the sender knows more. */
    public DeliveryFailure failure() {
        return failure;
    }
}
