package se.kommunfix.user;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * The lockout ({@code kommunfix.login.*}, see application.properties).
 *
 * @param maxFailures failed logins in a row that lock an account
 * @param lockDuration how long the lock lasts
 */
@Validated
@ConfigurationProperties("kommunfix.login")
public record LoginProperties(@Positive int maxFailures, @NotNull Duration lockDuration) {}
