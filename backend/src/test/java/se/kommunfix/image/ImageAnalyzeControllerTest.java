package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.GpsDirectory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.Arrays;
import java.util.function.Consumer;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import se.kommunfix.imaging.JpegNormalizerTest;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageProperties;
import se.kommunfix.storage.StorageService;
import se.kommunfix.user.SecurityConfiguration;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * POST /api/images/analyze through MockMvc with the REAL validation (StorageService) and metadata
 * extraction (MetadataService); only the S3 client is a mock.
 */
@WebMvcTest(controllers = ImageController.class)
@Import({
    ImageAnalysisService.class,
    ImageAnalyzeControllerTest.Beans.class,
    ImageAnalyzeControllerTest.UploadLimitController.class,
    SecurityConfiguration.class
})
class ImageAnalyzeControllerTest {

    private static final String URL = "/api/images/analyze";
    private static final String UUID_PATTERN =
            "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$";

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

        /**
         * The test-only {@code /test/**} path is no real endpoint, so the application's chain
         * denies it. This chain lets it through, with the application's own CSRF rule.
         */
        @Bean
        @Order(Ordered.HIGHEST_PRECEDENCE)
        SecurityFilterChain testOnlyPaths(HttpSecurity http) throws Exception {
            return http.securityMatcher("/test/**")
                    .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                    .csrf(csrf ->
                            csrf.requireCsrfProtectionMatcher(SecurityConfiguration.csrfRequired()))
                    .build();
        }
    }

    /** Spring rejects oversized multipart requests before any controller runs; simulate that. */
    @RestController
    static class UploadLimitController {
        @PostMapping("/test/upload-limit")
        void tooLarge() {
            throw new MaxUploadSizeExceededException(10L * 1024 * 1024);
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private S3Client s3;

    @BeforeEach
    void resetMock() {
        clearInvocations(s3);
    }

    static byte[] fixture(String path) {
        try (InputStream in = ImageAnalyzeControllerTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture " + path);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private ResultActions upload(String field, String filename, String contentType, byte[] bytes)
            throws Exception {
        return mvc.perform(
                multipart(URL).file(new MockMultipartFile(field, filename, contentType, bytes)));
    }

    private static void problem(ResultActions result, int status, String title) throws Exception {
        result.andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.title").value(title))
                .andExpect(jsonPath("$.detail").isString());
    }

    @SuppressWarnings("unchecked")
    private byte[] verifyStoredOnce() throws IOException {
        ArgumentCaptor<RequestBody> body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3, times(1)).putObject(any(Consumer.class), body.capture());
        try (InputStream in = body.getValue().contentStreamProvider().newStream()) {
            return in.readAllBytes();
        }
    }

    // ---------------------------------------------------------------- success

    @Test
    void analysesAJpegWithGps() throws Exception {
        byte[] jpeg = fixture("/metadata/jpeg-with-gps.jpg");

        ResultActions result = upload("file", "IMG_0001.jpg", "image/jpeg", jpeg);
        byte[] stored = verifyStoredOnce();
        result.andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.objectKey").value(matchesPattern(UUID_PATTERN)))
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$.size").value(stored.length))
                .andExpect(jsonPath("$.latitude").value(closeTo(57.7066, 1e-6)))
                .andExpect(jsonPath("$.longitude").value(closeTo(11.9668, 1e-6)))
                .andExpect(jsonPath("$.capturedAt").value("2026-11-20T14:30:15"))
                .andExpect(jsonPath("$.orientation").value(6))
                .andExpect(jsonPath("$", hasKey("suggestion")))
                .andExpect(jsonPath("$.suggestion").value(nullValue()));
    }

    @Test
    void missingMetadataIsNullNotAbsent() throws Exception {
        upload("file", "x.png", "image/png", fixture("/metadata/png-without-exif.png"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentType").value("image/jpeg"))
                .andExpect(jsonPath("$", hasKey("latitude")))
                .andExpect(jsonPath("$.latitude").value(nullValue()))
                .andExpect(jsonPath("$.longitude").value(nullValue()))
                .andExpect(jsonPath("$.capturedAt").value(nullValue()))
                .andExpect(jsonPath("$.orientation").value(nullValue()))
                .andExpect(jsonPath("$.suggestion").value(nullValue()));
        verifyStoredOnce();
    }

    @Test
    void onlyAJpegWithoutExifOrGpsIsStoredNeverTheOriginal() throws Exception {
        byte[] original = fixture("/metadata/jpeg-with-gps.jpg");

        upload("file", "IMG_0001.jpg", "image/jpeg", original).andExpect(status().isOk());

        byte[] stored = verifyStoredOnce();
        assertThat(stored).isNotEqualTo(original);
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(stored));
        assertThat(metadata.getFirstDirectoryOfType(GpsDirectory.class)).isNull();
        assertThat(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class)).isNull();
    }

    @Test
    void aPngIsStoredAsJpeg() throws Exception {
        upload("file", "x.png", "image/png", fixture("/metadata/png-without-exif.png"))
                .andExpect(status().isOk());

        byte[] stored = verifyStoredOnce();
        assertThat(Arrays.copyOf(stored, 3)).containsExactly(0xFF, 0xD8, 0xFF);
        assertThat(ImageIO.read(new ByteArrayInputStream(stored)).getWidth()).isEqualTo(16);
    }

    // ---------------------------------------------------------------- 400

    @Test
    void anImageThatCannotBeDecodedIs400AndIsNeverStored() throws Exception {
        ResultActions result =
                upload("file", "x.jpg", "image/jpeg", JpegNormalizerTest.brokenJpeg());
        problem(result, 400, "Ogiltig bild");
        result.andExpect(jsonPath("$.reason").value("UNREADABLE"));
        verifyNoInteractions(s3);
    }

    @Test
    void missingFilePartIs400() throws Exception {
        problem(
                upload("image", "x.png", "image/png", fixture("/metadata/png-without-exif.png")),
                400,
                "Fil saknas");
        verifyNoInteractions(s3);
    }

    @Test
    void notAMultipartRequestIs400() throws Exception {
        problem(
                mvc.perform(
                        post(URL)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"file\":\"x\"}")),
                400,
                "Fil saknas");
        verifyNoInteractions(s3);
    }

    @Test
    void emptyFileIs400() throws Exception {
        ResultActions result = upload("file", "empty.jpg", "image/jpeg", new byte[0]);
        problem(result, 400, "Ogiltig bild");
        result.andExpect(jsonPath("$.reason").value("EMPTY"));
        verifyNoInteractions(s3);
    }

    @Test
    void unsupportedFormatIs400AndIsNeverStored() throws Exception {
        byte[] gif =
                "GIF89a....................".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        ResultActions result = upload("file", "anna-andersson-hemadress.gif", "image/gif", gif);
        problem(result, 400, "Ogiltig bild");
        result.andExpect(jsonPath("$.reason").value("UNSUPPORTED_TYPE"))
                .andExpect(content().string(not(containsString("anna"))));
        verifyNoInteractions(s3);
    }

    @Test
    void declaredTypeThatDoesNotMatchTheContentIs400() throws Exception {
        ResultActions result =
                upload("file", "x.jpg", "image/jpeg", fixture("/metadata/png-without-exif.png"));
        problem(result, 400, "Ogiltig bild");
        result.andExpect(jsonPath("$.reason").value("CONTENT_MISMATCH"));
        verifyNoInteractions(s3);
    }

    // ---------------------------------------------------------------- 413

    @Test
    void imageLargerThanTenMegabytesIs413() throws Exception {
        byte[] jpeg = fixture("/metadata/jpeg-without-exif.jpg");
        byte[] tooLarge = Arrays.copyOf(jpeg, 10 * 1024 * 1024 + 1);
        ResultActions result = upload("file", "big.jpg", "image/jpeg", tooLarge);
        problem(result, 413, "Bilden är för stor");
        result.andExpect(jsonPath("$.detail").value(containsString("10 MB")));
        verifyNoInteractions(s3);
    }

    @Test
    void multipartUploadLimitIs413() throws Exception {
        problem(mvc.perform(post("/test/upload-limit")), 413, "Bilden är för stor");
    }
}
