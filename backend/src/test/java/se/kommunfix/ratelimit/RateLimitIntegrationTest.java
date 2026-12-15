package se.kommunfix.ratelimit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The filter in the running application, in front of the real controllers. */
@SpringBootTest(
        properties = {
            "kommunfix.rate-limit.image-analysis-per-minute=2",
            "kommunfix.rate-limit.case-creation-per-minute=2"
        })
@AutoConfigureMockMvc
class RateLimitIntegrationTest {

    @Autowired private MockMvc mvc;

    private static MockHttpServletRequestBuilder createCase(String client) {
        // An empty body is refused with 400 by the case API before anything is stored.
        return post("/api/cases")
                .header("CF-Connecting-IP", client)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}");
    }

    @Test
    void theThirdCaseInAMinuteIsRefused() throws Exception {
        mvc.perform(createCase("198.51.100.1")).andExpect(status().isBadRequest());
        mvc.perform(createCase("198.51.100.1")).andExpect(status().isBadRequest());
        mvc.perform(createCase("198.51.100.1"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string("Retry-After", "60"))
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.title").value("För många försök, vänta en stund"));
        mvc.perform(createCase("198.51.100.2")).andExpect(status().isBadRequest());
    }

    @Test
    void theThirdImageInAMinuteIsRefused() throws Exception {
        for (int i = 0; i < 2; i++) {
            // No file part: 400 from the image API, nothing is stored.
            mvc.perform(multipart("/api/images/analyze").header("CF-Connecting-IP", "198.51.100.3"))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(multipart("/api/images/analyze").header("CF-Connecting-IP", "198.51.100.3"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("För många försök, vänta en stund"));
    }
}
