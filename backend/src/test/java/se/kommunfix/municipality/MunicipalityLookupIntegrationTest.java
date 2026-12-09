package se.kommunfix.municipality;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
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
import tools.jackson.databind.JsonNode;

/**
 * POST /api/municipalities/lookup over real HTTP, through the whole application and the real
 * PostGIS test database, which holds the real municipalities of migration V5. To control its own
 * borders, this test adds one test-only municipality ({@link TestMunicipalities}) far from them and
 * removes it afterwards.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class MunicipalityLookupIntegrationTest {

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void addTestMunicipality() {
        jdbc.update(TestMunicipalities.insertBox("9921", "Testby", -1000, 1000));
    }

    @AfterEach
    void removeTestMunicipality() {
        jdbc.update("delete from municipalities where code = '9921'");
    }

    private EntityExchangeResult<JsonNode> lookup(double latitude, double longitude) {
        return http.post()
                .uri("/api/municipalities/lookup")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"latitude\": %s, \"longitude\": %s}".formatted(latitude, longitude))
                .exchange()
                .returnResult(JsonNode.class);
    }

    @Test
    void aPointInsideAMunicipalityGivesItsCodeAndName() {
        EntityExchangeResult<JsonNode> result =
                lookup(TestMunicipalities.LATITUDE, TestMunicipalities.LONGITUDE);

        assertThat(result.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(result.getResponseBody().get("code").asString()).isEqualTo("9921");
        assertThat(result.getResponseBody().get("name").asString()).isEqualTo("Testby");
        assertThat(result.getResponseBody().has("contactEmail")).isFalse();
    }

    @Test
    void aPointInNoMunicipalityIs404() {
        EntityExchangeResult<JsonNode> result =
                lookup(TestMunicipalities.SEA_LATITUDE, TestMunicipalities.LONGITUDE);

        assertThat(result.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(result.getResponseHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(result.getResponseBody().get("title").asString())
                .isEqualTo("Ingen kommun på platsen");
    }

    /** PostGIS cannot convert 0° N 105° E to SWEREF 99 TM: this must be 404, never 500. */
    @Test
    void aValidPointFarFromSwedenIs404NotAServerError() {
        assertThat(lookup(0, 105).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(lookup(-90, 180).getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
