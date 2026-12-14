package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.env.Environment;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Swagger describes HEIC, the device position and the location in the response. */
@SpringBootTest
@AutoConfigureMockMvc
class ImageUploadDocumentationTest {

    @Autowired private MockMvc mvc;
    @Autowired private Environment environment;
    private JsonNode doc;
    private JsonNode analyze;

    @BeforeEach
    void loadDoc() throws Exception {
        doc =
                JsonMapper.builder()
                        .build()
                        .readTree(
                                mvc.perform(get("/v3/api-docs"))
                                        .andReturn()
                                        .getResponse()
                                        .getContentAsString());
        analyze = doc.path("paths").path("/api/images/analyze").path("post");
    }

    @Test
    void heicIsAccepted() {
        assertThat(analyze.path("description").asString())
                .contains("HEIC")
                .doesNotContain("HEIC is rejected");
        assertThat(analyze.path("responses").path("503").path("content").propertyNames())
                .contains("application/problem+json");
    }

    @Test
    void thePositionIsSentAsFormFieldsNeverInTheUrl() {
        JsonNode properties =
                analyze.path("requestBody")
                        .path("content")
                        .path("multipart/form-data")
                        .path("schema")
                        .path("properties");
        assertThat(properties.propertyNames())
                .containsExactlyInAnyOrder("file", "latitude", "longitude", "accuracyMeters");
        assertThat(properties.path("latitude").path("type").asString()).isEqualTo("number");
        assertThat(analyze.path("parameters").size()).isZero();
    }

    @Test
    void theLocationSourceIsAnEnum() {
        JsonNode source =
                doc.path("components")
                        .path("schemas")
                        .path("ImageLocation")
                        .path("properties")
                        .path("source");
        assertThat(source.path("enum").toString()).contains("EXIF", "DEVICE", "NONE");
    }

    @Test
    void theDefaultAgeLimitIs15Minutes() {
        assertThat(environment.getProperty("kommunfix.image.device-position-max-age"))
                .isEqualTo("15m");
    }
}
