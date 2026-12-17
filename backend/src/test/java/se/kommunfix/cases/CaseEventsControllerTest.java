package se.kommunfix.cases;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import se.kommunfix.user.SecurityConfiguration;

/** GET /api/cases/{id}/events over MockMvc; {@link CaseService} is a mock. */
@WebMvcTest(controllers = CaseController.class)
@Import(SecurityConfiguration.class)
class CaseEventsControllerTest {

    private static final UUID ID = UUID.fromString("11111111-1111-4111-8111-111111111111");

    @Autowired private MockMvc mvc;
    @MockitoBean private CaseService service;

    @Test
    void returnsTheHistoryInOrder() throws Exception {
        when(service.events(eq(ID), any()))
                .thenReturn(
                        List.of(
                                new CaseEventResponse(
                                        CaseStatus.DRAFT,
                                        Instant.parse("2026-12-06T10:00:00.000001Z")),
                                new CaseEventResponse(
                                        CaseStatus.SUBMITTED,
                                        Instant.parse("2026-12-06T10:05:00Z"))));

        mvc.perform(get("/api/cases/" + ID + "/events"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].status").value("DRAFT"))
                .andExpect(jsonPath("$[0].occurredAt").value("2026-12-06T10:00:00.000001Z"))
                .andExpect(jsonPath("$[1].status").value("SUBMITTED"))
                .andExpect(jsonPath("$[1].occurredAt").value("2026-12-06T10:05:00Z"));
    }

    @Test
    void anUnknownCaseIs404() throws Exception {
        when(service.events(eq(ID), any())).thenThrow(new CaseNotFoundException());

        mvc.perform(get("/api/cases/" + ID + "/events"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Ärendet finns inte"))
                .andExpect(jsonPath("$.instance").value("/api/cases/" + ID + "/events"));
    }

    @Test
    void anIdThatIsNotAUuidIs400() throws Exception {
        mvc.perform(get("/api/cases/anna/events"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ogiltigt id"))
                .andExpect(jsonPath("$.instance").value("/api/cases"));
        verifyNoInteractions(service);
    }
}
