package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * Create → submit → history over real HTTP, through the whole application, the real PostGIS test
 * database and the real simulated recipient (which delivers successfully by default).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CaseSubmissionIntegrationTest {

    @Autowired private RestTestClient http;

    private EntityExchangeResult<JsonNode> post(String path, String json) {
        return http.post()
                .uri(path)
                .contentType(MediaType.APPLICATION_JSON)
                .body(json)
                .exchange()
                .returnResult(JsonNode.class);
    }

    private EntityExchangeResult<JsonNode> post(String path) {
        return http.post().uri(path).exchange().returnResult(JsonNode.class);
    }

    private EntityExchangeResult<JsonNode> get(String path) {
        return http.get().uri(path).exchange().returnResult(JsonNode.class);
    }

    private String createCase() {
        EntityExchangeResult<JsonNode> created =
                post(
                        "/api/cases",
                        """
                        {"title": "Trasig gatlykta", "category": "Gatubelysning",
                         "description": "Lyktan lyser inte.", "latitude": 57.7066,
                         "longitude": 11.9668,
                         "imageKey": "00000000-0000-4000-8000-000000000001"}
                        """);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        return "/api/cases/" + created.getResponseBody().get("id").asString();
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
    void submittingSendsTheCaseAndRecordsTheHistory() {
        String caseUrl = createCase();

        EntityExchangeResult<JsonNode> submitted = post(caseUrl + "/submit");

        assertThat(submitted.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(submitted.getResponseBody().get("status").asString()).isEqualTo("SENT");
        assertThat(get(caseUrl).getResponseBody().get("status").asString()).isEqualTo("SENT");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED", "SENT");
    }

    @Test
    void aSentCaseCannotBeSubmittedOrRetriedAndKeepsItsHistory() {
        String caseUrl = createCase();
        post(caseUrl + "/submit");

        EntityExchangeResult<JsonNode> again = post(caseUrl + "/submit");
        EntityExchangeResult<JsonNode> retry = post(caseUrl + "/retry");

        assertThat(again.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getResponseHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(again.getResponseBody().get("title").asString())
                .isEqualTo("Otillåten statusändring");
        assertThat(again.getResponseBody().get("currentStatus").asString()).isEqualTo("SENT");
        assertThat(retry.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED", "SENT");
    }

    @Test
    void aDraftCannotBeRetried() {
        String caseUrl = createCase();

        EntityExchangeResult<JsonNode> retry = post(caseUrl + "/retry");

        assertThat(retry.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(retry.getResponseBody().get("currentStatus").asString()).isEqualTo("DRAFT");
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
