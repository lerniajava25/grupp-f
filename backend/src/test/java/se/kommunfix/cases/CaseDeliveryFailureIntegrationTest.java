package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * Failed deliveries over real HTTP and the real PostGIS test database. The real simulated recipient
 * is switched to fail every delivery ({@code fail-deliveries=true}), the same switch a developer
 * uses to try this by hand. The pauses are zero, so every retry is due at once; the scheduled job
 * is off in tests and the test runs the delivery itself. The batch is large because the shared test
 * database may hold other due cases.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "kommunfix.notification.simulated.fail-deliveries=true",
            "kommunfix.delivery.pauses=0s,0s,0s,0s",
            "kommunfix.delivery.batch-size=10000"
        })
@AutoConfigureRestTestClient
@ExtendWith(OutputCaptureExtension.class)
class CaseDeliveryFailureIntegrationTest {

    @Autowired private RestTestClient http;
    @Autowired private CaseDeliveryService delivery;
    @Autowired private JdbcTemplate jdbc;

    /**
     * The reporter's address counts as verified, as for a logged-in user. The code flow itself is
     * tested in CaseVerificationIntegrationTest; this class tests delivery failures.
     */
    private void reporterVerified(String id) {
        jdbc.update(
                "update cases set reporter_verified_at = now() where id = ?",
                java.util.UUID.fromString(id));
    }

    private EntityExchangeResult<JsonNode> post(String path) {
        return http.post().uri(path).exchange().returnResult(JsonNode.class);
    }

    private String createCase() {
        EntityExchangeResult<JsonNode> created =
                http.post()
                        .uri("/api/cases")
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(
                                """
                                {"title": "Klotter", "category": "Klotter och skadegörelse",
                                 "description": "Klotter på muren.", "latitude": 59.3293,
                                 "longitude": 18.0686,
                                 "imageKey": "00000000-0000-4000-8000-000000000002",
                                 "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                              "email": "anna.andersson@example.se"}}
                                """)
                        .exchange()
                        .returnResult(JsonNode.class);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        String id = created.getResponseBody().get("id").asString();
        reporterVerified(id);
        return "/api/cases/" + id;
    }

    private String submit() {
        String caseUrl = createCase();
        EntityExchangeResult<JsonNode> submitted = post(caseUrl + "/submit");
        assertThat(submitted.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(submitted.getResponseBody().get("status").asString()).isEqualTo("SUBMITTED");
        return caseUrl;
    }

    private String statusOf(String caseUrl) {
        return http.get()
                .uri(caseUrl)
                .exchange()
                .returnResult(JsonNode.class)
                .getResponseBody()
                .get("status")
                .asString();
    }

    private List<String> historyOf(String caseUrl) {
        JsonNode events =
                http.get()
                        .uri(caseUrl + "/events")
                        .exchange()
                        .returnResult(JsonNode.class)
                        .getResponseBody();
        List<String> statuses = new ArrayList<>();
        events.forEach(event -> statuses.add(event.get("status").asString()));
        return statuses;
    }

    @Test
    void aFailedAttemptKeepsTheCaseAndBooksAnAutomaticRetry() {
        String caseUrl = submit();

        delivery.deliverDueCases();

        assertThat(statusOf(caseUrl)).isEqualTo("DELIVERY_FAILED");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED", "DELIVERY_FAILED");
    }

    @Test
    void afterFiveFailedAttemptsTheCaseNeedsAttentionWithOneErrorLine(CapturedOutput output) {
        String caseUrl = submit();
        String id = caseUrl.substring(caseUrl.lastIndexOf('/') + 1);

        for (int run = 0; run < 1000 && delivery.deliverDueCases() > 0; run++) {
            // every attempt fails; the pauses are zero, so the next one is due at once
        }

        assertThat(statusOf(caseUrl)).isEqualTo("NEEDS_ATTENTION");
        assertThat(historyOf(caseUrl))
                .containsExactly(
                        "DRAFT",
                        "SUBMITTED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED",
                        "NEEDS_ATTENTION");
        List<String> errorLinesOfThisCase =
                output.getAll()
                        .lines()
                        .filter(line -> line.contains(" ERROR ") && line.contains(id))
                        .toList();
        assertThat(errorLinesOfThisCase).hasSize(1);
        assertThat(output).doesNotContain("Klotter på muren");

        EntityExchangeResult<JsonNode> again = post(caseUrl + "/submit");
        assertThat(again.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getResponseBody().get("currentStatus").asString())
                .isEqualTo("NEEDS_ATTENTION");
    }
}
