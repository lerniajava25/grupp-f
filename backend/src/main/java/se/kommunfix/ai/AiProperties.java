package se.kommunfix.ai;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;

/**
 * AI settings ({@code kommunfix.ai.*}), filled from the environment variables GOOGLE_API_KEY,
 * GEMINI_MODEL and GEMINI_FALLBACK_MODEL (see application.properties and .env.example). The key is
 * never in code; without it {@link FakeImageAnalyzer} is used.
 *
 * @param googleApiKey the Gemini API key, or blank
 * @param geminiModel the model asked first
 * @param timeout timeout of each Gemini call
 * @param geminiFallbackModel the model asked after the first one failed with 503/429/timeout twice
 *     retried (see {@link GeminiRetry})
 * @param retryBackoff wait before the first retry; doubled before the next
 */
@ConfigurationProperties("kommunfix.ai")
public record AiProperties(
        String googleApiKey,
        String geminiModel,
        Duration timeout,
        String geminiFallbackModel,
        Duration retryBackoff) {

    /** A stable Gemini Flash model with a free tier that accepts images. */
    public static final String DEFAULT_GEMINI_MODEL = "gemini-3.8-flash";

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);

    /** Asked when the configured model is overloaded, out of quota or too slow. */
    public static final String DEFAULT_GEMINI_FALLBACK_MODEL = "gemini-2.5-flash";

    public static final Duration DEFAULT_RETRY_BACKOFF = Duration.ofSeconds(1);

    @ConstructorBinding
    public AiProperties {
        if (geminiModel == null || geminiModel.isBlank()) {
            geminiModel = DEFAULT_GEMINI_MODEL;
        }
        if (timeout == null) {
            timeout = DEFAULT_TIMEOUT;
        }
        if (geminiFallbackModel == null || geminiFallbackModel.isBlank()) {
            geminiFallbackModel = DEFAULT_GEMINI_FALLBACK_MODEL;
        }
        if (retryBackoff == null) {
            retryBackoff = DEFAULT_RETRY_BACKOFF;
        }
    }

    /** Key, model and timeout; the fallback model and backoff get their defaults. */
    public AiProperties(String googleApiKey, String geminiModel, Duration timeout) {
        this(googleApiKey, geminiModel, timeout, null, null);
    }

    public boolean hasGoogleApiKey() {
        return googleApiKey != null && !googleApiKey.isBlank();
    }

    /** Never prints the key (records include every field by default). */
    @Override
    public String toString() {
        return "AiProperties[googleApiKey="
                + (hasGoogleApiKey() ? "****" : "")
                + ", geminiModel="
                + geminiModel
                + ", timeout="
                + timeout
                + ", geminiFallbackModel="
                + geminiFallbackModel
                + ", retryBackoff="
                + retryBackoff
                + "]";
    }
}
