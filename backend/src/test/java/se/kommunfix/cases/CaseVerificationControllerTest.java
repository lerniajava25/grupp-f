package se.kommunfix.cases;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import se.kommunfix.ai.Category;
import se.kommunfix.municipality.MunicipalityResponse;
import se.kommunfix.user.SecurityConfiguration;
import se.kommunfix.verification.CodeMailFailedException;
import se.kommunfix.verification.TooManyCodeMailsException;
import se.kommunfix.verification.VerificationResult;

/**
 * The code endpoints and the verified-email rule of submit over MockMvc: status codes, Swedish
 * titles and the {@code reason} a client shows its message by. The services are mocks.
 */
@WebMvcTest(controllers = {CaseVerificationController.class, CaseSubmissionController.class})
@Import(SecurityConfiguration.class)
class CaseVerificationControllerTest {

    private static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String CASE_URL = "/api/cases/" + ID;
    private static final String SEND = CASE_URL + "/verification";
    private static final String CONFIRM = CASE_URL + "/verification/confirm";

    @Autowired private MockMvc mvc;
    @MockitoBean private CaseVerificationService service;
    @MockitoBean private CaseSubmissionService submission;

    @BeforeEach
    void resetMocks() {
        reset(service, submission);
    }

    private ResultActions confirm(String json) throws Exception {
        return mvc.perform(post(CONFIRM).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static void problem(ResultActions result, int status, String title, String instance)
            throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").isString())
                .andExpect(jsonPath("$.instance").value(instance));
    }

    private static CaseResponse submitted() {
        return new CaseResponse(
                ID,
                "Trasig gatlykta",
                Category.STREET_LIGHTING,
                "Lyktan lyser inte.",
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"),
                CaseStatus.SUBMITTED,
                Instant.parse("2026-12-06T10:00:00Z"),
                new MunicipalityResponse("1480", "Göteborg"));
    }

    // ---------------------------------------------------------------- send a code

    @Test
    void requestingACodeIs202WithoutABody() throws Exception {
        mvc.perform(post(SEND)).andExpect(status().isAccepted()).andExpect(content().string(""));
        verify(service).requestCode(eq(ID), any());
    }

    @Test
    void tooManyCodeMailsIs429WithRetryAfter() throws Exception {
        doThrow(new TooManyCodeMailsException(Duration.ofSeconds(301)))
                .when(service)
                .requestCode(eq(ID), any());

        ResultActions result = mvc.perform(post(SEND));

        problem(result, 429, "För många kodmejl, vänta en stund", SEND);
        result.andExpect(header().string("Retry-After", "301"))
                .andExpect(jsonPath("$.reason").value("TOO_MANY_CODE_MAILS"));
    }

    @Test
    void aCodeMailThatCannotBeSentIs503() throws Exception {
        doThrow(new CodeMailFailedException("The code mail could not be sent"))
                .when(service)
                .requestCode(eq(ID), any());

        problem(mvc.perform(post(SEND)), 503, "Koden kunde inte skickas", SEND);
    }

    @Test
    void aCaseWithoutAReporterIs409() throws Exception {
        doThrow(new MissingReporterException()).when(service).requestCode(eq(ID), any());

        ResultActions result = mvc.perform(post(SEND));

        problem(result, 409, "Ärendet saknar anmälare", SEND);
        result.andExpect(jsonPath("$.reason").value("MISSING_REPORTER"));
    }

    @Test
    void aCodeForAnUnknownCaseIs404() throws Exception {
        doThrow(new CaseNotFoundException()).when(service).requestCode(eq(ID), any());

        problem(mvc.perform(post(SEND)), 404, "Ärendet finns inte", SEND);
    }

    @Test
    void aCodeForACaseThatIsNoLongerADraftIs409() throws Exception {
        doThrow(new IllegalStatusChangeException(CaseStatus.SUBMITTED, CaseStatus.SUBMITTED))
                .when(service)
                .requestCode(eq(ID), any());

        ResultActions result = mvc.perform(post(SEND));

        problem(result, 409, "Otillåten statusändring", SEND);
        result.andExpect(jsonPath("$.currentStatus").value("SUBMITTED"));
    }

    // ---------------------------------------------------------------- confirm the code

    @Test
    void theRightCodeSubmitsAndReturnsTheCase() throws Exception {
        when(service.confirm(eq(ID), eq("042917"), any())).thenReturn(submitted());

        confirm("{\"code\": \"042917\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.reporter").doesNotExist());
    }

    @Test
    void aWrongCodeIs400() throws Exception {
        when(service.confirm(eq(ID), eq("042917"), any()))
                .thenThrow(new CodeRejectedException(VerificationResult.WRONG_CODE));

        ResultActions result = confirm("{\"code\": \"042917\"}");

        problem(result, 400, "Fel kod", CONFIRM);
        result.andExpect(jsonPath("$.reason").value("WRONG_CODE"));
    }

    @Test
    void anExpiredCodeIs400() throws Exception {
        when(service.confirm(eq(ID), eq("042917"), any()))
                .thenThrow(new CodeRejectedException(VerificationResult.EXPIRED));

        ResultActions result = confirm("{\"code\": \"042917\"}");

        problem(result, 400, "Koden har gått ut", CONFIRM);
        result.andExpect(jsonPath("$.reason").value("CODE_EXPIRED"));
    }

    @Test
    void tooManyAttemptsIs429() throws Exception {
        when(service.confirm(eq(ID), eq("042917"), any()))
                .thenThrow(new CodeRejectedException(VerificationResult.TOO_MANY_ATTEMPTS));

        ResultActions result = confirm("{\"code\": \"042917\"}");

        problem(result, 429, "För många felaktiga försök", CONFIRM);
        result.andExpect(jsonPath("$.reason").value("TOO_MANY_ATTEMPTS"))
                .andExpect(header().doesNotExist("Retry-After"));
    }

    @Test
    void aCodeThatIsNotSixDigitsIs400AndNamesTheField() throws Exception {
        for (String json :
                new String[] {
                    "{}",
                    "{\"code\": \"12345\"}",
                    "{\"code\": \"1234567\"}",
                    "{\"code\": \"abcdef\"}"
                }) {
            ResultActions result = confirm(json);

            problem(result, 400, "Ogiltigt ärende", CONFIRM);
            result.andExpect(jsonPath("$.fields[0]").value("code"))
                    .andExpect(content().string(not(containsString("abcdef"))));
        }
        verifyNoInteractions(service);
    }

    // ---------------------------------------------------------------- submit needs a verified
    // email

    @Test
    void submitWithAnUnverifiedEmailIs403() throws Exception {
        when(submission.submit(any(), any())).thenThrow(new ReporterNotVerifiedException());

        ResultActions result = mvc.perform(post(CASE_URL + "/submit"));

        problem(result, 403, "E-postadressen är inte bekräftad", CASE_URL + "/submit");
        result.andExpect(jsonPath("$.reason").value("EMAIL_NOT_VERIFIED"));
    }
}
