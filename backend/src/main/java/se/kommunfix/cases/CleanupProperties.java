package se.kommunfix.cases;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of the draft clean-up ({@code kommunfix.cleanup.*}, see application.properties). Checked
 * at startup.
 *
 * @param draftMaxAge a draft not submitted within this time is deleted, with its image
 * @param interval how often the clean-up runs
 * @param batchSize the most drafts one run deletes
 */
@Validated
@ConfigurationProperties("kommunfix.cleanup")
public record CleanupProperties(
        @NotNull Duration draftMaxAge, @NotNull Duration interval, @Positive int batchSize) {}
