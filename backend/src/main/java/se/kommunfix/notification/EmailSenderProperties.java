package se.kommunfix.notification;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the email sender ({@code kommunfix.notification.email.*}, see
 * application.properties), used only with {@code kommunfix.notification.sender=email}. Checked at
 * startup.
 *
 * <p>Jakarta Mail waits forever by default, so every wait has a limit here. The three timeouts
 * apply to one step each (connecting, one reply from the server, one write); {@code send-deadline}
 * caps a whole send, also against a server that is slow at every step without ever hitting a
 * timeout. It is the sender's {@link CaseSender#maxSendTime()}, which the delivery checks against
 * its lease.
 *
 * @param host SMTP host (MailDev locally: "localhost", in docker compose: "maildev")
 * @param port SMTP port (MailDev: 1025)
 * @param from sender address; must be under kommunfix.example
 * @param messageIdDomain right-hand side of the Message-ID {@code <case-<id>@domain>}
 */
@Validated
@ConfigurationProperties("kommunfix.notification.email")
public record EmailSenderProperties(
        @NotBlank String host,
        @Positive @Max(65535) int port,
        @NotBlank String from,
        @NotBlank String messageIdDomain,
        @NotNull Duration connectTimeout,
        @NotNull Duration readTimeout,
        @NotNull Duration writeTimeout,
        @NotNull Duration sendDeadline) {

    /** The sender address is in the test domain (the same rule as every recipient). */
    @AssertTrue(message = "must be an address under kommunfix.example")
    public boolean isFromATestAddress() {
        try {
            RecipientGuard.requireTestAddress(from);
            return true;
        } catch (PermanentDeliveryFailureException e) {
            return false;
        }
    }

    /** The deadline leaves room for at least connecting and one reply. */
    @AssertTrue(message = "send-deadline must be at least connect-timeout + read-timeout")
    public boolean isDeadlineLongEnough() {
        if (sendDeadline == null || connectTimeout == null || readTimeout == null) {
            return true; // reported by @NotNull
        }
        return sendDeadline.compareTo(connectTimeout.plus(readTimeout)) >= 0;
    }
}
