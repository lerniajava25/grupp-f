package se.kommunfix.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A pretend recipient for development and the MVP: nothing is sent anywhere, not even to the
 * municipality's address in the message. A delivery only writes the case id to the log, never the
 * case content or the address (GDPR). With {@code fail-deliveries=true} every delivery fails
 * instead.
 */
public class SimulatedCaseSender implements CaseSender {

    private static final Logger log = LoggerFactory.getLogger(SimulatedCaseSender.class);

    private final SimulatedSenderProperties properties;

    public SimulatedCaseSender(SimulatedSenderProperties properties) {
        this.properties = properties;
    }

    @Override
    public void send(CaseMessage message) {
        if (properties.failDeliveries()) {
            throw new DeliveryFailedException("Simulated delivery failure (fail-deliveries=true).");
        }
        log.info("Case {} delivered (simulated, nothing was sent)", message.caseId());
    }
}
