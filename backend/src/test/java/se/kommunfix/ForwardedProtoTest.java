package se.kommunfix;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Behind the HTTPS tunnel the backend gets plain HTTP with {@code X-Forwarded-Proto: https}. The
 * request must still count as https (server.forward-headers-strategy=framework), so that anything
 * the backend builds from the request, such as a redirect or a link, says https. A test-only
 * endpoint shows the scheme the backend sees.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(ForwardedProtoTest.SchemeEndpoint.class)
class ForwardedProtoTest {

    @TestConfiguration(proxyBeanMethods = false)
    @RestController
    static class SchemeEndpoint {
        @GetMapping("/test-only/scheme")
        String scheme(HttpServletRequest request) {
            return request.getScheme() + " " + request.isSecure();
        }
    }

    @Autowired private MockMvc mvc;

    @Test
    void theRequestIsHttpsBehindTheTunnel() throws Exception {
        mvc.perform(get("/test-only/scheme").header("X-Forwarded-Proto", "https"))
                .andExpect(content().string("https true"));
    }

    @Test
    void theRequestIsHttpWithoutTheHeaderAlsoAfterAnHttpsRequest() throws Exception {
        mvc.perform(get("/test-only/scheme").header("X-Forwarded-Proto", "https"));
        mvc.perform(get("/test-only/scheme")).andExpect(content().string("http false"));
    }
}
