package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestBrowser;
import tools.jackson.databind.JsonNode;

/**
 * Create → submit → background delivery → history over real HTTP, through the whole application,
 * the real PostGIS test database and the real simulated recipient (which delivers successfully by
 * default). The scheduled job is off in tests; the test runs the delivery itself.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CaseSubmissionIntegrationTest {

    @Autowired private RestTestClient http;
    @Autowired private CaseDeliveryService delivery;
    @Autowired private JdbcTemplate jdbc;

    /**
     * The reporter's address counts as verified, as for a logged-in user. The code flow itself is
     * tested in CaseVerificationIntegrationTest; this class tests submit and delivery.
     */
    private void reporterVerified(String id) {
        jdbc.update(
                "update cases set reporter_verified_at = now() where id = ?", UUID.fromString(id));
    }

    /**
     * One browser per test: keeps the case-key cookie of the cases it creates, as a real browser
     * does (docs/security.md §4).
     */
    private TestBrowser browser;

    @BeforeEach
    void newBrowser() {
        browser = new TestBrowser(http);
    }

    /** Runs the delivery until nothing is due (the shared test database may hold other cases). */
    private void deliverEverythingDue() {
        for (int run = 0; run < 1000 && delivery.deliverDueCases() > 0; run++) {
            // keep going
        }
    }

    private String statusOf(String caseUrl) {
        return get(caseUrl).getResponseBody().get("status").asString();
    }

    private EntityExchangeResult<JsonNode> post(String path, String json) {
        return browser.post(path, json);
    }

    private EntityExchangeResult<JsonNode> post(String path) {
        return browser.post(path);
    }

    private EntityExchangeResult<JsonNode> get(String path) {
        return browser.get(path);
    }

    private String createCase() {
        EntityExchangeResult<JsonNode> created =
                post(
                        "/api/cases",
                        """
                        {"title": "Trasig gatlykta", "category": "Gatubelysning",
                         "description": "Lyktan lyser inte.", "latitude": 57.7066,
                         "longitude": 11.9668,
                         "imageKey": "00000000-0000-4000-8000-000000000001",
                         "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                      "email": "anna.andersson@example.se"}}
                        """);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        String id = created.getResponseBody().get("id").asString();
        reporterVerified(id);
        return "/api/cases/" + id;
    }

    private List<String> historyOf(String caseUrl) {
        EntityExchangeResult<JsonNode> events = get(caseUrl + "/events");
        assertThat(events.getStatus()).isEqualTo(HttpStatus.OK);
        List<String> statuses = new ArrayList<>();
        events.getResponseBody().forEach(event -> statuses.add(event.get("status").asString()));
        return statuses;
    }

    @Test
    void aNewCaseHasADraftEvent() {
        String caseUrl = createCase();

        assertThat(historyOf(caseUrl)).containsExactly("DRAFT");
    }

    @Test
    void submitAnswersReceivedAndTheBackgroundDeliverySendsTheCase() {
        String caseUrl = createCase();

        EntityExchangeResult<JsonNode> submitted = post(caseUrl + "/submit");

        assertThat(submitted.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(submitted.getResponseBody().get("status").asString()).isEqualTo("SUBMITTED");
        assertThat(statusOf(caseUrl)).isEqualTo("SUBMITTED");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED");

        deliverEverythingDue();

        assertThat(statusOf(caseUrl)).isEqualTo("SENT");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED", "SENT");
    }

    @Test
    void submittingAgainBeforeDeliveryIs409AndChangesNothing() {
        String caseUrl = createCase();
        post(caseUrl + "/submit");

        EntityExchangeResult<JsonNode> again = post(caseUrl + "/submit");

        assertThat(again.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getResponseBody().get("currentStatus").asString()).isEqualTo("SUBMITTED");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED");
    }

    @Test
    void aSentCaseCannotBeSubmittedAgainAndKeepsItsHistory() {
        String caseUrl = createCase();
        post(caseUrl + "/submit");
        deliverEverythingDue();

        EntityExchangeResult<JsonNode> again = post(caseUrl + "/submit");

        assertThat(again.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getResponseHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(again.getResponseBody().get("title").asString())
                .isEqualTo("Otillåten statusändring");
        assertThat(again.getResponseBody().get("currentStatus").asString()).isEqualTo("SENT");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED", "SENT");
    }

    @Test
    void thereIsNoRetryEndpointAnyMore() {
        String caseUrl = createCase();

        assertThat(post(caseUrl + "/retry").getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT");
    }

    @Test
    void anUnknownCaseIs404ForEveryNewEndpoint() {
        String unknown = "/api/cases/" + UUID.randomUUID();

        assertThat(post(unknown + "/submit").getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(post(unknown + "/retry").getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(get(unknown + "/events").getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
