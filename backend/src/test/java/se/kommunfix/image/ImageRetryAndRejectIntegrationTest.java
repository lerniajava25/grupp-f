package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.TestRestTemplate;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureTestRestTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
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
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.Category;
import se.kommunfix.ai.ImageAnalyzer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import tools.jackson.databind.JsonNode;

/**
 * "Kör AI igen" and the rejection over real HTTP against a real Garage node: the rejected image is
 * really gone. The AI is a stub that never looks at the image (no image is sent to a provider).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
class ImageRetryAndRejectIntegrationTest {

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

    /** The stub's next answer. */
    static final AtomicReference<Optional<CaseSuggestion>> ANSWER =
            new AtomicReference<>(Optional.empty());

    @TestConfiguration
    static class StubAi {
        @Bean
        @Primary
        ImageAnalyzer imageAnalyzer() {
            return (image, contentType) -> ANSWER.get();
        }
    }

    @Autowired private TestRestTemplate http;
    @Autowired private S3Client s3;

    private static Optional<CaseSuggestion> suggestion(String title, boolean face, boolean plate) {
        return Optional.of(
                new CaseSuggestion(title, "En beskrivning.", Category.OTHER, true, face, plate));
    }

    @BeforeEach
    void noAnswer() {
        ANSWER.set(Optional.empty());
    }

    private ResponseEntity<JsonNode> upload() {
        byte[] jpeg = ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg");
        HttpHeaders partHeaders = new HttpHeaders();
        partHeaders.setContentType(MediaType.IMAGE_JPEG);
        ByteArrayResource resource =
                new ByteArrayResource(jpeg) {
                    @Override
                    public String getFilename() {
                        return "IMG_0001.jpg";
                    }
                };
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", new HttpEntity<>(resource, partHeaders));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.MULTIPART_FORM_DATA);
        return http.postForEntity(
                "/api/images/analyze", new HttpEntity<>(body, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> retry(String key) {
        return http.postForEntity("/api/images/" + key + "/suggestion", null, JsonNode.class);
    }

    private boolean stored(String key) {
        try {
            s3.headObject(b -> b.bucket(GarageTestContainer.BUCKET).key(key));
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        }
    }

    private int objectsInBucket() {
        return s3.listObjectsV2(b -> b.bucket(GarageTestContainer.BUCKET)).keyCount();
    }

    @Test
    void retryGivesANewSuggestionForTheSameStoredImage() {
        String key = upload().getBody().get("objectKey").asString();
        int before = objectsInBucket();
        ANSWER.set(suggestion("Nytt förslag", false, false));

        ResponseEntity<JsonNode> response = retry(key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody().get("suggestion").get("title").asString())
                .isEqualTo("Nytt förslag");
        assertThat(stored(key)).isTrue();
        assertThat(objectsInBucket()).isEqualTo(before);
    }

    @Test
    void retryThatSeesAFaceDeletesTheImageFromGarage() {
        String key = upload().getBody().get("objectKey").asString();
        assertThat(stored(key)).isTrue();
        ANSWER.set(suggestion("Person", true, false));

        ResponseEntity<JsonNode> response = retry(key);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(stored(key)).isFalse();
        assertThatThrownBy(() -> s3.getObject(b -> b.bucket(GarageTestContainer.BUCKET).key(key)))
                .isInstanceOf(NoSuchKeyException.class);
        assertThat(retry(key).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void anUploadWithALicencePlateStoresNothing() {
        int before = objectsInBucket();
        ANSWER.set(suggestion("Bil", false, true));

        ResponseEntity<JsonNode> response = upload();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(response.getHeaders().getContentType().toString())
                .startsWith("application/problem+json");
        assertThat(objectsInBucket()).isEqualTo(before);
    }
}
