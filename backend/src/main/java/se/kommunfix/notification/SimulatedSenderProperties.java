package se.kommunfix.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the simulated recipient ({@code kommunfix.notification.simulated.*}, see
 * application.properties). There is no recipient setting: each case goes to its municipality's
 * address from the registry (se.kommunfix.municipality).
 *
 * @param failDeliveries if true, every delivery fails (to try DELIVERY_FAILED, the automatic
 *     retries and NEEDS_ATTENTION)
 */
@ConfigurationProperties("kommunfix.notification.simulated")
public record SimulatedSenderProperties(boolean failDeliveries) {}
