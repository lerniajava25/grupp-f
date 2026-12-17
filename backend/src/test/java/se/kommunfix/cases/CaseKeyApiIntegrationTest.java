package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestBrowser;
import tools.jackson.databind.JsonNode;

/**
 * Who may open a case, over real HTTP (docs/security.md §4): an anonymous reporter through the
 * case-key cookie, a logged-in citizen through the account. Everyone else gets 404, the same as for
 * an unknown case.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class CaseKeyApiIntegrationTest {

    private static final String CASE =
            """
            {"title": "Trasig gatlykta", "category": "Gatubelysning",
             "description": "Lyktan lyser inte.", "latitude": 57.7066, "longitude": 11.9668,
             "imageKey": "00000000-0000-4000-8000-000000000001",
             "reporter": {"firstName": "Anna", "lastName": "Andersson",
                          "email": "anna.andersson@example.se"}}
            """;

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;

    private TestBrowser anonymous() {
        return new TestBrowser(http);
    }

    private TestBrowser citizen() {
        TestBrowser browser = new TestBrowser(http).fetchCsrfToken();
        EntityExchangeResult<JsonNode> registered =
                browser.post(
                        "/api/auth/register",
                        """
                        {"email": "case-key-%s@example.se", "password": "korrekt häst batteri"}
                        """
                                .formatted(UUID.randomUUID()));
        assertThat(registered.getStatus()).isEqualTo(HttpStatus.CREATED);
        return browser;
    }

    private static String created(TestBrowser browser) {
        EntityExchangeResult<JsonNode> created = browser.post("/api/cases", CASE);
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        return "/api/cases/" + created.getResponseBody().get("id").asString();
    }

    private static HttpStatus statusOf(TestBrowser browser, String caseUrl, String action) {
        EntityExchangeResult<JsonNode> response =
                switch (action) {
                    case "get" -> browser.get(caseUrl);
                    case "events" -> browser.get(caseUrl + "/events");
                    case "code" -> browser.post(caseUrl + "/verification");
                    case "confirm" ->
                            browser.post(
                                    caseUrl + "/verification/confirm", "{\"code\": \"123456\"}");
                    default -> browser.post(caseUrl + "/submit");
                };
        return HttpStatus.valueOf(response.getStatus().value());
    }

    @Test
    void anAnonymousCaseGetsAStrictHttpOnlyKeyCookieForThatCaseOnly() {
        TestBrowser reporter = anonymous();

        String caseUrl = created(reporter);

        String cookie = reporter.lastSetCookie("KF_CASE_KEY");
        assertThat(cookie)
                .contains("Path=" + caseUrl + ";")
                .contains("HttpOnly")
                .contains("SameSite=Strict")
                .contains("Secure")
                .contains("Max-Age=2592000");
        assertThat(reporter.cookie("KF_CASE_KEY")).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void onlyTheHashOfTheKeyIsStored() {
        TestBrowser reporter = anonymous();
        String caseUrl = created(reporter);
        UUID id = UUID.fromString(caseUrl.substring(caseUrl.lastIndexOf('/') + 1));

        byte[] stored =
                jdbc.queryForObject("select key_hash from cases where id = ?", byte[].class, id);

        assertThat(stored).isEqualTo(CaseKey.hash(reporter.cookie("KF_CASE_KEY")));
        assertThat(HexFormat.of().formatHex(stored)).doesNotContain(reporter.cookie("KF_CASE_KEY"));
    }

    @Test
    void theKeyHolderMayReadTheCaseItsHistoryAskForACodeAndSubmitIt() {
        TestBrowser reporter = anonymous();
        String caseUrl = created(reporter);

        assertThat(statusOf(reporter, caseUrl, "get")).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(reporter, caseUrl, "events")).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(reporter, caseUrl, "code")).isEqualTo(HttpStatus.ACCEPTED);
        // The email code itself is CaseVerificationIntegrationTest's; here the address is verified.
        jdbc.update(
                "update cases set reporter_verified_at = now() where id = ?",
                UUID.fromString(caseUrl.substring(caseUrl.lastIndexOf('/') + 1)));
        assertThat(statusOf(reporter, caseUrl, "submit")).isEqualTo(HttpStatus.OK);
    }

    @Test
    void withoutTheKeyACaseIs404LikeAnUnknownOne() {
        String caseUrl = created(anonymous());
        TestBrowser stranger = anonymous();

        assertThat(statusOf(stranger, caseUrl, "get")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(stranger, caseUrl, "events")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(stranger, caseUrl, "submit")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(stranger, caseUrl, "code")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(stranger, caseUrl, "confirm")).isEqualTo(HttpStatus.NOT_FOUND);
        JsonNode refused = stranger.get(caseUrl).getResponseBody();
        JsonNode unknown = stranger.get("/api/cases/" + UUID.randomUUID()).getResponseBody();
        for (String field : new String[] {"status", "title", "detail"}) {
            assertThat(refused.get(field)).isEqualTo(unknown.get(field));
        }
    }

    @Test
    void oneKeyOpensOneCase() {
        TestBrowser reporter = anonymous();
        String first = created(reporter);
        String firstKey = reporter.cookie("KF_CASE_KEY");
        String second = created(anonymous());

        EntityExchangeResult<JsonNode> withTheWrongKey =
                http.get()
                        .uri(second)
                        .header("Cookie", "KF_CASE_KEY=" + firstKey)
                        .exchange()
                        .returnResult(JsonNode.class);

        assertThat(withTheWrongKey.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(reporter, first, "get")).isEqualTo(HttpStatus.OK);
    }

    @Test
    void aLoggedInCitizenOwnsTheCaseAndGetsNoKey() {
        TestBrowser citizen = citizen();

        String caseUrl = created(citizen);

        assertThat(citizen.lastSetCookie("KF_CASE_KEY")).isNull();
        assertThat(statusOf(citizen, caseUrl, "get")).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(citizen, caseUrl, "events")).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(citizen, caseUrl, "code")).isEqualTo(HttpStatus.ACCEPTED);
    }

    /** Accounts have no email verification, so a citizen confirms the address with a code too. */
    @Test
    void aLoggedInCitizenAlsoNeedsTheEmailCodeToSubmit() {
        TestBrowser citizen = citizen();
        String caseUrl = created(citizen);

        EntityExchangeResult<JsonNode> refused = citizen.post(caseUrl + "/submit");

        assertThat(refused.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(refused.getResponseBody().get("reason").asString())
                .isEqualTo("EMAIL_NOT_VERIFIED");
    }

    @Test
    void anotherCitizenOrAnAnonymousCallerCannotOpenAnOwnedCase() {
        String caseUrl = created(citizen());

        assertThat(statusOf(citizen(), caseUrl, "get")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(citizen(), caseUrl, "submit")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(statusOf(anonymous(), caseUrl, "events")).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void myCasesListsTheCitizensOwnCasesNewestFirst() {
        TestBrowser citizen = citizen();
        String older = created(citizen);
        String newer = created(citizen);
        created(citizen()); // someone else's
        created(anonymous());

        EntityExchangeResult<JsonNode> mine = citizen.get("/api/me/cases");

        assertThat(mine.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(mine.getResponseBody()).hasSize(2);
        assertThat("/api/cases/" + mine.getResponseBody().get(0).get("id").asString())
                .isEqualTo(newer);
        assertThat("/api/cases/" + mine.getResponseBody().get(1).get("id").asString())
                .isEqualTo(older);
    }

    @Test
    void myCasesNeedsALogin() {
        assertThat(anonymous().get("/api/me/cases").getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
}
