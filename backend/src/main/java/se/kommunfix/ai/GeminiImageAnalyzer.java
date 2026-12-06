package se.kommunfix.ai;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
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
 * timeout, a 429/quota answer or any other error gives an empty result. Only the exception type is
 * logged, never the image, the answer or the key.
 */
public final class GeminiImageAnalyzer implements ImageAnalyzer, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(GeminiImageAnalyzer.class);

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
        if (Thread.currentThread().isInterrupted()) {
            // Checked up front: Future.get() returns an already finished result without looking at
            // the interrupt flag, so an interrupted caller would otherwise sometimes get an answer.
            return failed(new InterruptedException(), null);
        }
        Prompt prompt = prompt(stripped.get(), contentType);
        Future<ChatResponse> call = null;
        try {
            call = executor.submit(() -> chatModel.call(prompt));
            return answerOf(call.get(timeout.toMillis(), TimeUnit.MILLISECONDS))
                    .flatMap(parser::parse);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return failed(e, call);
        } catch (TimeoutException e) {
            return failed(e, call);
        } catch (ExecutionException e) {
            return failed(e.getCause() == null ? e : e.getCause(), call);
        } catch (RuntimeException e) {
            return failed(e, call);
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

    private static Optional<CaseSuggestion> failed(Throwable error, Future<?> call) {
        if (call != null) {
            call.cancel(true);
        }
        LOG.warn(
                "Gemini analysis failed ({}); continuing without a suggestion",
                error.getClass().getSimpleName());
        return Optional.empty();
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
