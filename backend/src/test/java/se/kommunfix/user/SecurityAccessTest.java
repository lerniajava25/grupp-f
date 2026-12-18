package se.kommunfix.user;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import se.kommunfix.TestAccounts;
import se.kommunfix.TestBrowser;
import tools.jackson.databind.JsonNode;

/**
 * Every endpoint against every kind of caller, over real HTTP: the table in docs/security.md.
 * "pass" means the security layer let the request through (neither 401 nor 403); what the endpoint
 * then answers is tested with the endpoint. {@code {case}} is an anonymous case none of the callers
 * holds the key to, {@code {unknown}} an id with no case.
 *
 * <p>Columns: anonymous (with the CSRF cookie and header), a CITIZEN, STAFF, a CITIZEN that does
 * not send the CSRF header, an anonymous caller that does not send it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
class SecurityAccessTest {

    @Autowired private RestTestClient http;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder encoder;

    @ParameterizedTest(name = "{0} {1}")
    @CsvSource(
            textBlock =
                    """
                    # method, path,                               anon, citizen, staff, citizen-no-csrf, anon-no-csrf
                    GET,  /api/health,                            pass, pass, pass, pass, pass
                    GET,  /actuator/health,                       pass, pass, pass, pass, pass
                    GET,  /v3/api-docs,                           404,  404,  404,  404,  404
                    POST, /api/images/analyze,                    pass, pass, pass, 403,  pass
                    GET,  /api/images/not-a-uuid,                 pass, pass, pass, pass, pass
                    POST, /api/municipalities/lookup,             pass, pass, pass, 403,  pass
                    POST, /api/cases,                             pass, pass, pass, 403,  pass
                    GET,  /api/cases/{case},                      404,  404,  404,  404,  404
                    GET,  /api/cases/{case}/events,               404,  404,  404,  404,  404
                    POST, /api/cases/{case}/submit,               404,  404,  404,  403,  404
                    POST, /api/cases/{case}/verification,         404,  404,  404,  403,  404
                    POST, /api/cases/{case}/verification/confirm, 400,  400,  400,  403,  400
                    POST, /api/cases/{case}/claim,                401,  404,  403,  403,  401
                    POST, /api/recipients/lookup,                 pass, pass, pass, 403,  pass
                    GET,  /swagger-ui.html,                       404,  404,  404,  404,  404
                    GET,  /test-only/anything,                    404,  404,  404,  404,  404
                    GET,  /api/auth/csrf,                         pass, pass, pass, pass, pass
                    POST, /api/auth/register,                     pass, pass, pass, 403,  403
                    POST, /api/auth/login,                        pass, pass, pass, 403,  403
                    POST, /api/auth/logout,                       pass, pass, pass, 403,  403
                    GET,  /api/me,                                401,  pass, pass, pass, 401
                    GET,  /api/me/cases,                          401,  pass, 403,  pass, 401
                    GET,  /api/staff/cases/needs-attention,       401,  403,  pass, 403,  401
                    POST, /api/staff/cases/{unknown}/resend,      401,  403,  404,  403,  401
                    GET,  /api/not-an-endpoint,                   401,  403,  403,  403,  401
                    POST, /api/not-an-endpoint,                   401,  403,  403,  403,  401
                    """)
    void theSecurityLayerAnswersAsDocumented(
            String method,
            String path,
            String anonymous,
            String citizen,
            String staff,
            String citizenWithoutCsrf,
            String anonymousWithoutCsrf) {
        String url =
                path.replace("{case}", anonymousCase())
                        .replace("{unknown}", UUID.randomUUID().toString());

        assertAnswer(new TestBrowser(http).fetchCsrfToken(), method, url, anonymous);
        assertAnswer(TestAccounts.citizen(http), method, url, citizen);
        assertAnswer(TestAccounts.staff(http, jdbc, encoder), method, url, staff);
        assertAnswer(
                TestAccounts.citizen(http).withoutCsrfHeader(), method, url, citizenWithoutCsrf);
        assertAnswer(
                new TestBrowser(http).fetchCsrfToken().withoutCsrfHeader(),
                method,
                url,
                anonymousWithoutCsrf);
    }

    private String anonymousCase() {
        EntityExchangeResult<JsonNode> created =
                new TestBrowser(http)
                        .post(
                                "/api/cases",
                                """
                                {"title": "Trasig gatlykta", "category": "Gatubelysning",
                                 "description": "Lyktan lyser inte.", "latitude": 57.7066,
                                 "longitude": 11.9668,
                                 "imageKey": "00000000-0000-4000-8000-000000000001",
                                 "reporter": {"firstName": "Anna", "lastName": "Andersson",
                                              "email": "anna.andersson@example.se"}}
                                """);
        return created.getResponseBody().get("id").asString();
    }

    private static void assertAnswer(
            TestBrowser browser, String method, String url, String expected) {
        EntityExchangeResult<JsonNode> response =
                "GET".equals(method) ? browser.get(url) : browser.post(url);
        int status = response.getStatus().value();
        if ("pass".equals(expected)) {
            assertThat(status).as(method + " " + url).isNotIn(401, 403);
        } else {
            assertThat(status).as(method + " " + url).isEqualTo(Integer.parseInt(expected));
        }
    }
}
