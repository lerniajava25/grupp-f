package se.kommunfix.verification;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the code mail ({@code kommunfix.verification.mail.*}). In application.properties they
 * follow the case sender ({@code kommunfix.notification.*}): code mails go to the same SMTP server,
 * MailDev locally, which keeps every mail and relays none. Checked at startup.
 *
 * @param sender {@code email} (SMTP) or {@code simulated} (nothing is sent)
 * @param timeout limit of each wait of the SMTP client: connecting, a reply, a write
 */
@Validated
@ConfigurationProperties("kommunfix.verification.mail")
public record VerificationMailProperties(
        @NotNull @Pattern(regexp = "email|simulated") String sender,
        @NotBlank String host,
        @Positive @Max(65535) int port,
        @NotBlank String from,
        @NotNull Duration timeout) {}
