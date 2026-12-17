package se.kommunfix.cases;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import se.kommunfix.road.RoadOwner;
import se.kommunfix.user.SecurityConfiguration;

/** POST /api/recipients/lookup over MockMvc: who a case would go to, before it is created. */
@WebMvcTest(controllers = RecipientController.class)
@Import(SecurityConfiguration.class)
class RecipientControllerTest {

    private static final String URL = "/api/recipients/lookup";

    @Autowired private MockMvc mvc;
    @MockitoBean private CaseService service;

    @BeforeEach
    void resetMock() {
        reset(service);
    }

    private ResultActions lookup(String body) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void aStateRoadAnswersTrafikverketWithTheRoadNumber() throws Exception {
        when(service.recipient(57.71681, 11.99719, Category.STREETS))
                .thenReturn(new RecipientResponse("Trafikverket", RoadOwner.STATE, "E20"));

        lookup(
                        """
                        {"latitude": 57.71681, "longitude": 11.99719, "category": "Gator och vägar"}
                        """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Trafikverket"))
                .andExpect(jsonPath("$.roadOwner").value("STATE"))
                .andExpect(jsonPath("$.roadNumber").value("E20"));
    }

    @Test
    void theMunicipalityHasNoRoad() throws Exception {
        when(service.recipient(57.7, 11.9, Category.PARKS))
                .thenReturn(new RecipientResponse("Göteborg", null, null));

        lookup(
                        "{\"latitude\": 57.7, \"longitude\": 11.9, \"category\": \"Parker och grönområden\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Göteborg"))
                .andExpect(jsonPath("$.roadOwner").value(nullValue()))
                .andExpect(jsonPath("$.roadNumber").value(nullValue()));
    }

    @Test
    void noMunicipalityAtThePositionIs404() throws Exception {
        when(service.recipient(57.1, 11.58, Category.STREETS))
                .thenThrow(new PositionOutsideMunicipalityException(false));

        lookup("{\"latitude\": 57.1, \"longitude\": 11.58, \"category\": \"Gator och vägar\"}")
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Ingen kommun på platsen"))
                .andExpect(
                        jsonPath("$.detail")
                                .value(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.containsString("57"))));
    }

    @Test
    void anInvalidPositionOrCategoryIs400NamingTheFields() throws Exception {
        lookup("{\"latitude\": 91, \"category\": \"Ingen sådan\"}")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Ogiltig begäran"))
                .andExpect(jsonPath("$.fields", contains("category", "latitude", "longitude")));
        verify(service, never()).recipient(anyDouble(), anyDouble(), any());
    }

    @Test
    void aBodyThatIsNotJsonIs400() throws Exception {
        lookup("not json")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ogiltig begäran"));
    }
}
