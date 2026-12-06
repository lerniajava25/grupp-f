package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The OpenAPI document (springdoc) describes POST /api/images/analyze for Swagger UI. */
@SpringBootTest
@AutoConfigureMockMvc
class ImageApiDocumentationTest {

    @Autowired private MockMvc mockMvc;

    private JsonNode doc;

    @BeforeEach
    void loadDoc() throws Exception {
        String json =
                mockMvc.perform(get("/v3/api-docs"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        doc = JsonMapper.builder().build().readTree(json);
    }

    private JsonNode analyze() {
        return doc.path("paths").path("/api/images/analyze").path("post");
    }

    private JsonNode schema(String name) {
        return doc.path("components").path("schemas").path(name);
    }

    private static List<String> texts(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(value -> values.add(value.asString()));
        return values;
    }

    @Test
    void listsTheEndpointWithAMultipartFileUpload() {
        assertThat(analyze().isMissingNode()).as("POST /api/images/analyze").isFalse();
        JsonNode form = analyze().path("requestBody").path("content").path("multipart/form-data");
        JsonNode schema = form.path("schema");
        assertThat(schema.path("properties").path("file").path("type").asString())
                .isEqualTo("string");
        assertThat(schema.path("properties").path("file").path("format").asString())
                .isEqualTo("binary");
        assertThat(texts(schema.path("required"))).contains("file");
        assertThat(analyze().path("summary").asString()).isNotBlank();
    }

    @Test
    void documentsTheSuccessResponse() {
        JsonNode ok =
                analyze().path("responses").path("200").path("content").path("application/json");
        assertThat(ok.path("schema").path("$ref").asString()).endsWith("/ImageAnalysisResponse");
        assertThat(schema("ImageAnalysisResponse").path("properties").propertyNames())
                .contains(
                        "objectKey",
                        "contentType",
                        "size",
                        "latitude",
                        "longitude",
                        "capturedAt",
                        "orientation",
                        "suggestion");
        JsonNode category = schema("CaseSuggestion").path("properties").path("category");
        assertThat(texts(category.path("enum"))).contains("Gatubelysning", "Övrigt");
    }

    @Test
    void documentsTheErrorsAsProblemDetails() {
        for (String code : List.of("400", "413")) {
            JsonNode problem =
                    analyze()
                            .path("responses")
                            .path(code)
                            .path("content")
                            .path("application/problem+json");
            assertThat(problem.isMissingNode()).as("problem+json for %s", code).isFalse();
            assertThat(analyze().path("responses").path(code).path("description").asString())
                    .isNotBlank();
        }
    }

    @Test
    void swaggerUiIsServed() throws Exception {
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().is3xxRedirection());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
