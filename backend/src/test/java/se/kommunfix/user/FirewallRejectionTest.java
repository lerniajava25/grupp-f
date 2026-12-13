package se.kommunfix.user;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import se.kommunfix.health.HealthController;

/**
 * Spring Security's firewall refuses suspicious URLs (encoded slashes, periods, percent signs, null
 * bytes) before any controller runs. The refusal is the same problem response as every other 400,
 * and it never echoes the path: a path is client input.
 */
@WebMvcTest(controllers = HealthController.class)
@Import(SecurityConfiguration.class)
class FirewallRejectionTest {

    @Autowired private MockMvc mvc;

    @ParameterizedTest
    @ValueSource(
            strings = {
                "/api/health%2E%2E%2Fsecret",
                "/api/health%00secret",
                "/api/health%252Esecret",
                "/api/images/secret%2F..%2F"
            })
    void aRefusedUrlIs400ProblemWithoutThePath(String path) throws Exception {
        mvc.perform(get(URI.create(path)))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Ogiltig begäran"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.instance").doesNotExist())
                .andExpect(content().string(not(containsString("secret"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/cases%2F..%2Fsecret", "/api/auth/login%00secret"})
    void aRefusedPostIsTheSameProblem(String path) throws Exception {
        mvc.perform(post(URI.create(path)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Ogiltig begäran"))
                .andExpect(content().string(not(containsString("secret"))));
    }
}
