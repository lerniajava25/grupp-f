package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The OpenAPI document (Swagger UI) describes GET /api/images/{objectKey}. */
@SpringBootTest
@AutoConfigureMockMvc
class ImageViewDocumentationTest {

    @Autowired private MockMvc mockMvc;

    private JsonNode view;

    @BeforeEach
    void loadDoc() throws Exception {
        String json =
                mockMvc.perform(get("/v3/api-docs"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        view =
                JsonMapper.builder()
                        .build()
                        .readTree(json)
                        .path("paths")
                        .path("/api/images/{objectKey}")
                        .path("get");
    }

    @Test
    void documentsTheKeyAsAUuidPathParameter() {
        assertThat(view.isMissingNode()).as("GET /api/images/{objectKey}").isFalse();
        JsonNode parameter = view.path("parameters").get(0);
        assertThat(parameter.path("name").asString()).isEqualTo("objectKey");
        assertThat(parameter.path("in").asString()).isEqualTo("path");
        assertThat(parameter.path("schema").path("format").asString()).isEqualTo("uuid");
    }

    @Test
    void documentsTheJpegAndTheErrors() {
        JsonNode responses = view.path("responses");
        assertThat(responses.path("200").path("content").has("image/jpeg")).isTrue();
        assertThat(
                        responses
                                .path("200")
                                .path("content")
                                .path("image/jpeg")
                                .path("schema")
                                .path("format")
                                .asString())
                .isEqualTo("binary");
        for (String status : new String[] {"400", "404", "502"}) {
            assertThat(responses.path(status).path("content").has("application/problem+json"))
                    .as(status)
                    .isTrue();
        }
        assertThat(view.path("description").asString()).containsIgnoringCase("login");
    }

    @Test
    void theSecurityNotesSayTheEndpointMustBeProtectedWhenLoginArrives() throws Exception {
        java.nio.file.Path fromBackend = java.nio.file.Path.of("../docs/security.md");
        java.nio.file.Path notes =
                java.nio.file.Files.exists(fromBackend)
                        ? fromBackend
                        : java.nio.file.Path.of("docs/security.md");

        assertThat(java.nio.file.Files.readString(notes))
                .contains("GET /api/images/{objectKey}")
                .containsIgnoringCase("must be protected");
    }
}
