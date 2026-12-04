package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import tools.jackson.databind.JsonNode;

/** The whole flow over real HTTP (Tomcat, multipart limits) against a real Garage node. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
class ImageAnalyzeIntegrationTest {

    @Container static final GarageTestContainer GARAGE = new GarageTestContainer();

    @DynamicPropertySource
    static void storage(DynamicPropertyRegistry registry) {
        registry.add("kommunfix.storage.endpoint", GARAGE::s3Endpoint);
        registry.add("kommunfix.storage.region", () -> "garage");
        registry.add("kommunfix.storage.bucket", () -> GarageTestContainer.BUCKET);
        registry.add("kommunfix.storage.access-key-id", GARAGE::accessKeyId);
        registry.add("kommunfix.storage.secret-access-key", GARAGE::secretAccessKey);
        registry.add("kommunfix.storage.path-style-access", () -> "true");
    }

    @Autowired private TestRestTemplate http;
    @Autowired private S3Client s3;

    private ResponseEntity<JsonNode> upload(String filename, String contentType, byte[] bytes) {
        HttpHeaders partHeaders = new HttpHeaders();
        partHeaders.setContentType(MediaType.parseMediaType(contentType));
        ByteArrayResource resource =
                new ByteArrayResource(bytes) {
                    @Override
                    public String getFilename() {
                        return filename;
                    }
                };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new HttpEntity<>(resource, partHeaders));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return http.postForEntity(
                "/api/images/analyze", new HttpEntity<>(body, headers), JsonNode.class);
    }

    @Test
    void analysesARealImageAndStoresItPrivatelyInGarage() {
        byte[] jpeg = ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg");

        ResponseEntity<JsonNode> response = upload("IMG_0001.jpg", "image/jpeg", jpeg);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        JsonNode json = response.getBody();
        String key = json.get("objectKey").asText();
        assertThat(UUID.fromString(key).toString()).isEqualTo(key);
        assertThat(json.get("contentType").asText()).isEqualTo("image/jpeg");
        assertThat(json.get("size").asLong()).isEqualTo(jpeg.length);
        assertThat(json.get("latitude").asDouble()).isCloseTo(57.7066, within(1e-6));
        assertThat(json.get("longitude").asDouble()).isCloseTo(11.9668, within(1e-6));
        assertThat(json.get("capturedAt").asText()).isEqualTo("2026-11-20T14:30:15");
        assertThat(json.get("orientation").asInt()).isEqualTo(6);
        // No AI provider configured: the deterministic fallback suggestion (FakeImageAnalyzer).
        assertThat(json.get("suggestion").get("category").asText()).isEqualTo("Övrigt");
        assertThat(json.get("suggestion").get("isIssue").asBoolean()).isTrue();

        HeadObjectResponse stored =
                s3.headObject(b -> b.bucket(GarageTestContainer.BUCKET).key(key));
        assertThat(stored.contentType()).isEqualTo("image/jpeg");
        assertThat(stored.contentLength()).isEqualTo(jpeg.length);
    }

    @Test
    void anUploadAboveTenMegabytesGets413OverRealHttp() {
        byte[] jpeg = ImageAnalyzeControllerTest.fixture("/metadata/jpeg-without-exif.jpg");
        byte[] tooLarge = Arrays.copyOf(jpeg, 10 * 1024 * 1024 + 1);

        ResponseEntity<JsonNode> response = upload("big.jpg", "image/jpeg", tooLarge);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(response.getHeaders().getContentType())
                .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody().get("title").asText()).isEqualTo("Bilden är för stor");
    }
}
