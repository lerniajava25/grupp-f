package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Which analyzer is used: Gemini only with a GOOGLE_API_KEY, otherwise the fake one. */
class AiConfigurationTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(AiConfiguration.class);

    @Test
    void withoutAKeyTheFakeAnalyzerIsUsedAndNoGeminiClientIsCreated() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(ImageAnalyzer.class);
            assertThat(context.getBean(ImageAnalyzer.class)).isInstanceOf(FakeImageAnalyzer.class);
            assertThat(context).doesNotHaveBean(ChatModel.class);
            assertThat(context).hasSingleBean(CaseSuggestionService.class);
        });
    }

    @Test
    void aBlankKeyCountsAsNoKey() {
        runner.withPropertyValues("kommunfix.ai.google-api-key=   ")
                .run(context ->
                        assertThat(context.getBean(ImageAnalyzer.class))
                                .isInstanceOf(FakeImageAnalyzer.class));
    }

    @Test
    void withAKeyGeminiIsUsed() {
        runner.withPropertyValues("kommunfix.ai.google-api-key=test-key-not-real")
                .run(context -> {
                    assertThat(context).hasSingleBean(ImageAnalyzer.class);
                    assertThat(context.getBean(ImageAnalyzer.class))
                            .isInstanceOf(GeminiImageAnalyzer.class);
                    assertThat(context).hasSingleBean(ChatModel.class);
                });
    }

    @Test
    void defaultsToAFreeTierFlashModelAndATwentySecondTimeout() {
        runner.run(context -> {
            AiProperties properties = context.getBean(AiProperties.class);
            assertThat(properties.geminiModel()).isEqualTo("gemini-3.8-flash");
            assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(20));
        });
    }

    @Test
    void modelAndTimeoutCanBeConfigured() {
        runner.withPropertyValues(
                        "kommunfix.ai.gemini-model=gemini-3.5-flash-lite",
                        "kommunfix.ai.timeout=5s")
                .run(context -> {
                    AiProperties properties = context.getBean(AiProperties.class);
                    assertThat(properties.geminiModel()).isEqualTo("gemini-3.5-flash-lite");
                    assertThat(properties.timeout()).isEqualTo(Duration.ofSeconds(5));
                });
    }

    @Test
    void theKeyIsNeverPrinted() {
        AiProperties properties =
                new AiProperties("secret-key-value", "gemini-3.8-flash", Duration.ofSeconds(20));

        assertThat(properties.toString()).doesNotContain("secret-key-value").contains("****");
        assertThat(properties.hasGoogleApiKey()).isTrue();
        assertThat(new AiProperties(null, null, null).hasGoogleApiKey()).isFalse();
    }
}
