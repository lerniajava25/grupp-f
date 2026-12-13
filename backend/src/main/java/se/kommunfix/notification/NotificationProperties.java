package se.kommunfix.notification;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Which {@link CaseSender} the backend uses ({@code kommunfix.notification.sender}). Bound only so
 * that an unknown value (e.g. {@code smtp}) stops the startup instead of leaving no sender.
 *
 * @param sender {@code simulated} when missing
 */
@ConfigurationProperties("kommunfix.notification")
public record NotificationProperties(@DefaultValue("simulated") Sender sender) {

    /** The available senders. */
    public enum Sender {
        /** Nothing is sent; the log gets the case id (SimulatedCaseSender). */
        SIMULATED,
        /** Real email, locally to the MailDev test mailbox (EmailCaseSender). */
        EMAIL
    }
}
