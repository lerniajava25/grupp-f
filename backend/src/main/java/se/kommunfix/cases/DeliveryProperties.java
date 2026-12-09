package se.kommunfix.cases;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the background delivery ({@code kommunfix.delivery.*}, see application.properties).
 * Checked at startup.
 *
 * @param pauses the pause before each automatic retry; N pauses give N + 1 attempts in total
 * @param lease how long a case is held while one attempt runs; must be well above the sender's own
 *     timeout, or a slow attempt could be started a second time
 * @param batchSize the most cases one run of the job handles
 * @param pollInterval how often the job looks for due cases
 */
@Validated
@ConfigurationProperties("kommunfix.delivery")
public record DeliveryProperties(
        @NotEmpty List<@NotNull Duration> pauses,
        @NotNull Duration lease,
        @Positive int batchSize,
        @NotNull Duration pollInterval) {}
