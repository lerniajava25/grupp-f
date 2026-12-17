package se.kommunfix.ratelimit;

import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Requests per client and minute ({@code kommunfix.rate-limit.*}, see application.properties).
 * Checked at startup.
 *
 * @param imageAnalysisPerMinute {@code POST /api/images/analyze} (each one stores an image and asks
 *     the AI) and {@code POST /api/images/{objectKey}/suggestion} ("Kör AI igen"), together
 * @param caseCreationPerMinute {@code POST /api/cases}
 */
@Validated
@ConfigurationProperties("kommunfix.rate-limit")
public record RateLimitProperties(
        @Positive int imageAnalysisPerMinute, @Positive int caseCreationPerMinute) {}
