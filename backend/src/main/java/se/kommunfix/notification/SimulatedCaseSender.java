package se.kommunfix.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A pretend recipient for development and the MVP: nothing is sent anywhere. A delivery only writes
 * the case id and the placeholder address to the log, never the case content (GDPR). With {@code
 * fail-deliveries=true} every delivery fails instead.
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
        log.info(
                "Case {} delivered to {} (simulated, nothing was sent)",
                message.caseId(),
                properties.recipient());
    }
}
