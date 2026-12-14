package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/**
 * Behind the HTTPS tunnel the backend gets plain HTTP. Swagger UI calls the URL in the API
 * document, so it must say https there, or the browser blocks the requests as mixed content.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ForwardedHeadersTest {

    @Autowired private MockMvc mvc;

    private String serverUrl(MockHttpServletRequestBuilder request) throws Exception {
        String json =
                mvc.perform(request)
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JsonMapper.builder()
                .build()
                .readTree(json)
                .path("servers")
                .path(0)
                .path("url")
                .asString();
    }

    @Test
    void theApiDocumentUsesHttpsBehindTheTunnelAndHttpWithoutIt() throws Exception {
        assertThat(serverUrl(get("/v3/api-docs").header("X-Forwarded-Proto", "https")))
                .startsWith("https://");
        // Also after an https request: the URL is not cached between requests.
        assertThat(serverUrl(get("/v3/api-docs"))).startsWith("http://");
    }
}
