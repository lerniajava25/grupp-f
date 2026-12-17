package se.kommunfix.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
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
 * Register, login, logout and /api/me over real HTTP, with the cookies and the CSRF header a
 * browser sends (docs/api-accounts.md). The shared test database may hold other accounts: every
 * test uses its own email.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class AuthApiIntegrationTest {

    private static final String PASSWORD = "korrekt häst batteri";

    @Autowired private RestTestClient http;

    private TestBrowser browser() {
        return new TestBrowser(http).fetchCsrfToken();
    }

    private static String newEmail() {
        return "auth-" + UUID.randomUUID() + "@example.se";
    }

    private static String credentials(String email, String password) {
        return """
        {"email": "%s", "password": "%s"}
        """
                .formatted(email, password);
    }

    private static void assertProblem(
            EntityExchangeResult<JsonNode> result, int status, String title) {
        assertThat(result.getStatus().value()).isEqualTo(status);
        assertThat(result.getResponseHeaders().getContentType())
                .isNotNull()
                .matches(type -> type.isCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        assertThat(result.getResponseBody().get("title").asString()).isEqualTo(title);
    }

    @Test
    void theCsrfEndpointSetsAReadableStrictToken() {
        TestBrowser browser = new TestBrowser(http);

        EntityExchangeResult<JsonNode> response = browser.get("/api/auth/csrf");

        assertThat(response.getStatus()).isEqualTo(HttpStatus.NO_CONTENT);
        String cookie = browser.lastSetCookie("XSRF-TOKEN");
        assertThat(cookie).contains("Path=/").contains("SameSite=Strict").contains("Secure");
        assertThat(cookie).doesNotContain("HttpOnly"); // the frontend must read it
        assertThat(browser.cookie("XSRF-TOKEN")).isNotBlank();
    }

    @Test
    void registeringCreatesALoggedInCitizenWithAStrictHttpOnlySession() {
        TestBrowser browser = browser();
        String email = newEmail();

        EntityExchangeResult<JsonNode> created =
                browser.post("/api/auth/register", credentials(email.toUpperCase(), PASSWORD));

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getResponseBody().get("email").asString()).isEqualTo(email);
        assertThat(created.getResponseBody().get("role").asString()).isEqualTo("CITIZEN");
        assertThat(created.getResponseBody().has("id")).isFalse();
        assertThat(browser.lastSetCookie("KF_SESSION"))
                .contains("HttpOnly")
                .contains("SameSite=Strict")
                .contains("Secure");

        EntityExchangeResult<JsonNode> me = browser.get("/api/me");
        assertThat(me.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(me.getResponseBody().get("email").asString()).isEqualTo(email);
        assertThat(me.getResponseBody().get("role").asString()).isEqualTo("CITIZEN");
    }

    @Test
    void aRoleInTheRegistrationIsIgnored() {
        String body =
                """
                {"email": "%s", "password": "%s", "role": "STAFF"}
                """
                        .formatted(newEmail(), PASSWORD);

        EntityExchangeResult<JsonNode> created = browser().post("/api/auth/register", body);

        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        assertThat(created.getResponseBody().get("role").asString()).isEqualTo("CITIZEN");
    }

    @Test
    void anEmailCanOnlyBeRegisteredOnce() {
        String email = newEmail();
        browser().post("/api/auth/register", credentials(email, PASSWORD));

        assertProblem(
                browser().post("/api/auth/register", credentials(email, PASSWORD)),
                409,
                "E-postadressen används redan");
    }

    @Test
    void invalidFieldsAre400NamingTheFieldsWithoutEchoingThem() {
        EntityExchangeResult<JsonNode> response =
                browser().post("/api/auth/register", credentials("inte-en-adress", "kort"));

        assertProblem(response, 400, "Ogiltigt konto");
        assertThat(response.getResponseBody().get("fields").toString())
                .isEqualTo("[\"email\",\"password\"]");
        assertThat(response.getResponseBody().toString())
                .doesNotContain("inte-en-adress")
                .doesNotContain("kort\"");
    }

    @Test
    void registeringWithoutTheCsrfHeaderIsRefused() {
        assertProblem(
                browser()
                        .withoutCsrfHeader()
                        .post("/api/auth/register", credentials(newEmail(), PASSWORD)),
                403,
                "Säkerhetstoken saknas");
    }

    @Test
    void loginGivesANewSessionAndANewCsrfToken() {
        String email = newEmail();
        TestBrowser browser = browser();
        browser.post("/api/auth/register", credentials(email, PASSWORD));
        String sessionBefore = browser.cookie("KF_SESSION");
        String tokenBefore = browser.cookie("XSRF-TOKEN");

        EntityExchangeResult<JsonNode> login =
                browser.post("/api/auth/login", credentials(email, PASSWORD));

        assertThat(login.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(login.getResponseBody().get("email").asString()).isEqualTo(email);
        assertThat(login.getResponseBody().get("role").asString()).isEqualTo("CITIZEN");
        assertThat(browser.cookie("KF_SESSION")).isNotNull().isNotEqualTo(sessionBefore);
        browser.fetchCsrfToken();
        assertThat(browser.cookie("XSRF-TOKEN")).isNotNull().isNotEqualTo(tokenBefore);
    }

    @Test
    void aFailedLoginIsTheSame401ForAWrongPasswordAndAnUnknownEmail() {
        String email = newEmail();
        browser().post("/api/auth/register", credentials(email, PASSWORD));

        EntityExchangeResult<JsonNode> wrongPassword =
                browser().post("/api/auth/login", credentials(email, "fel lösenord!!"));
        EntityExchangeResult<JsonNode> unknown =
                browser().post("/api/auth/login", credentials(newEmail(), PASSWORD));

        assertProblem(wrongPassword, 401, "Inloggningen misslyckades");
        assertThat(unknown.getResponseBody()).isEqualTo(wrongPassword.getResponseBody());
        assertThat(wrongPassword.getResponseBody().toString()).doesNotContain(email);
    }

    @Test
    void aLockedAccountGivesTheSameAnswerAsAWrongPassword() {
        String email = newEmail();
        browser().post("/api/auth/register", credentials(email, PASSWORD));
        EntityExchangeResult<JsonNode> wrong = null;
        for (int i = 0; i < 5; i++) {
            wrong = browser().post("/api/auth/login", credentials(email, "fel lösenord!!"));
        }

        EntityExchangeResult<JsonNode> locked =
                browser().post("/api/auth/login", credentials(email, PASSWORD));

        assertProblem(locked, 401, "Inloggningen misslyckades");
        assertThat(locked.getResponseBody()).isEqualTo(wrong.getResponseBody());
    }

    @Test
    void loginOnlyAcceptsJson() {
        EntityExchangeResult<JsonNode> response =
                http.post()
                        .uri("/api/auth/login")
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body("email=a%40example.se&password=x")
                        .exchange()
                        .returnResult(JsonNode.class);

        // Refused before the form is read: without a CSRF token, or as the wrong content type.
        assertThat(response.getStatus().value()).isIn(403, 415);
    }

    @Test
    void logoutEndsTheSession() {
        TestBrowser browser = browser();
        browser.post("/api/auth/register", credentials(newEmail(), PASSWORD));

        EntityExchangeResult<JsonNode> logout = browser.post("/api/auth/logout");

        assertThat(logout.getStatus()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(browser.cookie("KF_SESSION")).isNull();
        assertProblem(browser.get("/api/me"), 401, "Inte inloggad");
    }

    @Test
    void meWithoutASessionIs401() {
        assertProblem(new TestBrowser(http).get("/api/me"), 401, "Inte inloggad");
    }

    @Test
    void aLoggedInBrowserMustSendTheCsrfHeaderEvenOnAnonymousEndpoints() {
        TestBrowser browser = browser();
        browser.post("/api/auth/register", credentials(newEmail(), PASSWORD));
        String lookup =
                """
                {"latitude": 57.7066, "longitude": 11.9668}
                """;

        EntityExchangeResult<JsonNode> withHeader =
                browser.post("/api/municipalities/lookup", lookup);
        EntityExchangeResult<JsonNode> withoutHeader =
                browser.withoutCsrfHeader().post("/api/municipalities/lookup", lookup);

        assertThat(withHeader.getStatus()).isEqualTo(HttpStatus.OK);
        assertProblem(withoutHeader, 403, "Säkerhetstoken saknas");
    }

    @Test
    void anAnonymousCallerNeedsNoCsrfToken() {
        EntityExchangeResult<JsonNode> lookup =
                new TestBrowser(http)
                        .post(
                                "/api/municipalities/lookup",
                                """
                                {"latitude": 57.7066, "longitude": 11.9668}
                                """);

        assertThat(lookup.getStatus()).isEqualTo(HttpStatus.OK);
    }

    @Test
    void anUnknownPathIsRefused() {
        assertThat(new TestBrowser(http).get("/api/nothing-here").getStatus().value())
                .isIn(401, 403, 404);
    }
}
