package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestAccounts;
import se.kommunfix.TestBrowser;
import tools.jackson.databind.JsonNode;

/**
 * {@code POST /api/cases/{id}/claim} over real HTTP (docs/api-cases.md): a logged-in citizen who
 * holds an anonymous case's key moves the case into the account. Wrong or missing key: 404, as for
 * an unknown case. Already in the account: 409. Staff: 403. Anonymous: 401.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@ExtendWith(OutputCaptureExtension.class)
class CaseClaimApiIntegrationTest {

    private static final String REPORTER_EMAIL = "claim.reporter@example.se";
    private static final String CASE =
            """
            {"title": "Trasig gatlykta", "category": "Gatubelysning",
             "description": "Lyktan lyser inte.", "latitude": 57.7066, "longitude": 11.9668,
             "imageKey": "00000000-0000-4000-8000-000000000001",
             "reporter": {"firstName": "Anna", "lastName": "Andersson",
                          "email": "%s"}}
            """
                    .formatted(REPORTER_EMAIL);

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;

    /** A guest reports a case (the browser keeps its key cookie), then registers. */
    private record Guest(TestBrowser browser, String caseUrl, UUID id, String key) {}

    private Guest guestWithCase() {
        TestBrowser browser = new TestBrowser(http).fetchCsrfToken();
        EntityExchangeResult<JsonNode> created = browser.post("/api/cases", CASE);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        String id = created.getResponseBody().get("id").asString();
        return new Guest(
                browser, "/api/cases/" + id, UUID.fromString(id), browser.cookie("KF_CASE_KEY"));
    }

    private static void register(TestBrowser browser) {
        assertThat(
                        browser.post(
                                        "/api/auth/register",
                                        """
                                        {"email": "claimer-%s@example.se", "password": "%s"}
                                        """
                                                .formatted(
                                                        UUID.randomUUID(), TestAccounts.PASSWORD))
                                .getStatus())
                .isEqualTo(HttpStatus.CREATED);
    }

    private static int status(EntityExchangeResult<JsonNode> response) {
        return response.getStatus().value();
    }

    @Test
    void theGuestWhoRegistersMovesTheCaseIntoTheAccount(CapturedOutput output) {
        Guest guest = guestWithCase();
        register(guest.browser());

        EntityExchangeResult<JsonNode> claimed = guest.browser().post(guest.caseUrl() + "/claim");

        assertThat(status(claimed)).isEqualTo(200);
        assertThat(claimed.getResponseBody().get("id").asString()).isEqualTo(guest.id().toString());
        assertThat(claimed.getResponseBody().has("reporter")).isFalse();
        assertThat(
                        jdbc.queryForObject(
                                "select owner_id is not null and key_hash is null from cases where id = ?",
                                Boolean.class,
                                guest.id()))
                .isTrue();
        String expired = guest.browser().lastSetCookie("KF_CASE_KEY");
        assertThat(expired)
                .contains("Path=" + guest.caseUrl() + ";")
                .contains("Max-Age=0")
                .contains("HttpOnly")
                .contains("SameSite=Strict");
        assertThat(guest.browser().cookie("KF_CASE_KEY")).isNull();

        JsonNode mine = guest.browser().get("/api/me/cases").getResponseBody();
        assertThat(mine.toString()).contains(guest.id().toString());
        assertThat(status(guest.browser().get(guest.caseUrl()))).isEqualTo(200);

        assertThat(output).doesNotContain(guest.key()).doesNotContain(REPORTER_EMAIL);
    }

    @Test
    void theOldKeyNoLongerOpensTheCaseAfterTheClaim() {
        Guest guest = guestWithCase();
        register(guest.browser());
        assertThat(status(guest.browser().post(guest.caseUrl() + "/claim"))).isEqualTo(200);

        // Another browser that still holds a copy of the old key.
        http.get()
                .uri(guest.caseUrl())
                .header("Cookie", "KF_CASE_KEY=" + guest.key())
                .exchange()
                .expectStatus()
                .isNotFound();
    }

    @Test
    void anExistingCitizenWhoLogsInAfterReportingMovesTheCase() {
        String email = "existing-" + UUID.randomUUID() + "@example.se";
        String credentials =
                "{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, TestAccounts.PASSWORD);
        TestBrowser elsewhere = new TestBrowser(http).fetchCsrfToken();
        assertThat(status(elsewhere.post("/api/auth/register", credentials))).isEqualTo(201);
        Guest guest = guestWithCase();

        assertThat(status(guest.browser().post("/api/auth/login", credentials))).isEqualTo(200);
        assertThat(status(guest.browser().post(guest.caseUrl() + "/claim"))).isEqualTo(200);

        assertThat(elsewhere.get("/api/me/cases").getResponseBody().toString())
                .contains(guest.id().toString());
    }

    @Test
    void aSubmittedCaseCanBeClaimedToo() {
        Guest guest = guestWithCase();
        jdbc.update(
                "update cases set status = 'SENT' where id = ?", guest.id()); // any status works
        register(guest.browser());

        EntityExchangeResult<JsonNode> claimed = guest.browser().post(guest.caseUrl() + "/claim");

        assertThat(status(claimed)).isEqualTo(200);
        assertThat(claimed.getResponseBody().get("status").asString()).isEqualTo("SENT");
    }

    @Test
    void aCitizenWithoutTheKeyGetsNotFound() {
        Guest guest = guestWithCase();

        assertThat(status(TestAccounts.citizen(http).post(guest.caseUrl() + "/claim")))
                .isEqualTo(404);
        assertThat(
                        jdbc.queryForObject(
                                "select owner_id is null from cases where id = ?",
                                Boolean.class,
                                guest.id()))
                .isTrue();
    }

    @Test
    void aCitizenWithAnotherCasesKeyGetsNotFound() {
        Guest guest = guestWithCase();
        Guest other = guestWithCase();
        TestBrowser citizen = TestAccounts.citizen(http);

        EntityExchangeResult<JsonNode> response =
                http.post()
                        .uri(guest.caseUrl() + "/claim")
                        .header(
                                "Cookie",
                                "KF_CASE_KEY="
                                        + other.key()
                                        + "; KF_SESSION="
                                        + citizen.cookie("KF_SESSION")
                                        + "; XSRF-TOKEN="
                                        + citizen.cookie("XSRF-TOKEN"))
                        .header("X-XSRF-TOKEN", citizen.cookie("XSRF-TOKEN"))
                        .exchange()
                        .returnResult(JsonNode.class);

        assertThat(status(response)).isEqualTo(404);
    }

    @Test
    void anUnknownCaseIsNotFound() {
        assertThat(
                        status(
                                TestAccounts.citizen(http)
                                        .post("/api/cases/" + UUID.randomUUID() + "/claim")))
                .isEqualTo(404);
    }

    @Test
    void claimingTwiceIsAConflict() {
        Guest guest = guestWithCase();
        register(guest.browser());
        assertThat(status(guest.browser().post(guest.caseUrl() + "/claim"))).isEqualTo(200);

        EntityExchangeResult<JsonNode> again = guest.browser().post(guest.caseUrl() + "/claim");

        assertThat(status(again)).isEqualTo(409);
        assertThat(again.getResponseBody().get("reason").asString()).isEqualTo("ALREADY_OWNED");
    }

    @Test
    void staffMayNotClaim() {
        Guest guest = guestWithCase();
        TestBrowser staff = TestAccounts.staff(http, jdbc, encoder);

        assertThat(status(staff.post(guest.caseUrl() + "/claim"))).isEqualTo(403);
    }

    @Test
    void anAnonymousKeyHolderMustLogInFirst() {
        Guest guest = guestWithCase();

        assertThat(status(guest.browser().post(guest.caseUrl() + "/claim"))).isEqualTo(401);
        assertThat(guest.browser().cookie("KF_CASE_KEY")).isEqualTo(guest.key());
    }

    @Test
    void aCitizenWithoutTheCsrfHeaderIsRefused() {
        Guest guest = guestWithCase();
        register(guest.browser());

        assertThat(status(guest.browser().withoutCsrfHeader().post(guest.caseUrl() + "/claim")))
                .isEqualTo(403);
    }
}
