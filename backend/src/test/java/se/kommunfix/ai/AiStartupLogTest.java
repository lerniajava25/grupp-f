package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** At startup the log says which analyzer is active, and never contains the key. */
@ExtendWith(OutputCaptureExtension.class)
class AiStartupLogTest {

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner().withUserConfiguration(AiConfiguration.class);

    @Test
    void logsTheFakeAnalyzerWhenNoKeyIsSet(CapturedOutput output) {
        runner.run(context -> assertThat(context).hasNotFailed());

        assertThat(output)
                .contains("AI analysis: FAKE analyzer")
                .contains("GOOGLE_API_KEY is not set")
                .doesNotContain("AI analysis: Gemini");
    }

    @Test
    void logsGeminiAndTheModelButNeverTheKey(CapturedOutput output) {
        runner.withPropertyValues(
                        "kommunfix.ai.google-api-key=secret-key-value-1234",
                        "kommunfix.ai.gemini-model=gemini-3.5-flash-lite")
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(output)
                .contains("AI analysis: Gemini")
                .contains("gemini-3.5-flash-lite")
                .doesNotContain("secret-key-value-1234")
                .doesNotContain("1234")
                .doesNotContain("FAKE analyzer");
    }

    @Test
    void logsACustomAnalyzerByItsType(CapturedOutput output) {
        runner.withBean(
                        ImageAnalyzer.class,
                        () -> (image, contentType) -> java.util.Optional.empty())
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(output).contains("AI analysis: custom analyzer");
    }
}
