package se.kommunfix.ai;

import com.google.genai.errors.ApiException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.util.MimeTypeUtils;

/**
 * Image analysis with Gemini through a Spring AI {@link ChatModel}. The image is always stripped of
 * metadata here too (no GPS or EXIF ever leaves the backend, even if a caller forgets), then sent
 * with the shared prompt; the answer goes through {@link SuggestionParser}. Never throws: a
 * timeout, a 429/quota answer or any other error gives an empty result.
 *
 * <p>Resilience ({@link GeminiRetry}): a 503, 429 or timeout is retried with a growing backoff,
 * then the fallback model gets one try. Other errors are not retried.
 *
 * <p>Logging: the call duration, the number of bytes sent and which model answered; on failure the
 * root cause class, the HTTP status and Google's error code and message (anything that looks like
 * an API key is masked). Never the image, the answer or the key.
 */
public final class GeminiImageAnalyzer implements ImageAnalyzer, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(GeminiImageAnalyzer.class);

    /** Google API keys ("AIza" + 35 characters); masked if an error message ever echoes one. */
    private static final Pattern API_KEY = Pattern.compile("AIza[0-9A-Za-z_\\-]{20,}");

    private static final int MAX_MESSAGE = 300;

    private final ChatModel chatModel;
    private final MetadataStripper stripper;
    private final String model;
    private final Duration timeout;
    private final GeminiRetry retry;
    private final SuggestionParser parser = new SuggestionParser();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    /** A single attempt on {@code model}: no retries, no fallback model. */
    public GeminiImageAnalyzer(
            ChatModel chatModel, MetadataStripper stripper, String model, Duration timeout) {
        this(chatModel, stripper, model, timeout, GeminiRetry.NONE);
    }

    public GeminiImageAnalyzer(
            ChatModel chatModel,
            MetadataStripper stripper,
            String model,
            Duration timeout,
            GeminiRetry retry) {
        this.chatModel = chatModel;
        this.stripper = stripper;
        this.model = model;
        this.timeout = timeout;
        this.retry = retry;
    }

    /** The configured model, asked first. */
    public String model() {
        return model;
    }

    public GeminiRetry retry() {
        return retry;
    }

    /** Request options: the configured model, answer as JSON. */
    static GoogleGenAiChatOptions options(String model) {
        return GoogleGenAiChatOptions.builder()
                .model(model)
                .responseMimeType("application/json")
                .build();
    }

    @Override
    public Optional<CaseSuggestion> analyze(byte[] image, String contentType) {
        Optional<byte[]> stripped = stripper.strip(image, contentType);
        if (stripped.isEmpty()) {
            return Optional.empty();
        }
        long start = System.nanoTime();
        if (Thread.currentThread().isInterrupted()) {
            // Checked up front: Future.get() returns an already finished result without looking at
            // the interrupt flag, so an interrupted caller would otherwise sometimes get an answer.
            return failed(new InterruptedException(), start);
        }
        String current = model;
        int attempt = 1;
        while (true) {
            Attempt result = call(current, stripped.get(), contentType);
            if (result.error == null) {
                LOG.info(
                        "Gemini answered in {} ms (sent {} bytes), model {}, attempt {}",
                        millisSince(start),
                        stripped.get().length,
                        current,
                        attempt);
                return answerOf(result.response).flatMap(parser::parse);
            }
            Throwable error = result.error;
            if (error instanceof InterruptedException || !GeminiRetry.isRetryable(error)) {
                return failed(error, start);
            }
            String fallback = retry.fallbackFor(current);
            if (current.equals(model) && attempt <= retry.maxRetries()) {
                Duration delay = retry.delayBeforeRetry(attempt);
                LOG.warn(
                        "Gemini {} attempt {} failed: {}; retrying in {} ms",
                        current,
                        attempt,
                        describe(error),
                        delay.toMillis());
                if (!sleep(delay)) {
                    return failed(new InterruptedException(), start);
                }
                attempt++;
            } else if (current.equals(model) && fallback != null) {
                LOG.warn(
                        "Gemini {} attempt {} failed: {}; trying the fallback model {}",
                        current,
                        attempt,
                        describe(error),
                        fallback);
                current = fallback;
                attempt = 1;
            } else {
                return failed(error, start);
            }
        }
    }

    /** One call: the response (may be null) if {@code error} is null, else the error. */
    private record Attempt(ChatResponse response, Throwable error) {}

    private Attempt call(String callModel, byte[] image, String contentType) {
        if (Thread.currentThread().isInterrupted()) {
            return new Attempt(null, new InterruptedException());
        }
        Prompt prompt = prompt(image, contentType, callModel);
        Future<ChatResponse> call = null;
        try {
            call = executor.submit(() -> chatModel.call(prompt));
            return new Attempt(call.get(timeout.toMillis(), TimeUnit.MILLISECONDS), null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return cancelled(call, e);
        } catch (TimeoutException e) {
            return cancelled(call, e);
        } catch (ExecutionException e) {
            return cancelled(call, e.getCause() == null ? e : e.getCause());
        } catch (RuntimeException e) {
            return cancelled(call, e);
        }
    }

    private static Attempt cancelled(Future<?> call, Throwable error) {
        if (call != null) {
            call.cancel(true);
        }
        return new Attempt(null, error);
    }

    /** False if interrupted while waiting (the interrupt flag is kept). */
    private static boolean sleep(Duration delay) {
        try {
            Thread.sleep(delay);
            return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private Prompt prompt(byte[] image, String contentType, String callModel) {
        Media media =
                new Media(
                        MimeTypeUtils.parseMimeType(contentType.split(";", 2)[0].trim()),
                        new ByteArrayResource(image));
        UserMessage message =
                UserMessage.builder().text(CaseSuggestionPrompt.text()).media(media).build();
        return new Prompt(message, options(callModel));
    }

    private static Optional<String> answerOf(ChatResponse response) {
        if (response == null) {
            return Optional.empty();
        }
        Generation generation = response.getResult();
        if (generation == null || generation.getOutput() == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(generation.getOutput().getText());
    }

    private static Optional<CaseSuggestion> failed(Throwable error, long start) {
        LOG.warn(
                "Gemini analysis failed after {} ms: {}; continuing without a suggestion",
                millisSince(start),
                describe(error));
        return Optional.empty();
    }

    private static long millisSince(long start) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    /**
     * Root cause class, plus HTTP status and Google's error status/message if the cause chain has a
     * Google API error (e.g. "ClientException, HTTP 429, RESOURCE_EXHAUSTED: Quota exceeded …").
     */
    static String describe(Throwable error) {
        Throwable root = error;
        ApiException api = error instanceof ApiException found ? found : null;
        int depth = 0;
        while (root.getCause() != null && root.getCause() != root && depth++ < 20) {
            root = root.getCause();
            if (api == null && root instanceof ApiException found) {
                api = found;
            }
        }
        StringBuilder text = new StringBuilder(root.getClass().getSimpleName());
        if (api != null) {
            text.append(", HTTP ").append(api.code());
            if (api.status() != null && !api.status().isBlank()) {
                text.append(", ").append(api.status());
            }
            text.append(": ").append(clean(api.message()));
        } else if (root.getMessage() != null) {
            text.append(": ").append(clean(root.getMessage()));
        }
        return text.toString();
    }

    private static String clean(String message) {
        if (message == null) {
            return "no message";
        }
        String oneLine =
                API_KEY.matcher(message).replaceAll("[masked key]").replaceAll("\\s+", " ").trim();
        return oneLine.length() <= MAX_MESSAGE ? oneLine : oneLine.substring(0, MAX_MESSAGE) + "…";
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
