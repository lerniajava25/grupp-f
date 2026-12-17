package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** The prompt asks for containsFace and containsLicensePlate with the approved definitions. */
class CaseSuggestionPromptPrivacyTest {

    private final String prompt = CaseSuggestionPrompt.text();

    @Test
    void asksForBothFieldsInTheAnswer() {
        assertThat(prompt).contains("\"containsFace\"").contains("\"containsLicensePlate\"");
    }

    @Test
    void aFaceIsARecognisableHumanFaceNotAPersonFarAwayOrFromBehind() {
        assertThat(prompt)
                .contains("igenkännbart mänskligt ansikte")
                .contains("långt bort")
                .contains("bakifrån");
    }

    @Test
    void aPlateIsAReadableLicencePlate() {
        assertThat(prompt).contains("läsbar registreringsskylt");
    }
}
