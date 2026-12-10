package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The prompt evaluation's report: title, category and whether the focus was matched. */
class PromptEvalReportTest {

    private static final Path DIR = Path.of("/tmp/prompt-eval");

    private static PromptEvalCase pothole() {
        return new PromptEvalCase(
                DIR.resolve("pothole.jpg"), List.of("potthål", "hål"), "Gator och vägar");
    }

    private static CaseSuggestion suggestion(String title, Category category) {
        return new CaseSuggestion(title, "Beskrivning.", category, true);
    }

    @Test
    void theFocusIsMatchedWhenTheTitleNamesAFocusWordIgnoringCase() {
        assertThat(
                        PromptEvalReport.focusMatched(
                                pothole(),
                                suggestion("Stort POTTHÅL i körbanan", Category.STREETS)))
                .isTrue();
        assertThat(
                        PromptEvalReport.focusMatched(
                                pothole(), suggestion("Blekta vägmarkeringar", Category.STREETS)))
                .isFalse();
    }

    @Test
    void theDescriptionAloneDoesNotCount() {
        CaseSuggestion wrongTitle =
                new CaseSuggestion(
                        "Smutsig trottoar", "Ett litet hål syns också.", Category.STREETS, true);

        assertThat(PromptEvalReport.focusMatched(pothole(), wrongTitle)).isFalse();
    }

    @Test
    void reportsOneLinePerImageAndASummary() {
        PromptEvalReport report = new PromptEvalReport();
        report.add(pothole(), Optional.of(suggestion("Potthål i gångbanan", Category.STREETS)));
        report.add(
                new PromptEvalCase(DIR.resolve("kerb.png"), List.of("spricka"), null),
                Optional.of(suggestion("Skräp vid trottoarkant", Category.LITTER)));
        report.add(
                new PromptEvalCase(DIR.resolve("dark.jpg"), List.of("hål"), null),
                Optional.empty());

        String text = report.text();

        assertThat(text.lines())
                .anySatisfy(line ->
                        assertThat(line)
                                .contains("pothole.jpg")
                                .contains("Potthål i gångbanan")
                                .contains("Gator och vägar")
                                .contains("focus: yes"))
                .anySatisfy(line ->
                        assertThat(line)
                                .contains("kerb.png")
                                .contains("Nedskräpning och avfall")
                                .contains("focus: no"))
                .anySatisfy(line ->
                        assertThat(line)
                                .contains("dark.jpg")
                                .contains("no suggestion")
                                .contains("focus: no"));
        assertThat(text).contains("Focus matched: 1 of 3");
        assertThat(report.matched()).isEqualTo(1);
        assertThat(report.total()).isEqualTo(3);
    }

    @Test
    void showsAnExpectedCategoryThatDiffers() {
        PromptEvalReport report = new PromptEvalReport();
        report.add(pothole(), Optional.of(suggestion("Potthål", Category.OTHER)));

        assertThat(report.text()).contains("expected category Gator och vägar");
    }

    @Test
    void namesImagesRelativeToTheFolder() {
        PromptEvalReport report = new PromptEvalReport(DIR);
        report.add(
                new PromptEvalCase(DIR.resolve("sub/kerb.png"), List.of("spricka"), null),
                Optional.empty());

        assertThat(report.text()).contains("sub/kerb.png").doesNotContain("/tmp/prompt-eval");
    }
}
