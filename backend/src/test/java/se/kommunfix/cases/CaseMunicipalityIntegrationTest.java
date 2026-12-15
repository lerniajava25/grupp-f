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
 * A new case gets the municipality at its position from the real borders (migration V5), over real
 * HTTP. A position outside every municipality is refused, naming latitude and longitude. The
 * municipality's contact address is never in the answer.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CaseMunicipalityIntegrationTest {

    private static final String IMAGE_KEY = "00000000-0000-4000-8000-000000000001";

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;

    private EntityExchangeResult<JsonNode> post(String category, double lat, double lon) {
        return http.post()
                .uri("/api/cases")
                .contentType(MediaType.APPLICATION_JSON)
                .body(
                        """
                        {"title": "Trasig brygga", "category": "%s",
                         "description": "Plankorna är lösa.", "latitude": %s,
                         "longitude": %s, "imageKey": "%s",
                         "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                      "email": "anna.andersson@example.se"}}
                        """
                                .formatted(category, lat, lon, IMAGE_KEY))
                .exchange()
                .returnResult(JsonNode.class);
    }

    private int casesWithTitle() {
        return jdbc.queryForObject(
                "select count(*) from cases where title = 'Trasig brygga'", Integer.class);
    }

    @Test
    void aNewCaseGetsTheMunicipalityAtItsPosition() {
        EntityExchangeResult<JsonNode> created = post("Övrigt", 57.7066, 11.9668);

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        JsonNode municipality = created.getResponseBody().get("municipality");
        assertThat(municipality.get("code").asString()).isEqualTo("1480");
        assertThat(municipality.get("name").asString()).isEqualTo("Göteborg");
        assertThat(created.getResponseBody().toString()).doesNotContain("kommunfix.example");

        UUID id = UUID.fromString(created.getResponseBody().get("id").asString());
        assertThat(
                        jdbc.queryForObject(
                                "select municipality_code from cases where id = ?",
                                String.class,
                                id))
                .isEqualTo("1480");
    }

    @Test
    void aPositionInTheTerritorialSeaGetsTheCoastalMunicipality() {
        EntityExchangeResult<JsonNode> created = post("Övrigt", 57.1000, 12.1000);

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getResponseBody().get("municipality").get("code").asString())
                .isEqualTo("1383");
    }

    @Test
    void aPositionInNoMunicipalityIs400NamingLatitudeAndLongitudeAndNothingIsStored() {
        int before = casesWithTitle();

        EntityExchangeResult<JsonNode> response = post("Övrigt", 57.1000, 11.5800);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody().get("title").asString()).isEqualTo("Ogiltigt ärende");
        assertThat(response.getResponseBody().get("fields").toString())
                .isEqualTo("[\"latitude\",\"longitude\"]");
        assertThat(casesWithTitle()).isEqualTo(before);
    }

    @Test
    void aPositionFarFromSwedenIs400NotAServerError() {
        EntityExchangeResult<JsonNode> response = post("Övrigt", 0, 105);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody().get("fields").toString())
                .isEqualTo("[\"latitude\",\"longitude\"]");
    }

    @Test
    void anUnknownCategoryAndAPositionInNoMunicipalityAreReportedTogether() {
        EntityExchangeResult<JsonNode> response = post("Rymdskrot", 57.1000, 11.5800);

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody().get("fields").toString())
                .isEqualTo("[\"category\",\"latitude\",\"longitude\"]");
    }
}
