package se.kommunfix.municipality;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import se.kommunfix.user.SecurityConfiguration;

/** POST /api/municipalities/lookup over MockMvc; {@link MunicipalityService} is a mock. */
@WebMvcTest(controllers = MunicipalityController.class)
@Import(SecurityConfiguration.class)
class MunicipalityControllerTest {

    private static final String URL = "/api/municipalities/lookup";

    @Autowired private MockMvc mvc;
    @MockitoBean private MunicipalityService service;

    private ResultActions lookup(String json) throws Exception {
        return mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static void problem(ResultActions result, int status, String title) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").isString())
                .andExpect(jsonPath("$.instance").value(URL));
    }

    @Test
    void returnsCodeAndName() throws Exception {
        when(service.lookup(57.6953, 11.9922))
                .thenReturn(new MunicipalityResponse("1480", "Göteborg"));

        lookup("{\"latitude\": 57.6953, \"longitude\": 11.9922}")
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value("1480"))
                .andExpect(jsonPath("$.name").value("Göteborg"))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void aPointInNoMunicipalityIs404WithoutThePosition() throws Exception {
        when(service.lookup(56.5, 19.5)).thenThrow(new MunicipalityNotFoundException());

        ResultActions result = lookup("{\"latitude\": 56.5, \"longitude\": 19.5}");

        problem(result, 404, "Ingen kommun på platsen");
        result.andExpect(content().string(not(containsString("56.5"))))
                .andExpect(content().string(not(containsString("19.5"))));
    }

    @ParameterizedTest(name = "{0} gives fields {1}")
    @CsvSource(
            delimiter = '|',
            value = {
                "{\"longitude\": 11.9}|latitude",
                "{\"latitude\": 57.7}|longitude",
                "{}|latitude,longitude",
                "{\"latitude\": null, \"longitude\": 11.9}|latitude",
                "{\"latitude\": 90.000001, \"longitude\": 11.9}|latitude",
                "{\"latitude\": -90.5, \"longitude\": 11.9}|latitude",
                "{\"latitude\": 57.7, \"longitude\": 180.5}|longitude",
                "{\"latitude\": 91, \"longitude\": -181}|latitude,longitude"
            })
    void anInvalidPositionIs400NamingTheFields(String json, String fields) throws Exception {
        ResultActions result = lookup(json);

        problem(result, 400, "Ogiltig position");
        String[] expected = fields.split(",");
        result.andExpect(jsonPath("$.fields.length()").value(expected.length));
        for (int i = 0; i < expected.length; i++) {
            result.andExpect(jsonPath("$.fields[" + i + "]").value(expected[i]));
        }
        verifyNoInteractions(service);
    }

    @Test
    void theLimitsThemselvesAreValid() throws Exception {
        when(service.lookup(anyDouble(), anyDouble()))
                .thenThrow(new MunicipalityNotFoundException());

        lookup("{\"latitude\": -90, \"longitude\": 180}").andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            value = {"not json", "{\"latitude\": \"abc\", \"longitude\": 11.9}", "[]"})
    void anUnreadableBodyIs400(String body) throws Exception {
        problem(lookup(body), 400, "Ogiltig begäran");
        verifyNoInteractions(service);
    }

    @Test
    void anEmptyBodyIs400() throws Exception {
        problem(
                mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)),
                400,
                "Ogiltig begäran");
    }

    @Test
    void getIsNotAllowedSoThePositionNeverGoesInTheUrl() throws Exception {
        mvc.perform(get(URL + "?latitude=57.7&longitude=11.9"))
                .andExpect(status().isMethodNotAllowed());
        verifyNoInteractions(service);
    }
}
