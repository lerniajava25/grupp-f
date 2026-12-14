package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What the municipality reads: subject, plain-text body, Message-ID and attachment name. */
class CaseEmailTest {

    private static final UUID CASE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static CaseMessage message(String title) {
        return new CaseMessage(
                CASE_ID,
                "kommun-1480@kommunfix.example",
                "Göteborg",
                title,
                "Gatubelysning",
                "Lyktan utanför Storgatan 1 lyser inte.\nDen har varit släckt i en vecka.",
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"),
                Instant.parse("2026-12-06T10:15:30Z"));
    }

    private static CaseEmail email(String title) {
        return CaseEmail.of(message(title), "kommunfix.example");
    }

    @Test
    void theSubjectNamesTheCase() {
        assertThat(email("Trasig gatlykta").subject())
                .isEqualTo("KommunFix-ärende: Trasig gatlykta");
    }

    @Test
    void lineBreaksAndControlCharactersInTheTitleNeverReachTheSubjectHeader() {
        assertThat(email("Trasig\r\nBcc: x@gmail.com\tlykta").subject())
                .isEqualTo("KommunFix-ärende: Trasig Bcc: x@gmail.com lykta");
    }

    @Test
    void theBodyHasEverythingTheMunicipalityNeeds() {
        String body = email("Trasig gatlykta").body();

        assertThat(body)
                .contains("Rubrik: Trasig gatlykta")
                .contains("Kategori: Gatubelysning")
                .contains("Kommun: Göteborg")
                .contains(
                        "Lyktan utanför Storgatan 1 lyser inte.\nDen har varit släckt i en vecka.")
                .contains("Position: 57.706600, 11.966800")
                .contains(
                        "https://www.openstreetmap.org/?mlat=57.706600&mlon=11.966800"
                                + "#map=18/57.706600/11.966800")
                .contains("Rapporterat: 2026-12-06 11:15 (svensk tid)")
                .contains("Ärende-id: " + CASE_ID)
                .contains("Bilden från rapporten är bifogad");
    }

    @Test
    void coordinatesAlwaysUseADecimalPointWhateverTheDefaultLocale() {
        java.util.Locale before = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.forLanguageTag("sv-SE"));
            assertThat(email("Trasig gatlykta").body())
                    .contains("Position: 57.706600, 11.966800")
                    .doesNotContain("57,706600");
        } finally {
            java.util.Locale.setDefault(before);
        }
    }

    @Test
    void summerTimeIsShownAsSwedishTime() {
        CaseMessage summer =
                new CaseMessage(
                        CASE_ID,
                        "kommun-1480@kommunfix.example",
                        "Göteborg",
                        "Trasig gatlykta",
                        "Gatubelysning",
                        "Text",
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        Instant.parse("2026-07-01T10:00:00Z"));

        assertThat(CaseEmail.of(summer, "kommunfix.example").body())
                .contains("Rapporterat: 2026-07-01 12:00 (svensk tid)");
    }

    @Test
    void theMessageIdIsMadeFromTheCaseIdSoEveryRetryHasTheSameOne() {
        assertThat(email("Trasig gatlykta").messageId())
                .isEqualTo("<case-11111111-1111-4111-8111-111111111111@kommunfix.example>")
                .isEqualTo(email("Annan rubrik").messageId());
    }

    @Test
    void theAttachmentIsNamedAfterTheCase() {
        assertThat(email("Trasig gatlykta").attachmentName())
                .isEqualTo("arende-11111111-1111-4111-8111-111111111111.jpg");
    }
}
