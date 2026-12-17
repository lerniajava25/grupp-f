package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestAccounts;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityService;
import tools.jackson.databind.JsonNode;

/** The staff list carries each case's last failure as a code ("Senaste fel"), stored by V11. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StaffLastFailureApiIntegrationTest {

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private CaseRepository repository;
    @Autowired private MunicipalityService municipalities;

    private UUID needingAttention(FailureReason reason) {
        Case reported =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan vid gångvägen lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        municipalities.findAt(57.7066, 11.9668).orElseThrow());
        reported.protectWithKeyHash(CaseKey.hash(CaseKey.generate()));
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        reported.startAttempt(Instant.now());
        reported.recordFailedDelivery();
        if (reason != null) {
            reported.noteFailure(reason);
        }
        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
        return repository.save(reported).getId();
    }

    private JsonNode entry(UUID id) {
        JsonNode list =
                TestAccounts.staff(http, jdbc, encoder)
                        .get("/api/staff/cases/needs-attention")
                        .getResponseBody();
        for (JsonNode entry : list) {
            if (entry.get("id").asString().equals(id.toString())) {
                return entry;
            }
        }
        throw new AssertionError("case not in the staff list");
    }

    @Test
    void theStoredReasonIsInTheStaffList() {
        UUID id = needingAttention(FailureReason.IMAGE_MISSING);

        assertThat(
                        jdbc.queryForObject(
                                "select last_failure from cases where id = ?", String.class, id))
                .isEqualTo("IMAGE_MISSING");
        assertThat(entry(id).get("lastFailure").asString()).isEqualTo("IMAGE_MISSING");
    }

    @Test
    void aCaseFromBeforeTheReasonsHasNone() {
        UUID id = needingAttention(null);

        assertThat(entry(id).get("lastFailure").isNull()).isTrue();
    }
}
