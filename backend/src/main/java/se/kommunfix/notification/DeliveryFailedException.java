package se.kommunfix.notification;

/** A {@link CaseSender} could not deliver a case. The message never contains case content. */
public class DeliveryFailedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public DeliveryFailedException(String message) {
        super(message);
    }
}
