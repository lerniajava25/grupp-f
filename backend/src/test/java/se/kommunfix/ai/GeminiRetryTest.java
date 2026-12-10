package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.google.genai.errors.ClientException;
import com.google.genai.errors.ServerException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * Gemini resilience: a 503, 429 or timeout is retried twice with a growing backoff, then the
 * fallback model gets one try. Other errors are not retried. The ChatModel is a Mockito mock.
 */
@ExtendWith(OutputCaptureExtension.class)
class GeminiRetryTest {

    private static final String PRIMARY = "primary-model";
    private static final String FALLBACK = "fallback-model";
    private static final String ANSWER =
            "{\"title\":\"Hål i vägen\",\"description\":\"Ett hål.\","
                    + "\"category\":\"Gator och vägar\",\"isIssue\":true}";

    /** What the mock does on each call: given the model and the 1-based call number. */
    private interface Behaviour {
        ChatResponse call(String model, int number) throws Exception;
    }

    private final ChatModel chatModel = mock(ChatModel.class);
    private final List<String> models = new CopyOnWriteArrayList<>();
    private final CountDownLatch release = new CountDownLatch(1);
    private GeminiImageAnalyzer analyzer;

    @AfterEach
    void close() {
        release.countDown();
        if (analyzer != null) {
            analyzer.close();
        }
    }

    private Optional<CaseSuggestion> analyze(GeminiRetry retry, Behaviour behaviour) {
        when(chatModel.call(any(Prompt.class)))
                .thenAnswer(invocation -> {
                    Prompt prompt = invocation.getArgument(0);
                    String model = prompt.getOptions().getModel();
                    models.add(model);
                    return behaviour.call(model, models.size());
                });
        analyzer =
                new GeminiImageAnalyzer(
                        chatModel, new MetadataStripper(), PRIMARY, Duration.ofMillis(300), retry);
        return analyzer.analyze(
                MetadataStripperTest.fixture("jpeg-without-exif.jpg"), "image/jpeg");
    }

    private static GeminiRetry retry() {
        return new GeminiRetry(2, Duration.ofMillis(10), FALLBACK);
    }

    private static ChatResponse answer() {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(ANSWER))));
    }

    private static ServerException unavailable() {
        return new ServerException(503, "UNAVAILABLE", "The model is overloaded.");
    }

    private static ClientException quota() {
        return new ClientException(429, "RESOURCE_EXHAUSTED", "Quota exceeded");
    }

    @Test
    void a503IsRetriedAndTheLaterAnswerIsUsed(CapturedOutput output) {
        Optional<CaseSuggestion> suggestion =
                analyze(
                        retry(),
                        (model, number) -> {
                            if (number <= 2) {
                                throw unavailable();
                            }
                            return answer();
                        });

        assertThat(suggestion).map(CaseSuggestion::title).contains("Hål i vägen");
        assertThat(models).containsExactly(PRIMARY, PRIMARY, PRIMARY);
        assertThat(output)
                .contains("Gemini " + PRIMARY + " attempt 1 failed: ServerException, HTTP 503")
                .contains("retrying in 10 ms")
                .contains("retrying in 20 ms")
                .containsPattern(
                        "Gemini answered in \\d+ ms \\(sent \\d+ bytes\\), model " + PRIMARY);
    }

    @Test
    void after429TwiceRetriedTheFallbackModelAnswers(CapturedOutput output) {
        Optional<CaseSuggestion> suggestion =
                analyze(
                        retry(),
                        (model, number) -> {
                            if (model.equals(PRIMARY)) {
                                throw quota();
                            }
                            return answer();
                        });

        assertThat(suggestion).isPresent();
        assertThat(models).containsExactly(PRIMARY, PRIMARY, PRIMARY, FALLBACK);
        assertThat(output)
                .contains("trying the fallback model " + FALLBACK)
                .containsPattern(
                        "Gemini answered in \\d+ ms \\(sent \\d+ bytes\\), model " + FALLBACK);
    }

    @Test
    void aTimeoutIsRetried() {
        Optional<CaseSuggestion> suggestion =
                analyze(
                        retry(),
                        (model, number) -> {
                            if (number == 1) {
                                release.await(10, TimeUnit.SECONDS);
                            }
                            return answer();
                        });

        assertThat(suggestion).isPresent();
        assertThat(models).containsExactly(PRIMARY, PRIMARY);
    }

    @Test
    void otherErrorsAreNotRetried(CapturedOutput output) {
        Optional<CaseSuggestion> suggestion =
                analyze(
                        retry(),
                        (model, number) -> {
                            throw new ClientException(
                                    400, "INVALID_ARGUMENT", "API key not valid.");
                        });

        assertThat(suggestion).isEmpty();
        assertThat(models).containsExactly(PRIMARY);
        assertThat(output).contains("Gemini analysis failed after").contains("HTTP 400");
    }

    @Test
    void whenTheFallbackFailsTooThereIsNoSuggestion(CapturedOutput output) {
        Optional<CaseSuggestion> suggestion =
                analyze(
                        retry(),
                        (model, number) -> {
                            throw unavailable();
                        });

        assertThat(suggestion).isEmpty();
        assertThat(models).containsExactly(PRIMARY, PRIMARY, PRIMARY, FALLBACK);
        assertThat(output)
                .contains("Gemini analysis failed after")
                .contains("continuing without a suggestion");
    }

    @Test
    void theFallbackIsSkippedWhenItIsTheSameModelOrMissing() {
        analyze(
                new GeminiRetry(2, Duration.ofMillis(1), PRIMARY),
                (model, number) -> {
                    throw unavailable();
                });
        assertThat(models).containsExactly(PRIMARY, PRIMARY, PRIMARY);

        models.clear();
        analyzer.close();
        analyze(
                new GeminiRetry(2, Duration.ofMillis(1), null),
                (model, number) -> {
                    throw unavailable();
                });
        assertThat(models).containsExactly(PRIMARY, PRIMARY, PRIMARY);
    }

    @Test
    void theBackoffDoublesAndNoRetryMeansOneAttempt() {
        GeminiRetry retry = new GeminiRetry(2, Duration.ofSeconds(1), FALLBACK);
        assertThat(retry.delayBeforeRetry(1)).isEqualTo(Duration.ofSeconds(1));
        assertThat(retry.delayBeforeRetry(2)).isEqualTo(Duration.ofSeconds(2));
        assertThat(GeminiRetry.NONE.maxRetries()).isZero();
        assertThat(GeminiRetry.NONE.fallbackModel()).isNull();
    }

    @Test
    void retryableMeans503Or429OrATimeout() {
        assertThat(GeminiRetry.isRetryable(unavailable())).isTrue();
        assertThat(GeminiRetry.isRetryable(quota())).isTrue();
        assertThat(GeminiRetry.isRetryable(new RuntimeException("wrapped", quota()))).isTrue();
        assertThat(GeminiRetry.isRetryable(new java.util.concurrent.TimeoutException())).isTrue();
        assertThat(
                        GeminiRetry.isRetryable(
                                new RuntimeException(new java.net.SocketTimeoutException())))
                .isTrue();
        assertThat(GeminiRetry.isRetryable(new ServerException(500, "INTERNAL", "boom"))).isFalse();
        assertThat(GeminiRetry.isRetryable(new ClientException(400, "INVALID_ARGUMENT", "x")))
                .isFalse();
        assertThat(GeminiRetry.isRetryable(new IllegalStateException("parse"))).isFalse();
    }
}
