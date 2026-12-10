package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** GEMINI_FALLBACK_MODEL (default gemini-2.5-flash) and the retry settings of the Gemini bean. */
class AiFallbackConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(AiConfiguration.class);

    private static Path repoFile(String relative) {
        Path fromBackend = Path.of("..").resolve(relative);
        return Files.exists(fromBackend) ? fromBackend : Path.of(relative);
    }

    @Test
    void theFallbackModelDefaultsToGemini25FlashWithOneSecondBackoff() {
        runner.run(context -> {
            AiProperties properties = context.getBean(AiProperties.class);
            assertThat(properties.geminiFallbackModel()).isEqualTo("gemini-2.5-flash");
            assertThat(properties.retryBackoff()).isEqualTo(Duration.ofSeconds(1));
        });
        assertThat(new AiProperties(null, null, null).geminiFallbackModel())
                .isEqualTo(AiProperties.DEFAULT_GEMINI_FALLBACK_MODEL);
    }

    @Test
    void theFallbackModelAndBackoffCanBeConfigured() {
        runner.withPropertyValues(
                        "kommunfix.ai.gemini-fallback-model=gemini-3.5-flash-lite",
                        "kommunfix.ai.retry-backoff=250ms")
                .run(context -> {
                    AiProperties properties = context.getBean(AiProperties.class);
                    assertThat(properties.geminiFallbackModel()).isEqualTo("gemini-3.5-flash-lite");
                    assertThat(properties.retryBackoff()).isEqualTo(Duration.ofMillis(250));
                });
    }

    @Test
    void theGeminiBeanRetriesTwiceAndThenUsesTheFallbackModel() {
        runner.withPropertyValues("kommunfix.ai.google-api-key=test-key-not-real")
                .run(context -> {
                    GeminiImageAnalyzer analyzer =
                            (GeminiImageAnalyzer) context.getBean(ImageAnalyzer.class);
                    assertThat(analyzer.retry())
                            .isEqualTo(
                                    new GeminiRetry(2, Duration.ofSeconds(1), "gemini-2.5-flash"));
                });
    }

    @Test
    void theStartupLogNamesTheFallbackModel() {
        AiProperties properties =
                new AiProperties(
                        "k", "gemini-3.8-flash", null, "gemini-2.5-flash", Duration.ofSeconds(1));
        GeminiImageAnalyzer analyzer =
                new GeminiImageAnalyzer(
                        org.mockito.Mockito.mock(org.springframework.ai.chat.model.ChatModel.class),
                        new MetadataStripper(),
                        "gemini-3.8-flash",
                        Duration.ofSeconds(1),
                        GeminiRetry.of(properties));
        try {
            assertThat(AiConfiguration.describe(analyzer, properties))
                    .contains("model gemini-3.8-flash")
                    .contains("fallback gemini-2.5-flash");
        } finally {
            analyzer.close();
        }
    }

    @Test
    void theEnvironmentVariableIsWiredAndDocumented() throws Exception {
        assertThat(Files.readString(repoFile("backend/src/main/resources/application.properties")))
                .contains(
                        "kommunfix.ai.gemini-fallback-model=${GEMINI_FALLBACK_MODEL:gemini-2.5-flash}");
        assertThat(Files.readString(repoFile(".env.example")))
                .contains("GEMINI_FALLBACK_MODEL=gemini-2.5-flash");
    }
}
