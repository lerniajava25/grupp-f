package se.kommunfix.notification;

/**
 * A {@link CaseSender} could not deliver a case, and trying again cannot help (for example, the
 * mail server rejects the address with a 5xx reply). The case then skips its remaining automatic
 * attempts and needs a person (NEEDS_ATTENTION, docs/case-lifecycle.md). The message never contains
 * an address or case content.
 */
public class PermanentDeliveryFailureException extends DeliveryFailedException {

    private static final long serialVersionUID = 1L;

    public PermanentDeliveryFailureException(String message) {
        super(message);
    }

    public PermanentDeliveryFailureException(String message, DeliveryFailure failure) {
        super(message, failure);
    }
}
