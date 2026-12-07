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
 * <p>Logging: the call duration and the number of bytes sent; on failure the root cause class, the
 * HTTP status and Google's error code and message (anything that looks like an API key is masked).
 * Never the image, the answer or the key.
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
    private final SuggestionParser parser = new SuggestionParser();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public GeminiImageAnalyzer(
            ChatModel chatModel, MetadataStripper stripper, String model, Duration timeout) {
        this.chatModel = chatModel;
        this.stripper = stripper;
        this.model = model;
        this.timeout = timeout;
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
            return failed(new InterruptedException(), null, start);
        }
        Prompt prompt = prompt(stripped.get(), contentType);
        Future<ChatResponse> call = null;
        try {
            call = executor.submit(() -> chatModel.call(prompt));
            ChatResponse response = call.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            LOG.info(
                    "Gemini answered in {} ms (sent {} bytes)",
                    millisSince(start),
                    stripped.get().length);
            return answerOf(response).flatMap(parser::parse);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(e, call, start);
        } catch (TimeoutException e) {
            return failed(e, call, start);
        } catch (ExecutionException e) {
            return failed(e.getCause() == null ? e : e.getCause(), call, start);
        } catch (RuntimeException e) {
            return failed(e, call, start);
        }
    }

    private Prompt prompt(byte[] image, String contentType) {
        Media media =
                new Media(
                        MimeTypeUtils.parseMimeType(contentType.split(";", 2)[0].trim()),
                        new ByteArrayResource(image));
        UserMessage message =
                UserMessage.builder().text(CaseSuggestionPrompt.text()).media(media).build();
        return new Prompt(message, options(model));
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

    private static Optional<CaseSuggestion> failed(Throwable error, Future<?> call, long start) {
        if (call != null) {
            call.cancel(true);
        }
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
