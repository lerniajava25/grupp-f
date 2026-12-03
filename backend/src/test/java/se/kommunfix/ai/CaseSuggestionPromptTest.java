package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class CaseSuggestionPromptTest {

    private final String prompt = CaseSuggestionPrompt.text();

    @Test
    void listsEveryCategoryByItsSwedishName() {
        for (Category category : Category.values()) {
            assertThat(prompt).contains(category.displayName());
        }
        assertThat(prompt).doesNotContain("{{");
    }

    @Test
    void asksForSwedishNeutralJsonOnlyWithLimits() {
        assertThat(prompt).contains("svenska").contains("JSON").contains("60").contains("400");
        assertThat(prompt)
                .contains("\"title\"")
                .contains("\"description\"")
                .contains("\"category\"")
                .contains("\"isIssue\"");
        assertThat(prompt).containsIgnoringCase("neutral").containsIgnoringCase("saklig");
    }

    @Test
    void forbidsDescribingPeopleFacesAndPlates() {
        assertThat(prompt)
                .containsIgnoringCase("personer")
                .containsIgnoringCase("ansikten")
                .containsIgnoringCase("registreringsnummer");
    }

    @Test
    void saysWhatToDoWhenThereIsNoProblem() {
        assertThat(prompt).contains("\"isIssue\": false");
    }

    @Test
    void containsNoMetadataPlaceholders() {
        assertThat(prompt).doesNotContainIgnoringCase("latitud").doesNotContainIgnoringCase("gps");
    }
}
