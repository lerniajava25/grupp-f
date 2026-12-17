package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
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
import se.kommunfix.cases.Case;
import se.kommunfix.cases.CaseRepository;
import se.kommunfix.cases.Reporter;
import software.amazon.awssdk.services.s3.S3Client;
import tools.jackson.databind.JsonNode;

/**
 * "Kör AI igen" on an image that a case already uses: 409, and the image stays in Garage even when
 * the AI would now see a face. Real HTTP, real database, real Garage; the AI is a stub.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureTestRestTemplate
@Testcontainers
class ImageRetryInUseIntegrationTest {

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
    @Autowired private CaseRepository cases;

    private String upload() {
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
                        "/api/images/analyze", new HttpEntity<>(body, headers), JsonNode.class)
                .getBody()
                .get("objectKey")
                .asString();
    }

    @Test
    void anImageThatACaseUsesIsRefusedAndKept() {
        ANSWER.set(Optional.empty());
        String key = upload();
        UUID caseId =
                cases.saveAndFlush(
                                new Case(
                                        "Potthål",
                                        "Ett djupt hål.",
                                        Category.STREETS,
                                        57.7066,
                                        11.9668,
                                        UUID.fromString(key),
                                        null,
                                        new Reporter(
                                                "Anna",
                                                "Andersson",
                                                "anna.andersson@example.se",
                                                null,
                                                null)))
                        .getId();
        ANSWER.set(
                Optional.of(
                        new CaseSuggestion(
                                "Person", "En person.", Category.OTHER, true, true, false)));

        ResponseEntity<JsonNode> response =
                http.postForEntity("/api/images/" + key + "/suggestion", null, JsonNode.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().get("title").asString())
                .isEqualTo("Bilden hör redan till ett ärende");
        assertThat(
                        s3.headObject(b -> b.bucket(GarageTestContainer.BUCKET).key(key))
                                .contentLength())
                .isPositive();
        cases.deleteById(caseId);
    }
}
