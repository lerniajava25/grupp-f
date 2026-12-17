package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The model's containsFace and containsLicensePlate (docs/api-images.md). */
class SuggestionParserPrivacyTest {

    private final SuggestionParser parser = new SuggestionParser();

    private Optional<CaseSuggestion> parse(String privacyFields) {
        return parser.parse(
                "{\"title\":\"Klotter på vägg\",\"description\":\"Klotter.\","
                        + "\"category\":\"Klotter och skadegörelse\",\"isIssue\":true"
                        + privacyFields
                        + "}");
    }

    @Test
    void readsAFace() {
        CaseSuggestion suggestion =
                parse(",\"containsFace\":true,\"containsLicensePlate\":false").orElseThrow();

        assertThat(suggestion.containsFace()).isTrue();
        assertThat(suggestion.containsLicensePlate()).isFalse();
        assertThat(suggestion.showsPersonOrPlate()).isTrue();
    }

    @Test
    void readsALicencePlate() {
        CaseSuggestion suggestion =
                parse(",\"containsFace\":false,\"containsLicensePlate\":true").orElseThrow();

        assertThat(suggestion.containsFace()).isFalse();
        assertThat(suggestion.containsLicensePlate()).isTrue();
        assertThat(suggestion.showsPersonOrPlate()).isTrue();
    }

    @Test
    void neitherMeansTheImageMayBeUsed() {
        CaseSuggestion suggestion =
                parse(",\"containsFace\":false,\"containsLicensePlate\":false").orElseThrow();

        assertThat(suggestion.showsPersonOrPlate()).isFalse();
    }

    @Test
    void missingFieldsAreFalseSoAnAnswerWithoutThemWorksAsBefore() {
        CaseSuggestion suggestion = parse("").orElseThrow();

        assertThat(suggestion.containsFace()).isFalse();
        assertThat(suggestion.containsLicensePlate()).isFalse();
    }

    @Test
    void aFieldThatIsNotABooleanMakesTheAnswerUnusable() {
        assertThat(parse(",\"containsFace\":\"yes\",\"containsLicensePlate\":false")).isEmpty();
        assertThat(parse(",\"containsFace\":false,\"containsLicensePlate\":1")).isEmpty();
    }

    @Test
    void theOldConstructorMeansNeither() {
        CaseSuggestion suggestion = new CaseSuggestion("t", "d", Category.OTHER, true);

        assertThat(suggestion.showsPersonOrPlate()).isFalse();
    }
}
