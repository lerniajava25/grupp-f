package se.kommunfix.notification;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the simulated recipient ({@code kommunfix.notification.simulated.*}, see
 * application.properties). Checked at startup: the application does not start without a valid
 * address.
 *
 * @param recipient placeholder address, until the municipality registry exists
 * @param failDeliveries if true, every delivery fails (to try DELIVERY_FAILED, the automatic
 *     retries and NEEDS_ATTENTION)
 */
@Validated
@ConfigurationProperties("kommunfix.notification.simulated")
public record SimulatedSenderProperties(
        @NotBlank @Email String recipient, boolean failDeliveries) {}
