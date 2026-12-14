package se.kommunfix.notification;

import java.time.Duration;

/**
 * Sends an approved case to the recipient in the message (its municipality's address from the
 * registry). Implementations: {@link SimulatedCaseSender} (nothing is sent) and {@link
 * EmailCaseSender} (real email, locally to the MailDev test mailbox); {@code
 * kommunfix.notification.sender} chooses one. The case service only knows this interface.
 */
public interface CaseSender {

    /**
     * Delivers the case, or throws.
     *
     * @throws PermanentDeliveryFailureException if retrying cannot help: the case then skips its
     *     remaining automatic attempts and needs a person
     * @throws DeliveryFailedException (or any other RuntimeException) if the case was not delivered
     *     for now: the normal retries apply
     */
    void send(CaseMessage message);

    /**
     * The longest one {@link #send} can take, timeouts included. The delivery claims a whole batch
     * with one lease, so batch size × this must stay below the lease (checked at startup). Zero for
     * a sender that never waits on the network.
     */
    default Duration maxSendTime() {
        return Duration.ZERO;
    }
}
