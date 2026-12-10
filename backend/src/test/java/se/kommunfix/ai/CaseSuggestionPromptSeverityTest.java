package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The prompt focuses on the single most serious defect, and how the prompt is loaded. */
class CaseSuggestionPromptSeverityTest {

    private final String prompt = CaseSuggestionPrompt.text();

    @Test
    void asksForTheSingleMostSeriousDefect() {
        assertThat(prompt).containsIgnoringCase("allvarligaste").containsIgnoringCase("en enda");
    }

    @Test
    void prioritisesSafetyRisksOverCosmeticWear() {
        assertThat(prompt)
                .containsIgnoringCase("säkerhetsrisk")
                .containsIgnoringCase("hål")
                .containsIgnoringCase("sprickor")
                .containsIgnoringCase("potthål")
                .containsIgnoringCase("snubbelrisk")
                .containsIgnoringCase("trasig stenläggning")
                .containsIgnoringCase("saknade brunnslock")
                .containsIgnoringCase("kosmetisk")
                .containsIgnoringCase("blekta vägmarkeringar")
                .containsIgnoringCase("smuts");
        assertThat(prompt.indexOf("säkerhetsrisk"))
                .as("safety risks come before cosmetic wear")
                .isLessThan(prompt.indexOf("kosmetisk"));
    }

    @Test
    void theTitleNamesTheDefectAndTheDescriptionSaysWhereItIs() {
        assertThat(prompt)
                .contains("\"title\": namnge den allvarligaste bristen")
                .containsIgnoringCase("var på bilden")
                .containsIgnoringCase("andra problem")
                .containsIgnoringCase("kort");
    }

    @Test
    void keepsTheLengthLimitsAndTheJsonOnlyRule() {
        assertThat(prompt).contains("högst 60 tecken").contains("högst 400 tecken");
        assertThat(prompt).contains("ENBART med ett JSON-objekt");
    }

    @Test
    void renderReplacesTheCategoryPlaceholderWithEveryCategory() {
        String rendered = CaseSuggestionPrompt.render("Före\n{{categories}}\nEfter");

        assertThat(rendered).startsWith("Före\n- ").endsWith("\nEfter").doesNotContain("{{");
        for (Category category : Category.values()) {
            assertThat(rendered).contains("- " + category.displayName() + "\n");
        }
    }

    @Test
    void aTemplateWithoutThePlaceholderIsRejected() {
        assertThatThrownBy(() -> CaseSuggestionPrompt.render("Ingen lista här"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("{{categories}}");
    }

    @Test
    void aMissingResourceIsAClearError() {
        assertThatThrownBy(() -> CaseSuggestionPrompt.load("/ai/no-such-prompt.txt"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("/ai/no-such-prompt.txt");
    }

    @Test
    void theResourceIsLoadedAsUtf8() {
        assertThat(CaseSuggestionPrompt.load(CaseSuggestionPrompt.RESOURCE))
                .contains("svenska")
                .contains("Övrigt");
    }
}
