package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestAccounts;
import se.kommunfix.TestBrowser;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityService;
import tools.jackson.databind.JsonNode;

/**
 * The staff list of cases that need attention and "send again", over real HTTP (docs/api-cases.md).
 * STAFF only: anonymous callers get 401, citizens 403. The shared test database may hold other
 * cases: the tests look only at their own. Same test configuration as CaseSubmissionIntegrationTest
 * (shared context).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class StaffCaseApiIntegrationTest {

    private static final String LIST = "/api/staff/cases/needs-attention";

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;
    @Autowired private CaseRepository repository;
    @Autowired private MunicipalityService municipalities;
    @Autowired private CaseDeliveryService delivery;

    private TestBrowser staff() {
        return TestAccounts.staff(http, jdbc, encoder);
    }

    private TestBrowser citizen() {
        return TestAccounts.citizen(http);
    }

    /** A case the delivery gave up on, as the delivery job leaves it. */
    private UUID needingAttention(boolean withMunicipality) {
        Case reported =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan vid gångvägen lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        withMunicipality
                                ? municipalities.findAt(57.7066, 11.9668).orElseThrow()
                                : null);
        reported.protectWithKeyHash(CaseKey.hash(CaseKey.generate()));
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        for (int i = 0; i < 5; i++) {
            reported.startAttempt(Instant.now());
        }
        reported.changeStatusTo(CaseStatus.NEEDS_ATTENTION);
        return repository.save(reported).getId();
    }

    private static JsonNode entry(JsonNode list, UUID id) {
        for (JsonNode entry : list) {
            if (entry.get("id").asString().equals(id.toString())) {
                return entry;
            }
        }
        return null;
    }

    private static List<String> ids(JsonNode list) {
        List<String> ids = new ArrayList<>();
        list.forEach(entry -> ids.add(entry.get("id").asString()));
        return ids;
    }

    private String statusInDatabase(UUID id) {
        return jdbc.queryForObject("select status from cases where id = ?", String.class, id);
    }

    @Test
    void staffSeeTheCasesThatNeedAttentionOldestFirstWithMinimumData() {
        UUID older = needingAttention(true);
        UUID newer = needingAttention(false);
        jdbc.update(
                "update cases set created_at = created_at - interval '1 hour' where id = ?", older);

        EntityExchangeResult<JsonNode> list = staff().get(LIST);

        assertThat(list.getStatus()).isEqualTo(HttpStatus.OK);
        List<String> ids = ids(list.getResponseBody());
        assertThat(ids.indexOf(older.toString())).isGreaterThanOrEqualTo(0);
        assertThat(ids.indexOf(older.toString())).isLessThan(ids.indexOf(newer.toString()));
        JsonNode first = entry(list.getResponseBody(), older);
        assertThat(first.get("title").asString()).isEqualTo("Trasig gatlykta");
        assertThat(first.get("category").asString()).isEqualTo("Gatubelysning");
        assertThat(first.get("municipality").get("code").asString()).isEqualTo("1480");
        assertThat(first.get("attemptsStarted").asInt()).isEqualTo(5);
        assertThat(first.get("reason").asString()).isEqualTo("DELIVERY_GAVE_UP");
        assertThat(first.has("createdAt")).isTrue();
        assertThat(first.has("lastEventAt")).isTrue();
        assertThat(first.has("description")).isFalse();
        assertThat(first.has("latitude")).isFalse();
        assertThat(first.has("imageKey")).isFalse();
        assertThat(first.get("municipality").has("contactEmail")).isFalse();
        JsonNode second = entry(list.getResponseBody(), newer);
        assertThat(second.get("municipality").isNull()).isTrue();
        assertThat(second.get("reason").asString()).isEqualTo("NO_MUNICIPALITY");
    }

    @Test
    void sendAgainSubmitsTheCaseAndTheDeliverySendsIt() {
        UUID id = needingAttention(true);
        TestBrowser staff = staff();

        EntityExchangeResult<JsonNode> resent = staff.post("/api/staff/cases/" + id + "/resend");

        assertThat(resent.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(resent.getResponseBody().get("status").asString()).isEqualTo("SUBMITTED");
        assertThat(entry(staff.get(LIST).getResponseBody(), id)).isNull();
        for (int run = 0; run < 1000 && delivery.deliverDueCases() > 0; run++) {
            // the shared test database may hold other due cases
        }
        assertThat(statusInDatabase(id)).isEqualTo("SENT");
    }

    @Test
    void aSecondSendAgainIs409AndChangesNothing() {
        UUID id = needingAttention(true);
        TestBrowser staff = staff();
        staff.post("/api/staff/cases/" + id + "/resend");

        EntityExchangeResult<JsonNode> again = staff.post("/api/staff/cases/" + id + "/resend");

        assertThat(again.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getResponseBody().get("currentStatus").asString()).isEqualTo("SUBMITTED");
    }

    @Test
    void aCaseWithoutAMunicipalityIs409NoMunicipalityAndStays() {
        UUID id = needingAttention(false);

        EntityExchangeResult<JsonNode> resent = staff().post("/api/staff/cases/" + id + "/resend");

        assertThat(resent.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(resent.getResponseBody().get("reason").asString()).isEqualTo("NO_MUNICIPALITY");
        assertThat(statusInDatabase(id)).isEqualTo("NEEDS_ATTENTION");
    }

    @Test
    void anUnknownCaseIs404() {
        assertThat(staff().post("/api/staff/cases/" + UUID.randomUUID() + "/resend").getStatus())
                .isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void anonymousCallersGet401AndCitizens403() {
        UUID id = needingAttention(true);
        TestBrowser anonymous = new TestBrowser(http).fetchCsrfToken();
        TestBrowser citizen = citizen();

        assertThat(anonymous.get(LIST).getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(anonymous.post("/api/staff/cases/" + id + "/resend").getStatus())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(citizen.get(LIST).getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(citizen.post("/api/staff/cases/" + id + "/resend").getStatus())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(statusInDatabase(id)).isEqualTo("NEEDS_ATTENTION");
    }

    @Test
    void sendAgainWithoutTheCsrfTokenIs403() {
        UUID id = needingAttention(true);

        EntityExchangeResult<JsonNode> resent =
                staff().withoutCsrfHeader().post("/api/staff/cases/" + id + "/resend");

        assertThat(resent.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(resent.getResponseBody().get("title").asString())
                .isEqualTo("Säkerhetstoken saknas");
        assertThat(statusInDatabase(id)).isEqualTo("NEEDS_ATTENTION");
    }

    @Test
    void staffDoNotOpenCasesThroughTheReporterEndpoints() {
        UUID id = needingAttention(true);

        assertThat(staff().get("/api/cases/" + id).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
