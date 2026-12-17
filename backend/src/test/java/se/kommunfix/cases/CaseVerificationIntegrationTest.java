package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.test.web.servlet.result.MockMvcResultMatchers;
import se.kommunfix.TestBrowser;
import se.kommunfix.verification.CodeMailer;
import tools.jackson.databind.JsonNode;

/**
 * Create with a reporter → request a code → confirm it → submitted, over real HTTP with the real
 * database and the real verification. Only the code mail is a mock, which hands the test the code.
 * Nothing the reporter typed may show up in the log.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureRestTestClient
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class CaseVerificationIntegrationTest {

    @Autowired private RestTestClient http;
    @Autowired private MockMvc mvc;
    @MockitoBean private CodeMailer mailer;

    private final String email = "anna." + UUID.randomUUID() + "@example.se";

    /** One browser per test: it keeps the case key of the case it creates, as a real browser. */
    private TestBrowser browser;

    @BeforeEach
    void newBrowser() {
        browser = new TestBrowser(http);
    }

    private EntityExchangeResult<JsonNode> post(String path, String json) {
        return browser.post(path, json);
    }

    private EntityExchangeResult<JsonNode> post(String path) {
        return browser.post(path);
    }

    private EntityExchangeResult<JsonNode> get(String path) {
        return browser.get(path);
    }

    private String createCase() {
        EntityExchangeResult<JsonNode> created =
                post(
                        "/api/cases",
                        """
                        {"title": "Trasig gatlykta", "category": "Gatubelysning",
                         "description": "Lyktan lyser inte.", "latitude": 57.7066,
                         "longitude": 11.9668,
                         "imageKey": "00000000-0000-4000-8000-000000000001",
                         "reporter": {"firstName": "Annabella", "lastName": "Anderzon",
                                      "email": "%s", "phone": "070-987 65 43",
                                      "address": "Vallmogatan 17"}}
                        """
                                .formatted(email));
        assertThat(created.getStatus()).isEqualTo(HttpStatus.CREATED);
        return "/api/cases/" + created.getResponseBody().get("id").asString();
    }

    private String codeSent() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, org.mockito.Mockito.atLeastOnce()).send(eq(email), code.capture());
        return code.getValue();
    }

    private static String other(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    private List<String> historyOf(String caseUrl) {
        List<String> statuses = new ArrayList<>();
        get(caseUrl + "/events")
                .getResponseBody()
                .forEach(event -> statuses.add(event.get("status").asString()));
        return statuses;
    }

    @Test
    void aConfirmedCodeSubmitsTheCase() {
        String caseUrl = createCase();

        assertThat(post(caseUrl + "/verification").getStatus()).isEqualTo(HttpStatus.ACCEPTED);
        EntityExchangeResult<JsonNode> confirmed =
                post(caseUrl + "/verification/confirm", "{\"code\": \"" + codeSent() + "\"}");

        assertThat(confirmed.getStatus()).isEqualTo(HttpStatus.OK);
        assertThat(confirmed.getResponseBody().get("status").asString()).isEqualTo("SUBMITTED");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT", "SUBMITTED");
    }

    @Test
    void submitWithoutAConfirmedCodeIsRefused() {
        String caseUrl = createCase();

        EntityExchangeResult<JsonNode> refused = post(caseUrl + "/submit");

        assertThat(refused.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(refused.getResponseBody().get("reason").asString())
                .isEqualTo("EMAIL_NOT_VERIFIED");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT");
    }

    @Test
    void aWrongCodeLeavesTheCaseADraftAndTheRightOneStillWorks() {
        String caseUrl = createCase();
        post(caseUrl + "/verification");
        String code = codeSent();

        EntityExchangeResult<JsonNode> wrong =
                post(caseUrl + "/verification/confirm", "{\"code\": \"" + other(code) + "\"}");

        assertThat(wrong.getStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(wrong.getResponseBody().get("reason").asString()).isEqualTo("WRONG_CODE");
        assertThat(historyOf(caseUrl)).containsExactly("DRAFT");
        assertThat(
                        post(caseUrl + "/verification/confirm", "{\"code\": \"" + code + "\"}")
                                .getStatus())
                .isEqualTo(HttpStatus.OK);
    }

    @Test
    void aSecondConfirmOfASubmittedCaseIs409() {
        String caseUrl = createCase();
        post(caseUrl + "/verification");
        String code = codeSent();
        post(caseUrl + "/verification/confirm", "{\"code\": \"" + code + "\"}");

        EntityExchangeResult<JsonNode> again =
                post(caseUrl + "/verification/confirm", "{\"code\": \"" + code + "\"}");

        assertThat(again.getStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(again.getResponseBody().get("currentStatus").asString()).isEqualTo("SUBMITTED");
    }

    /**
     * Over MockMvc: the HTTP client of RestTestClient waits out a Retry-After of minutes before it
     * gives up, as RateLimitIntegrationTest notes.
     */
    @Test
    void aFourthCodeMailIs429() throws Exception {
        String caseUrl = createCase();
        for (int i = 0; i < 3; i++) {
            assertThat(post(caseUrl + "/verification").getStatus()).isEqualTo(HttpStatus.ACCEPTED);
        }

        mvc.perform(
                        MockMvcRequestBuilders.post(caseUrl + "/verification")
                                .cookie(new Cookie(CaseKey.COOKIE, browser.cookie(CaseKey.COOKIE))))
                .andExpect(MockMvcResultMatchers.status().isTooManyRequests())
                .andExpect(MockMvcResultMatchers.header().exists("Retry-After"))
                .andExpect(MockMvcResultMatchers.jsonPath("$.reason").value("TOO_MANY_CODE_MAILS"));
        verify(mailer, org.mockito.Mockito.times(3)).send(eq(email), anyString());
    }

    @Test
    void theReporterIsNeverInTheApiNorInTheLog(CapturedOutput output) {
        String caseUrl = createCase();
        post(caseUrl + "/verification");
        post(caseUrl + "/verification/confirm", "{\"code\": \"" + other(codeSent()) + "\"}");
        post(caseUrl + "/verification/confirm", "{\"code\": \"" + codeSent() + "\"}");

        String read = get(caseUrl).getResponseBody().toString();
        String history = get(caseUrl + "/events").getResponseBody().toString();
        for (String personal :
                List.of(email, "Annabella", "Anderzon", "070-987 65 43", "Vallmogatan")) {
            assertThat(read).doesNotContain(personal);
            assertThat(history).doesNotContain(personal);
            assertThat(output.getAll()).doesNotContain(personal);
        }
    }
}
