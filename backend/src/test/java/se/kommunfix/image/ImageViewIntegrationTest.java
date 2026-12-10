package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;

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
import tools.jackson.databind.JsonNode;

/** Upload, then view the stored JPEG over real HTTP from a real Garage node. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
class ImageViewIntegrationTest {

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

    private String upload() {
        HttpHeaders partHeaders = new HttpHeaders();
        partHeaders.setContentType(MediaType.IMAGE_JPEG);
        ByteArrayResource resource =
                new ByteArrayResource(
                        ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg")) {
                    @Override
                    public String getFilename() {
                        return "IMG_0001.jpg";
                    }
                };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new HttpEntity<>(resource, partHeaders));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        ResponseEntity<JsonNode> response =
                http.postForEntity(
                        "/api/images/analyze", new HttpEntity<>(body, headers), JsonNode.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return response.getBody().get("objectKey").asString();
    }

    @Test
    void returnsExactlyTheStoredJpeg() {
        String key = upload();
        byte[] stored =
                s3.getObjectAsBytes(b -> b.bucket(GarageTestContainer.BUCKET).key(key))
                        .asByteArray();

        ResponseEntity<byte[]> response = http.getForEntity("/api/images/" + key, byte[].class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_JPEG);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("private");
        assertThat(response.getBody()).isEqualTo(stored);
    }

    @Test
    void anUnknownKeyIs404FromGarage() {
        ResponseEntity<String> response =
                http.getForEntity("/api/images/" + UUID.randomUUID(), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }
}
