package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import se.kommunfix.ai.Category;

/** The reporter on a {@link Case}, and when its email address counts as verified. */
class CaseReporterTest {

    static final Reporter ANNA =
            new Reporter(
                    "Anna",
                    "Andersson",
                    "anna.andersson@example.se",
                    "070-123 45 67",
                    "Storgatan 1, 411 01 Göteborg");

    static Case draftBy(Reporter reporter) {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.randomUUID(),
                null,
                reporter);
    }

    @Test
    void aNewCaseKeepsItsReporterUnverified() {
        Case reported = draftBy(ANNA);

        assertThat(reported.getReporter()).isSameAs(ANNA);
        assertThat(reported.isReporterVerified()).isFalse();
        assertThat(reported.getReporterVerifiedAt()).isNull();
    }

    @Test
    void markingTheReporterVerifiedRecordsWhen() {
        Case reported = draftBy(ANNA);

        reported.markReporterVerified();

        assertThat(reported.isReporterVerified()).isTrue();
        assertThat(reported.getReporterVerifiedAt()).isNotNull();
    }

    @Test
    void aCaseWithoutAReporterCanNeverBeVerified() {
        Case reported = draftBy(null);

        assertThatThrownBy(reported::markReporterVerified)
                .isInstanceOf(MissingReporterException.class);
        assertThat(reported.isReporterVerified()).isFalse();
    }

    @Test
    void theReporterNeverShowsItsDetailsInText() {
        assertThat(ANNA.toString())
                .doesNotContain("Anna")
                .doesNotContain("anna.andersson")
                .doesNotContain("070")
                .doesNotContain("Storgatan");
        assertThat(
                        new ReporterRequest(
                                        "Anna",
                                        "Andersson",
                                        "anna.andersson@example.se",
                                        "070-123 45 67",
                                        "Storgatan 1")
                                .toString())
                .doesNotContain("Anna")
                .doesNotContain("anna.andersson")
                .doesNotContain("070")
                .doesNotContain("Storgatan");
    }
}
