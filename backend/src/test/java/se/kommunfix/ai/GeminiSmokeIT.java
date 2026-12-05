package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;

/**
 * Opt-in manual smoke test against the real Gemini API. Never runs in CI: the name does not match
 * Surefire's test patterns (*Test), and it also needs GOOGLE_API_KEY. Run it yourself, see
 * docs/api-images.md ("Manual Gemini smoke test"). Use only test images without people or licence
 * plates: on the free tier Google may use what is sent to improve its products.
 */
@EnabledIfEnvironmentVariable(named = "GOOGLE_API_KEY", matches = ".*\\S.*")
class GeminiSmokeIT {

    @Test
    void geminiAnswersWithAUsableSuggestion() throws Exception {
        AiProperties properties =
                new AiProperties(
                        System.getenv("GOOGLE_API_KEY"), System.getenv("GEMINI_MODEL"), null);
        byte[] image = image();
        ChatModel chatModel = GeminiClients.chatModel(properties);
        try (GeminiImageAnalyzer analyzer =
                new GeminiImageAnalyzer(
                        chatModel,
                        new MetadataStripper(),
                        properties.geminiModel(),
                        properties.timeout())) {

            Optional<CaseSuggestion> suggestion = analyzer.analyze(image, contentType());

            assertThat(suggestion)
                    .as(
                            "a suggestion from %s (empty = error, timeout or quota; see the log)",
                            properties.geminiModel())
                    .isPresent();
            System.out.println("Gemini suggestion: " + suggestion.get());
        } finally {
            if (chatModel instanceof AutoCloseable closeable) {
                closeable.close();
            }
        }
    }

    /** GEMINI_SMOKE_IMAGE (a JPEG or PNG of your own) or a tiny built-in test image. */
    private static byte[] image() throws IOException {
        String path = System.getenv("GEMINI_SMOKE_IMAGE");
        return path == null || path.isBlank()
                ? MetadataStripperTest.fixture("jpeg-without-exif.jpg")
                : Files.readAllBytes(Path.of(path));
    }

    private static String contentType() {
        String path = System.getenv("GEMINI_SMOKE_IMAGE");
        return path != null && path.toLowerCase(java.util.Locale.ROOT).endsWith(".png")
                ? "image/png"
                : "image/jpeg";
    }
}
