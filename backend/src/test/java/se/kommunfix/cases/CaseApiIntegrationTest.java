package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestBrowser;
import tools.jackson.databind.JsonNode;

/**
 * POST then GET over real HTTP through the whole application and the real PostGIS test database
 * (shared by all tests: never assume the table is empty).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CaseApiIntegrationTest {

    private static final String IMAGE_KEY = "00000000-0000-4000-8000-000000000001";

    /** Bound to the running server (random port); unlike MockMvc it goes through real HTTP. */
    @Autowired private RestTestClient http;

    /**
     * One browser per test: keeps the case-key cookie of the cases it creates, as a real browser
     * does (docs/security.md §4).
     */
    private TestBrowser browser;

    @BeforeEach
    void newBrowser() {
        browser = new TestBrowser(http);
    }

    private EntityExchangeResult<JsonNode> post(String json) {
        return browser.post("/api/cases", json);
    }

    private EntityExchangeResult<JsonNode> get(String path) {
        return browser.get(path);
    }

    @Test
    void aCreatedCaseCanBeReadBackFromItsLocation() {
        Instant before = Instant.now();

        EntityExchangeResult<JsonNode> created =
                post(
                        """
                        {"title": "Trasig gatlykta",
                         "category": "Gatubelysning",
                         "description": "Lyktan vid gångvägen lyser inte.",
                         "latitude": 57.7066,
                         "longitude": 11.9668,
                         "imageKey": "%s",
                         "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                      "email": "anna.andersson@example.se"}}
                        """
                                .formatted(IMAGE_KEY));

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = created.getResponseBody();
        UUID id = UUID.fromString(body.get("id").asString());
        URI location = created.getResponseHeaders().getLocation();
        assertThat(location).isEqualTo(URI.create("/api/cases/" + id));
        assertThat(body.get("status").asString()).isEqualTo("DRAFT");
        assertThat(Instant.parse(body.get("createdAt").asString()))
                .isBetween(before.minusMillis(1), Instant.now());

        EntityExchangeResult<JsonNode> read = get(location.toString());

        assertThat(read.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(read.getResponseBody()).isEqualTo(body);
        assertThat(read.getResponseBody().get("title").asString()).isEqualTo("Trasig gatlykta");
        assertThat(read.getResponseBody().get("category").asString()).isEqualTo("Gatubelysning");
        assertThat(read.getResponseBody().get("latitude").asDouble()).isEqualTo(57.7066);
        assertThat(read.getResponseBody().get("longitude").asDouble()).isEqualTo(11.9668);
        assertThat(read.getResponseBody().get("imageKey").asString()).isEqualTo(IMAGE_KEY);
    }

    @Test
    void theClientCannotSetIdStatusOrCreatedAt() {
        String chosenId = "22222222-2222-4222-8222-222222222222";

        EntityExchangeResult<JsonNode> created =
                post(
                        """
                        {"id": "%s", "status": "SENT", "createdAt": "2000-01-01T00:00:00Z",
                         "title": "Klotter", "category": "Klotter och skadegörelse",
                         "description": "Klotter på muren.", "latitude": 59.3293,
                         "longitude": 18.0686, "imageKey": "%s",
                         "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                      "email": "anna.andersson@example.se"}}
                        """
                                .formatted(chosenId, IMAGE_KEY));

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        JsonNode body = created.getResponseBody();
        assertThat(body.get("id").asString()).isNotEqualTo(chosenId);
        assertThat(body.get("status").asString()).isEqualTo("DRAFT");
        assertThat(body.get("createdAt").asString()).doesNotStartWith("2000");
    }

    @Test
    void anUnknownIdIs404OverRealHttp() {
        EntityExchangeResult<JsonNode> response = get("/api/cases/" + UUID.randomUUID());

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getResponseHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getResponseBody().get("title").asString())
                .isEqualTo("Ärendet finns inte");
    }

    @Test
    void anInvalidCaseIsNotStoredAndNamesItsFields() {
        EntityExchangeResult<JsonNode> response =
                post(
                        """
                        {"title": "Trasig gatlykta", "category": "Gatubelysning",
                         "description": "Lyktan lyser inte.", "latitude": 91,
                         "imageKey": "%s",
                         "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                      "email": "anna.andersson@example.se"}}
                        """
                                .formatted(IMAGE_KEY));

        assertThat(response.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getResponseBody().get("fields").toString())
                .isEqualTo("[\"latitude\",\"longitude\"]");
    }
}
