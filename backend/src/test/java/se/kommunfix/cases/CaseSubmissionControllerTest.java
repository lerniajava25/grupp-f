package se.kommunfix.cases;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;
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

/**
 * POST /api/cases/{id}/submit over MockMvc: status codes and problem bodies. {@link
 * CaseSubmissionService} is a mock.
 */
@WebMvcTest(controllers = CaseSubmissionController.class)
@Import(SecurityConfiguration.class)
class CaseSubmissionControllerTest {

    private static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final String CASE_URL = "/api/cases/" + ID;

    @Autowired private MockMvc mvc;
    @MockitoBean private CaseSubmissionService service;

    private static CaseResponse caseWith(CaseStatus status) {
        return new CaseResponse(
                ID,
                "Trasig gatlykta",
                Category.STREET_LIGHTING,
                "Lyktan lyser inte.",
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"),
                status,
                Instant.parse("2026-12-06T10:00:00Z"),
                new MunicipalityResponse("1480", "Göteborg"));
    }

    private ResultActions postTo(String path) throws Exception {
        return mvc.perform(post(path));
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

    // ---------------------------------------------------------------- submit

    @Test
    void submitReturnsTheSubmittedCase() throws Exception {
        when(service.submit(eq(ID), any())).thenReturn(caseWith(CaseStatus.SUBMITTED));

        postTo(CASE_URL + "/submit")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(ID.toString()))
                .andExpect(jsonPath("$.status").value("SUBMITTED"))
                .andExpect(jsonPath("$.category").value("Gatubelysning"));
    }

    @Test
    void submittingACaseThatIsNotADraftIs409() throws Exception {
        when(service.submit(eq(ID), any()))
                .thenThrow(new IllegalStatusChangeException(CaseStatus.SENT, CaseStatus.SUBMITTED));

        ResultActions result = postTo(CASE_URL + "/submit");

        problem(result, 409, "Otillåten statusändring", CASE_URL + "/submit");
        result.andExpect(jsonPath("$.currentStatus").value("SENT"))
                .andExpect(jsonPath("$.detail").value(containsString("SUBMITTED")));
    }

    @Test
    void submitOfAnUnknownCaseIs404() throws Exception {
        when(service.submit(eq(ID), any())).thenThrow(new CaseNotFoundException());

        problem(postTo(CASE_URL + "/submit"), 404, "Ärendet finns inte", CASE_URL + "/submit");
    }

    @Test
    void submitWithAnIdThatIsNotAUuidIs400() throws Exception {
        problem(postTo("/api/cases/anna/submit"), 400, "Ogiltigt id", "/api/cases");
        verifyNoInteractions(service);
    }

    // ---------------------------------------------------------------- retry (removed)

    @Test
    void thereIsNoRetryEndpointAnyMore() throws Exception {
        mvc.perform(post(CASE_URL + "/retry")).andExpect(status().isNotFound());
        verifyNoInteractions(service);
    }

    @Test
    void getIsNotAllowedOnSubmit() throws Exception {
        mvc.perform(get(CASE_URL + "/submit")).andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
