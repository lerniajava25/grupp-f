package se.kommunfix.ai;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * AI settings ({@code kommunfix.ai.*}), filled from the environment variables GOOGLE_API_KEY and
 * GEMINI_MODEL (see application.properties and .env.example). The key is never in code; without it
 * {@link FakeImageAnalyzer} is used.
 */
@ConfigurationProperties("kommunfix.ai")
public record AiProperties(String googleApiKey, String geminiModel, Duration timeout) {

    /** A stable Gemini Flash model with a free tier that accepts images. */
    public static final String DEFAULT_GEMINI_MODEL = "gemini-3.8-flash";

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);

    public AiProperties {
        if (geminiModel == null || geminiModel.isBlank()) {
            geminiModel = DEFAULT_GEMINI_MODEL;
        }
        if (timeout == null) {
            timeout = DEFAULT_TIMEOUT;
        }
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
                + "]";
    }
}
