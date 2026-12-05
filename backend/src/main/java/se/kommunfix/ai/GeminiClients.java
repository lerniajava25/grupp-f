package se.kommunfix.ai;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

/**
 * Creates the Spring AI chat model for the Gemini API (Google GenAI, API key). Fails fast: no
 * retries (a 429/quota answer is not retried) and an HTTP timeout, so a request never hangs.
 */
final class GeminiClients {

    private GeminiClients() {}

    static ChatModel chatModel(AiProperties properties) {
        return chatModel(properties, null);
    }

    /** {@code baseUrl} is only set by tests (local HTTP stub); null means the Gemini API. */
    static ChatModel chatModel(AiProperties properties, String baseUrl) {
        if (!properties.hasGoogleApiKey()) {
            throw new IllegalStateException("GOOGLE_API_KEY is not set");
        }
        HttpOptions.Builder http =
                HttpOptions.builder()
                        .timeout(Math.toIntExact(properties.timeout().toMillis()))
                        .retryOptions(HttpRetryOptions.builder().attempts(1).build());
        if (baseUrl != null) {
            http.baseUrl(baseUrl);
        }
        Client client =
                Client.builder()
                        .apiKey(properties.googleApiKey())
                        .httpOptions(http.build())
                        .build();
        return GoogleGenAiChatModel.builder()
                .genAiClient(client)
                .options(GeminiImageAnalyzer.options(properties.geminiModel()))
                .retryTemplate(new RetryTemplate(RetryPolicy.withMaxRetries(0)))
                .build();
    }
}
