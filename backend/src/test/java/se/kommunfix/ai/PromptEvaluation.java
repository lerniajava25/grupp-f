package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;
import se.kommunfix.imaging.JpegNormalizer;

/**
 * Opt-in prompt evaluation against the real Gemini API. Never runs in CI or in {@code ./mvnw
 * verify}: the name does not match Surefire's test patterns (*Test), and it needs GOOGLE_API_KEY.
 * Run it yourself, see docs/api-images.md ("Prompt evaluation").
 *
 * <p>Reads {@code cases.yaml} and the images from a local, git-ignored folder (PROMPT_EVAL_DIR,
 * default {@code prompt-eval/} in the repository root), sends each image through the same pipeline
 * as the app (stored JPEG → AI copy → Gemini with retries and fallback model) and prints one line
 * per image: title, category and whether the title names the expected focus. Use only test images
 * without people or licence plates: on the free tier Google may use what is sent.
 */
@EnabledIfEnvironmentVariable(named = "GOOGLE_API_KEY", matches = ".*\\S.*")
class PromptEvaluation {

    @Test
    void evaluateThePrompt() throws Exception {
        Path folder = folder();
        Path yaml = folder.resolve("cases.yaml");
        assertThat(yaml)
                .as("create %s with your test images and cases.yaml (docs/api-images.md)", folder)
                .isRegularFile();
        List<PromptEvalCase> cases =
                PromptEvalCases.parse(Files.readString(yaml, StandardCharsets.UTF_8), folder);

        AiProperties properties =
                new AiProperties(
                        System.getenv("GOOGLE_API_KEY"),
                        System.getenv("GEMINI_MODEL"),
                        null,
                        System.getenv("GEMINI_FALLBACK_MODEL"),
                        null);
        JpegNormalizer storage = JpegNormalizer.forStorage();
        PromptEvalReport report = new PromptEvalReport(folder);
        ChatModel chatModel = GeminiClients.chatModel(properties);
        try (GeminiImageAnalyzer analyzer =
                new GeminiImageAnalyzer(
                        chatModel,
                        new MetadataStripper(),
                        properties.geminiModel(),
                        properties.timeout(),
                        GeminiRetry.of(properties))) {
            CaseSuggestionService service =
                    new CaseSuggestionService(analyzer, new MetadataStripper());
            for (PromptEvalCase evalCase : cases) {
                byte[] stored =
                        storage.normalize(
                                        Files.readAllBytes(evalCase.image()),
                                        evalCase.contentType())
                                .jpeg();
                Optional<CaseSuggestion> suggestion = service.suggest(stored, "image/jpeg");
                report.add(evalCase, suggestion);
            }
        } finally {
            if (chatModel instanceof AutoCloseable closeable) {
                closeable.close();
            }
        }
        System.out.println(
                "\nPrompt evaluation (model " + properties.geminiModel() + ")\n\n" + report.text());
    }

    /** PROMPT_EVAL_DIR, or prompt-eval/ in the repository root (works from root and backend/). */
    private static Path folder() {
        String configured = System.getenv("PROMPT_EVAL_DIR");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        Path fromBackend = Path.of("..", "prompt-eval");
        return (Files.isDirectory(fromBackend) ? fromBackend : Path.of("prompt-eval"))
                .toAbsolutePath()
                .normalize();
    }
}
