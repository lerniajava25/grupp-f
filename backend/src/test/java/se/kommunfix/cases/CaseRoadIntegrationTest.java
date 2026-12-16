package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import tools.jackson.databind.JsonNode;

/**
 * Road cases over real HTTP with the real data of V5 and V8: on E20 in Göteborg a pothole goes to
 * Trafikverket, a park case at the same place to Göteborg; the recipient is the same before and
 * after the case is created, and stored on the case.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CaseRoadIntegrationTest {

    // The middle of a segment of E20 in Göteborg (scripts/road-owners/check-known-points.sql).
    private static final double LATITUDE = 57.71681;
    private static final double LONGITUDE = 11.99719;

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;

    private EntityExchangeResult<JsonNode> create(String category) {
        return http.post()
                .uri("/api/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"title": "Potthål", "category": "%s",
                         "description": "Ett djupt hål i körbanan.", "latitude": %s,
                         "longitude": %s, "imageKey": "00000000-0000-4000-8000-000000000001",
                         "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                      "email": "anna.andersson@example.se"}}
                        """
                                .formatted(category, LATITUDE, LONGITUDE))
                .exchange()
                .returnResult(JsonNode.class);
    }

    private JsonNode lookup(String category) {
        return http.post()
                .uri("/api/recipients/lookup")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        "{\"latitude\": %s, \"longitude\": %s, \"category\": \"%s\"}"
                                .formatted(LATITUDE, LONGITUDE, category))
                .exchange()
                .returnResult(JsonNode.class)
                .getResponseBody();
    }

    @Test
    void aRoadCaseOnAStateRoadGoesToTrafikverket() {
        assertThat(lookup("Gator och vägar").get("name").asString()).isEqualTo("Trafikverket");

        EntityExchangeResult<JsonNode> created = create("Gator och vägar");

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        JsonNode recipient = created.getResponseBody().get("recipient");
        assertThat(recipient.get("name").asString()).isEqualTo("Trafikverket");
        assertThat(recipient.get("roadOwner").asString()).isEqualTo("STATE");
        assertThat(recipient.get("roadNumber").asString()).isEqualTo("E20");
        assertThat(created.getResponseBody().get("municipality").get("name").asString())
                .isEqualTo("Göteborg");
        assertThat(created.getResponseBody().toString()).doesNotContain("kommunfix.example");

        UUID id = UUID.fromString(created.getResponseBody().get("id").asString());
        assertThat(
                        jdbc.queryForObject(
                                "select road_owner || ' ' || road_number from cases where id = ?",
                                String.class,
                                id))
                .isEqualTo("STATE E20");
        JsonNode read =
                http.get()
                        .uri("/api/cases/" + id)
                        .exchange()
                        .returnResult(JsonNode.class)
                        .getResponseBody();
        assertThat(read.get("recipient")).isEqualTo(recipient);
    }

    @Test
    void anotherCategoryAtTheSamePlaceGoesToTheMunicipality() {
        assertThat(lookup("Parker och grönområden").get("name").asString()).isEqualTo("Göteborg");

        JsonNode recipient = create("Parker och grönområden").getResponseBody().get("recipient");

        assertThat(recipient.get("name").asString()).isEqualTo("Göteborg");
        assertThat(recipient.get("roadOwner").isNull()).isTrue();
    }
}
