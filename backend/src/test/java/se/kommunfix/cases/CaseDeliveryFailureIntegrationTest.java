package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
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
 * Failed deliveries over real HTTP and the real PostGIS test database. The real simulated recipient
 * is switched to fail every delivery ({@code fail-deliveries=true}), the same switch a developer
 * uses to try this by hand.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "kommunfix.notification.simulated.fail-deliveries=true")
@AutoConfigureRestTestClient
class CaseDeliveryFailureIntegrationTest {

    @Autowired private RestTestClient http;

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
                                 "imageKey": "00000000-0000-4000-8000-000000000002"}
                                """)
                        .exchange()
                        .returnResult(JsonNode.class);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        return "/api/cases/" + created.getResponseBody().get("id").asString();
    }

    private String statusAfter(EntityExchangeResult<JsonNode> result) {
        assertThat(result.getStatus()).isEqualTo(HttpStatus.OK);
        return result.getResponseBody().get("status").asString();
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
    void aFailedSubmitIs200WithStatusDeliveryFailed() {
        String caseUrl = createCase();

        assertThat(statusAfter(post(caseUrl + "/submit"))).isEqualTo("DELIVERY_FAILED");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED", "DELIVERY_FAILED");
    }

    @Test
    void afterThreeFailedAttemptsTheNextRetryIs409AndTheCaseStaysFailed() {
        String caseUrl = createCase();
        assertThat(statusAfter(post(caseUrl + "/submit"))).isEqualTo("DELIVERY_FAILED");
        assertThat(statusAfter(post(caseUrl + "/retry"))).isEqualTo("DELIVERY_FAILED");
        assertThat(statusAfter(post(caseUrl + "/retry"))).isEqualTo("DELIVERY_FAILED");

        EntityExchangeResult<JsonNode> fourth = post(caseUrl + "/retry");

        assertThat(fourth.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(fourth.getResponseBody().get("title").asString())
                .isEqualTo("Inga fler leveransförsök");
        assertThat(fourth.getResponseBody().get("maxAttempts").asInt()).isEqualTo(3);
        assertThat(historyOf(caseUrl))
                .containsExactly(
                        "DRAFT",
                        "SUBMITTED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED",
                        "DELIVERY_FAILED");
        assertThat(
                        http.get()
                                .uri(caseUrl)
                                .exchange()
                                .returnResult(JsonNode.class)
                                .getResponseBody()
                                .get("status")
                                .asString())
                .isEqualTo("DELIVERY_FAILED");
    }
}
