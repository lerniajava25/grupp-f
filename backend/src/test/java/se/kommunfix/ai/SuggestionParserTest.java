package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.Optional;
import java.util.Random;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SuggestionParserTest {

    private final SuggestionParser parser = new SuggestionParser();

    private static String json(String title, String description, String category, String isIssue) {
        return "{\"title\":"
                + title
                + ",\"description\":"
                + description
                + ",\"category\":"
                + category
                + ",\"isIssue\":"
                + isIssue
                + "}";
    }

    @Test
    void parsesAValidAnswer() {
        Optional<CaseSuggestion> s =
                parser.parse(
                        json(
                                "\"Trasig gatlykta\"",
                                "\"Lyktan vid gångvägen lyser inte.\"",
                                "\"Gatubelysning\"",
                                "true"));
        assertThat(s)
                .contains(
                        new CaseSuggestion(
                                "Trasig gatlykta",
                                "Lyktan vid gångvägen lyser inte.",
                                Category.STREET_LIGHTING,
                                true));
    }

    @Test
    void acceptsTheAnswerInsideOneJsonCodeFence() {
        String fenced =
                "```json\n"
                        + json(
                                "\"Hål i vägen\"",
                                "\"Ett djupt hål.\"",
                                "\"Gator och vägar\"",
                                "true")
                        + "\n```";
        assertThat(parser.parse(fenced)).map(CaseSuggestion::category).contains(Category.STREETS);
    }

    @Test
    void categoryMatchesDisplayNameOrCodeIgnoringCase() {
        assertThat(parser.parse(json("\"t\"", "\"d\"", "\"  snö OCH halka \"", "true")))
                .map(CaseSuggestion::category)
                .contains(Category.SNOW);
        assertThat(parser.parse(json("\"t\"", "\"d\"", "\"GRAFFITI\"", "true")))
                .map(CaseSuggestion::category)
                .contains(Category.GRAFFITI);
    }

    @Test
    void unknownOrMissingCategoryBecomesOther() {
        assertThat(parser.parse(json("\"t\"", "\"d\"", "\"Rymdskrot\"", "true")))
                .map(CaseSuggestion::category)
                .contains(Category.OTHER);
        assertThat(parser.parse("{\"title\":\"t\",\"description\":\"d\",\"isIssue\":true}"))
                .map(CaseSuggestion::category)
                .contains(Category.OTHER);
        assertThat(parser.parse(json("\"t\"", "\"d\"", "42", "true")))
                .map(CaseSuggestion::category)
                .contains(Category.OTHER);
    }

    @Test
    void notAnIssueIsKept() {
        assertThat(
                        parser.parse(
                                json(
                                        "\"Ingen synlig skada\"",
                                        "\"Bilden visar en hel park.\"",
                                        "\"Övrigt\"",
                                        "false")))
                .map(CaseSuggestion::isIssue)
                .contains(false);
    }

    @Test
    void overlongTextIsTrimmedWithinTheLimits() {
        String longTitle = "Mycket lång rubrik ".repeat(10);
        String longDescription = "Beskrivning av problemet med flera ord. ".repeat(30);
        CaseSuggestion s =
                parser.parse(
                                json(
                                        "\"" + longTitle + "\"",
                                        "\"" + longDescription + "\"",
                                        "\"Övrigt\"",
                                        "true"))
                        .orElseThrow();
        assertThat(s.title()).hasSizeLessThanOrEqualTo(SuggestionParser.MAX_TITLE).endsWith("…");
        assertThat(s.description())
                .hasSizeLessThanOrEqualTo(SuggestionParser.MAX_DESCRIPTION)
                .endsWith("…");
        assertThat(s.title()).doesNotContain("  ");
    }

    @Test
    void whitespaceIsNormalised() {
        CaseSuggestion s =
                parser.parse(
                                json(
                                        "\"  Trasig \\n  skylt \"",
                                        "\"Skylten\\t är  böjd. \"",
                                        "\"Övrigt\"",
                                        "true"))
                        .orElseThrow();
        assertThat(s.title()).isEqualTo("Trasig skylt");
        assertThat(s.description()).isEqualTo("Skylten är böjd.");
    }

    @Test
    void licencePlatesAreRedactedInTitleAndDescription() {
        CaseSuggestion s =
                parser.parse(
                                json(
                                        "\"Bil ABC 123 står på gräset\"",
                                        "\"Bilen med nummer xyz12a har kört in i staketet.\"",
                                        "\"Övrigt\"",
                                        "true"))
                        .orElseThrow();
        assertThat(s.title()).isEqualTo("Bil [registreringsnummer] står på gräset");
        assertThat(s.description())
                .contains("[registreringsnummer]")
                .doesNotContainIgnoringCase("xyz12a");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                "   ",
                "Det här är ingen JSON",
                "[]",
                "[{\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true}]",
                "{\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\"}",
                "{\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true}",
                "{\"title\":\"t\",\"category\":\"Övrigt\",\"isIssue\":true}",
                "{\"title\":\"   \",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true}",
                "{\"title\":5,\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true}",
                "{\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":\"yes\"}",
                "{\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true} trailing",
                "{\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true,}",
                "Svar: {\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true}",
                "{\"title\":\"t\",\"description\":\"d\",\"category\":\"Övrigt\",\"isIssue\":true",
            })
    void malformedAnswersGiveAnEmptyResult(String answer) {
        assertThat(parser.parse(answer)).isEmpty();
    }

    @Test
    void nullAndHugeAnswersGiveAnEmptyResult() {
        assertThat(parser.parse(null)).isEmpty();
        String huge =
                "{\"title\":\"t\",\"description\":\""
                        + "x".repeat(100_000)
                        + "\",\"category\":\"Övrigt\",\"isIssue\":true}";
        assertThat(parser.parse(huge)).isEmpty();
    }

    @Test
    void neverThrowsOnArbitraryInput() {
        Random random = new Random(7);
        String alphabet = "{}[]\":,truefalsnul0123456789 \\\n`jsonÅÄÖ";
        for (int i = 0; i < 2_000; i++) {
            StringBuilder s = new StringBuilder();
            for (int j = random.nextInt(80); j > 0; j--) {
                s.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            assertThatCode(() -> parser.parse(s.toString())).doesNotThrowAnyException();
        }
    }
}
