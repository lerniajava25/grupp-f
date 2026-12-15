package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The "Anmälare" section of the municipality's email: who reported the case. */
class CaseEmailReporterTest {

    private static final UUID CASE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static CaseMessage message(CaseReporter reporter) {
        return new CaseMessage(
                CASE_ID,
                "kommun-1480@kommunfix.example",
                "Göteborg",
                "Trasig gatlykta",
                "Gatubelysning",
                "Lyktan lyser inte.",
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"),
                Instant.parse("2026-12-06T10:15:30Z"),
                reporter);
    }

    private static String body(CaseReporter reporter) {
        return CaseEmail.of(message(reporter), "kommunfix.example").body();
    }

    @Test
    void theReporterIsListedWithEveryDetail() {
        assertThat(
                        body(
                                new CaseReporter(
                                        "Anna",
                                        "Andersson",
                                        "anna.andersson@example.se",
                                        "070-123 45 67",
                                        "Storgatan 1, 411 01 Göteborg")))
                .contains(
                        String.join(
                                "\n",
                                "",
                                "Anmälare:",
                                "Namn: Anna Andersson",
                                "E-post: anna.andersson@example.se (bekräftad)",
                                "Telefon: 070-123 45 67",
                                "Adress: Storgatan 1, 411 01 Göteborg",
                                ""));
    }

    @Test
    void missingPhoneAndAddressAreLeftOut() {
        String body = body(new CaseReporter("Anna", "Andersson", "anna@example.se", null, null));

        assertThat(body)
                .contains("Namn: Anna Andersson\nE-post: anna@example.se (bekräftad)\n")
                .doesNotContain("Telefon:")
                .doesNotContain("Adress:");
    }

    @Test
    void theSectionComesAfterThePositionAndBeforeTheTime() {
        String body = body(new CaseReporter("Anna", "Andersson", "anna@example.se", null, null));

        assertThat(body.indexOf("Karta:")).isLessThan(body.indexOf("Anmälare:"));
        assertThat(body.indexOf("Anmälare:")).isLessThan(body.indexOf("Rapporterat:"));
    }

    @Test
    void aCaseFromBeforeReportersHasNoSection() {
        assertThat(body(null)).doesNotContain("Anmälare");
    }

    @Test
    void theMessageAndTheReporterNeverShowTheDetailsInText() {
        CaseReporter reporter =
                new CaseReporter(
                        "Anna", "Andersson", "anna@example.se", "070-123 45 67", "Storgatan 1");

        assertThat(reporter.toString())
                .doesNotContain("Anna")
                .doesNotContain("anna@")
                .doesNotContain("070")
                .doesNotContain("Storgatan");
        assertThat(message(reporter).toString()).isEqualTo("CaseMessage[caseId=" + CASE_ID + "]");
    }
}
