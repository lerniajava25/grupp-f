package se.kommunfix.image;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageProperties;
import se.kommunfix.storage.StorageService;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * GET /api/images/{objectKey}: the stored JPEG is streamed from Garage through the backend. Only
 * the S3 client is a mock; validation and error handling are real.
 */
@WebMvcTest(controllers = ImageController.class)
@Import({ImageAnalysisService.class, ImageViewControllerTest.Beans.class})
class ImageViewControllerTest {

    private static final String KEY = "0f8fad5b-d9cb-469f-a165-70867728950e";
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5};

    @TestConfiguration
    static class Beans {
        @Bean
        S3Client s3Client() {
            return mock(S3Client.class);
        }

        @Bean
        StorageService storageService(S3Client s3) {
            return new StorageService(
                    s3,
                    mock(S3Presigner.class),
                    new StorageProperties(
                            URI.create("http://localhost:3900"),
                            "garage",
                            "kommunfix-images",
                            "k",
                            "s",
                            true,
                            null));
        }

        @Bean
        MetadataService metadataService() {
            return new MetadataService();
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private S3Client s3;

    @BeforeEach
    void resetMock() {
        reset(s3);
        clearInvocations(s3);
    }

    @SuppressWarnings("unchecked")
    private void storedObject(byte[] bytes) {
        when(s3.getObject(any(Consumer.class)))
                .thenAnswer(invocation -> {
                    Consumer<GetObjectRequest.Builder> request = invocation.getArgument(0);
                    GetObjectRequest.Builder builder = GetObjectRequest.builder();
                    request.accept(builder);
                    GetObjectRequest built = builder.build();
                    if (!built.bucket().equals("kommunfix-images") || !built.key().equals(KEY)) {
                        throw NoSuchKeyException.builder().message("no such key").build();
                    }
                    return new ResponseInputStream<>(
                            GetObjectResponse.builder()
                                    .contentType("image/jpeg")
                                    .contentLength((long) bytes.length)
                                    .build(),
                            AbortableInputStream.create(new ByteArrayInputStream(bytes)));
                });
    }

    @SuppressWarnings("unchecked")
    private void garageFails(RuntimeException error) {
        when(s3.getObject(any(Consumer.class))).thenThrow(error);
    }

    private ResultActions view(String key) throws Exception {
        return mvc.perform(get("/api/images/" + key));
    }

    @Test
    void streamsTheStoredJpeg() throws Exception {
        storedObject(JPEG);

        view(KEY)
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.IMAGE_JPEG))
                .andExpect(content().bytes(JPEG))
                .andExpect(header().longValue("Content-Length", JPEG.length));
    }

    @Test
    void isPrivateToTheBrowserAndNeverSniffed() throws Exception {
        storedObject(JPEG);

        view(KEY)
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void aMissingImageIs404() throws Exception {
        storedObject(JPEG);

        view("6f9619ff-8b86-4011-b42d-00cf4fc964ff")
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bilden finns inte"));
    }

    @Test
    void aKeyThatIsNotAUuidIs400AndNeverReachesGarage() throws Exception {
        for (String key :
                List.of(
                        "not-a-uuid",
                        "0F8FAD5B-D9CB-469F-A165-70867728950E",
                        "1-1-1-1-1",
                        "0f8fad5b-d9cb-469f-a165-70867728950e.jpg",
                        "%2E%2E%2Fsecret",
                        "0f8fad5b-d9cb-469f-a165-70867728950e%00")) {
            view(key)
                    .andExpect(status().isBadRequest())
                    .andExpect(
                            content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.title").value("Ogiltig bildnyckel"))
                    .andExpect(content().string(not(containsString("secret"))));
        }
        verifyNoInteractions(s3);
    }

    @Test
    void aGarageErrorIs502WithoutDetails() throws Exception {
        garageFails(
                S3Exception.builder()
                        .statusCode(500)
                        .message("internal error at garage-node-7f3a")
                        .build());

        view(KEY)
                .andExpect(status().isBadGateway())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Bildlagringen svarar inte"))
                .andExpect(content().string(not(containsString("garage-node"))));
    }

    @Test
    void anUnreachableGarageIs502() throws Exception {
        garageFails(
                SdkClientException.create("Unable to execute HTTP request: Connection refused"));

        view(KEY)
                .andExpect(status().isBadGateway())
                .andExpect(content().string(not(containsString("Connection refused"))));
    }
}
