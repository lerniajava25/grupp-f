package se.kommunfix.ai;

import com.google.genai.errors.ApiException;
import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.concurrent.TimeoutException;

/**
 * How {@link GeminiImageAnalyzer} handles a busy Gemini: a 503 (overloaded), 429 (quota) or a
 * timeout is retried up to {@code maxRetries} times, waiting {@code backoff}, then twice as long,
 * and so on. If the model still fails, {@code fallbackModel} gets one try (skipped if it is null,
 * blank or the same model). Other errors (e.g. 400, an invalid key) are never retried.
 *
 * <p>Each attempt has the configured timeout, so the worst case is (maxRetries + 2) × timeout plus
 * the backoff.
 */
public record GeminiRetry(int maxRetries, Duration backoff, String fallbackModel) {

    /** A single attempt, no fallback model. */
    public static final GeminiRetry NONE = new GeminiRetry(0, Duration.ZERO, null);

    /** Retries on the configured model before the fallback model is asked. */
    public static final int MAX_RETRIES = 2;

    public GeminiRetry {
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries must be >= 0");
        }
        backoff = backoff == null || backoff.isNegative() ? Duration.ZERO : backoff;
        fallbackModel = fallbackModel == null || fallbackModel.isBlank() ? null : fallbackModel;
    }

    /** The production policy: two retries with the configured backoff, then the fallback model. */
    public static GeminiRetry of(AiProperties properties) {
        return new GeminiRetry(
                MAX_RETRIES, properties.retryBackoff(), properties.geminiFallbackModel());
    }

    /** Wait before retry number {@code retry} (1-based): backoff, 2 × backoff, 4 × backoff … */
    public Duration delayBeforeRetry(int retry) {
        return backoff.multipliedBy(1L << Math.min(Math.max(retry - 1, 0), 20));
    }

    /** The fallback model to try after {@code model} failed, or null if there is none. */
    String fallbackFor(String model) {
        return fallbackModel == null || fallbackModel.equals(model) ? null : fallbackModel;
    }

    /** True for a 503 or 429 answer from Google, or a timeout, anywhere in the cause chain. */
    public static boolean isRetryable(Throwable error) {
        Throwable current = error;
        for (int depth = 0; current != null && depth < 20; depth++) {
            if (current instanceof ApiException api && (api.code() == 503 || api.code() == 429)) {
                return true;
            }
            if (current instanceof TimeoutException || current instanceof InterruptedIOException) {
                return true;
            }
            if (current.getCause() == current) {
                break;
            }
            current = current.getCause();
        }
        return false;
    }
}
