package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Parsing the prompt evaluation's YAML file (the evaluation itself never runs in tests). */
class PromptEvalCasesTest {

    private static final Path DIR = Path.of("/tmp/prompt-eval");

    @Test
    void readsEachImageWithItsFocusWordsAndOptionalCategory() {
        String yaml =
                """
                # what each suggestion should focus on
                cases:
                  - image: pothole.jpg
                    focus: [potthål, hål, grop]
                    category: Gator och vägar
                  - image: sub/kerb.PNG
                    focus: spricka
                """;

        List<PromptEvalCase> cases = PromptEvalCases.parse(yaml, DIR);

        assertThat(cases)
                .containsExactly(
                        new PromptEvalCase(
                                DIR.resolve("pothole.jpg"),
                                List.of("potthål", "hål", "grop"),
                                "Gator och vägar"),
                        new PromptEvalCase(DIR.resolve("sub/kerb.PNG"), List.of("spricka"), null));
        assertThat(cases.get(0).contentType()).isEqualTo("image/jpeg");
        assertThat(cases.get(1).contentType()).isEqualTo("image/png");
    }

    @Test
    void knowsTheSupportedImageTypesByExtension() {
        assertThat(new PromptEvalCase(DIR.resolve("a.jpeg"), List.of("x"), null).contentType())
                .isEqualTo("image/jpeg");
        assertThat(new PromptEvalCase(DIR.resolve("a.webp"), List.of("x"), null).contentType())
                .isEqualTo("image/webp");
    }

    @Test
    void anEmptyFileHasNoCases() {
        assertThat(PromptEvalCases.parse("", DIR)).isEmpty();
        assertThat(PromptEvalCases.parse("cases: []", DIR)).isEmpty();
    }

    @Test
    void rejectsCasesWithoutImageOrFocus() {
        assertThatThrownBy(() -> PromptEvalCases.parse("cases:\n  - focus: [hål]\n", DIR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("case 1")
                .hasMessageContaining("image");
        assertThatThrownBy(() -> PromptEvalCases.parse("cases:\n  - image: a.jpg\n", DIR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("focus");
        assertThatThrownBy(() ->
                        PromptEvalCases.parse("cases:\n  - image: a.jpg\n    focus: []\n", DIR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("focus");
    }

    @Test
    void rejectsUnsupportedFormatsSuchAsHeic() {
        assertThatThrownBy(() ->
                        PromptEvalCases.parse("cases:\n  - image: a.heic\n    focus: hål\n", DIR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("JPEG, PNG or WebP");
    }

    @Test
    void imagesMustStayInsideTheFolder() {
        for (String image : List.of("../secret.jpg", "/etc/a.jpg", "sub/../../a.jpg")) {
            assertThatThrownBy(() ->
                            PromptEvalCases.parse(
                                    "cases:\n  - image: \"" + image + "\"\n    focus: hål\n", DIR))
                    .as(image)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("inside");
        }
    }

    @Test
    void rejectsYamlThatIsNotAListOfCases() {
        assertThatThrownBy(() -> PromptEvalCases.parse("- a\n- b\n", DIR))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cases");
        assertThatThrownBy(() -> PromptEvalCases.parse("cases: [1, 2]", DIR))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neverInstantiatesArbitraryTypes() {
        assertThatThrownBy(() ->
                        PromptEvalCases.parse(
                                "cases: !!java.util.ArrayList [{image: a.jpg, focus: hål}]\n"
                                        + "x: !!javax.script.ScriptEngineManager []",
                                DIR))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
