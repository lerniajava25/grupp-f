package se.kommunfix.notification;

/**
 * Sends an approved case to the responsible recipient. Today the only implementation is {@link
 * SimulatedCaseSender}; a real email sender (recipient from the municipality registry) will be
 * another implementation. The case service only knows this interface.
 */
public interface CaseSender {

    /**
     * Delivers the case, or throws.
     *
     * @throws DeliveryFailedException (or any other RuntimeException) if the case was not delivered
     */
    void send(CaseMessage message);
}
