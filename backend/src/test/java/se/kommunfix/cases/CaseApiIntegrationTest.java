package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import tools.jackson.databind.JsonNode;

/**
 * POST then GET over real HTTP through the whole application and the real PostGIS test database
 * (shared by all tests: never assume the table is empty).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
class CaseApiIntegrationTest {

    private static final String IMAGE_KEY = "00000000-0000-4000-8000-000000000001";

    @Autowired private TestRestTemplate http;

    private ResponseEntity<JsonNode> post(String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return http.postForEntity("/api/cases", new HttpEntity<>(json, headers), JsonNode.class);
    }

    @Test
    void aCreatedCaseCanBeReadBackFromItsLocation() {
        Instant before = Instant.now();

        ResponseEntity<JsonNode> created =
                post(
                        """
                        {"title": "Trasig gatlykta",
                         "category": "Gatubelysning",
                         "description": "Lyktan vid gångvägen lyser inte.",
                         "latitude": 57.7066,
                         "longitude": 11.9668,
                         "imageKey": "%s"}
                        """
                                .formatted(IMAGE_KEY));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = created.getBody();
        UUID id = UUID.fromString(body.get("id").asText());
        URI location = created.getHeaders().getLocation();
        assertThat(location).isEqualTo(URI.create("/api/cases/" + id));
        assertThat(body.get("status").asText()).isEqualTo("DRAFT");
        assertThat(Instant.parse(body.get("createdAt").asText()))
                .isBetween(before.minusMillis(1), Instant.now());

        ResponseEntity<JsonNode> read = http.getForEntity(location, JsonNode.class);

        assertThat(read.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(read.getBody()).isEqualTo(body);
        assertThat(read.getBody().get("title").asText()).isEqualTo("Trasig gatlykta");
        assertThat(read.getBody().get("category").asText()).isEqualTo("Gatubelysning");
        assertThat(read.getBody().get("latitude").asDouble()).isEqualTo(57.7066);
        assertThat(read.getBody().get("longitude").asDouble()).isEqualTo(11.9668);
        assertThat(read.getBody().get("imageKey").asText()).isEqualTo(IMAGE_KEY);
    }

    @Test
    void theClientCannotSetIdStatusOrCreatedAt() {
        String chosenId = "22222222-2222-4222-8222-222222222222";

        ResponseEntity<JsonNode> created =
                post(
                        """
                        {"id": "%s", "status": "SENT", "createdAt": "2000-01-01T00:00:00Z",
                         "title": "Klotter", "category": "Klotter och skadegörelse",
                         "description": "Klotter på muren.", "latitude": 59.3293,
                         "longitude": 18.0686, "imageKey": "%s"}
                        """
                                .formatted(chosenId, IMAGE_KEY));

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = created.getBody();
        assertThat(body.get("id").asText()).isNotEqualTo(chosenId);
        assertThat(body.get("status").asText()).isEqualTo("DRAFT");
        assertThat(body.get("createdAt").asText()).doesNotStartWith("2000");
    }

    @Test
    void anUnknownIdIs404OverRealHttp() {
        ResponseEntity<JsonNode> response =
                http.getForEntity("/api/cases/" + UUID.randomUUID(), JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().get("title").asText()).isEqualTo("Ärendet finns inte");
    }

    @Test
    void anInvalidCaseIsNotStoredAndNamesItsFields() {
        ResponseEntity<JsonNode> response =
                post(
                        """
                        {"title": "Trasig gatlykta", "category": "Gatubelysning",
                         "description": "Lyktan lyser inte.", "latitude": 91,
                         "imageKey": "%s"}
                        """
                                .formatted(IMAGE_KEY));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody().get("fields").toString())
                .isEqualTo("[\"latitude\",\"longitude\"]");
    }
}
