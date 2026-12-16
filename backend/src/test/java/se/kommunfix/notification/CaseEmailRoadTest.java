package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The road in the email (docs/api-road-owners.md): Trafikverket and the municipality get the road
 * owner and road number; on a private road the municipality is told that it is privately
 * maintained. Without a road the email is unchanged (CaseEmailTest).
 */
class CaseEmailRoadTest {

    private static final UUID CASE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static String body(
            String recipient, String recipientName, String owner, String number) {
        CaseMessage message =
                new CaseMessage(
                        CASE_ID,
                        recipient,
                        "Göteborg",
                        "Potthål",
                        "Gator och vägar",
                        "Ett djupt hål i körbanan.",
                        57.71681,
                        11.99719,
                        UUID.fromString("00000000-0000-4000-8000-000000000001"),
                        Instant.parse("2026-12-06T10:15:30Z"),
                        null,
                        recipientName,
                        owner,
                        number);
        return CaseEmail.of(message, "kommunfix.example").body();
    }

    @Test
    void trafikverketGetsTheRoadNumberAndTheOwner() {
        String body = body("trafikverket@kommunfix.example", "Trafikverket", "STATE", "E20");

        assertThat(body)
                .contains("Mottagare: Trafikverket")
                .contains("Kommun: Göteborg")
                .contains("Väg: E20")
                .contains("Väghållare: statlig (Trafikverket)")
                .doesNotContain("enskild");
    }

    @Test
    void aMunicipalRoadNamesTheOwnerAndTheNumber() {
        String body = body("kommun-1480@kommunfix.example", "Göteborg", "MUNICIPAL", "574");

        assertThat(body)
                .contains("Väg: 574")
                .contains("Väghållare: kommunal")
                .doesNotContain("Mottagare:");
    }

    @Test
    void aPrivateRoadHasANoteForTheMunicipality() {
        String body = body("kommun-1480@kommunfix.example", "Göteborg", "PRIVATE", null);

        assertThat(body)
                .contains("Väghållare: enskild")
                .contains(
                        "Obs! Vägen sköts av en enskild väghållare (till exempel en vägförening),"
                                + " inte av kommunen.")
                .doesNotContain("Väg: ");
    }

    @Test
    void aRoadWithAnUnknownOwnerShowsTheNumberOnly() {
        String body = body("kommun-1480@kommunfix.example", "Göteborg", null, "40");

        assertThat(body).contains("Väg: 40").doesNotContain("Väghållare:");
    }

    @Test
    void withoutARoadThereAreNoRoadLines() {
        String body = body("kommun-1480@kommunfix.example", "Göteborg", null, null);

        assertThat(body)
                .doesNotContain("Väg: ")
                .doesNotContain("Väghållare:")
                .doesNotContain("Obs!");
    }

    @Test
    void trafikverketsTestAddressPassesTheRecipientGuard() {
        assertThat(RecipientGuard.requireTestAddress("trafikverket@kommunfix.example"))
                .isEqualTo("trafikverket@kommunfix.example");
    }
}
