package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.closeTo;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.exif.GpsDirectory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.ai.Category;
import se.kommunfix.ai.FakeImageAnalyzer;
import se.kommunfix.ai.ImageAnalyzer;
import se.kommunfix.ai.MetadataStripper;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageProperties;
import se.kommunfix.storage.StorageService;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** The "suggestion" field of POST /api/images/analyze, with a controllable analyzer. */
@WebMvcTest(controllers = ImageController.class)
@Import({ImageAnalysisService.class, ImageSuggestionEndpointTest.Beans.class})
class ImageSuggestionEndpointTest {

    /** Analyzer whose behaviour each test sets; records what it receives. */
    static final class ControllableAnalyzer implements ImageAnalyzer {
        ImageAnalyzer delegate = new FakeImageAnalyzer();
        final List<byte[]> received = new ArrayList<>();

        @Override
        public Optional<CaseSuggestion> analyze(byte[] image, String contentType) {
            received.add(image);
            return delegate.analyze(image, contentType);
        }
    }

    @TestConfiguration
    static class Beans {
        @Bean
        ControllableAnalyzer analyzer() {
            return new ControllableAnalyzer();
        }

        @Bean
        CaseSuggestionService caseSuggestionService(ControllableAnalyzer analyzer) {
            return new CaseSuggestionService(analyzer, new MetadataStripper());
        }

        @Bean
        StorageService storageService() {
            return new StorageService(
                    mock(S3Client.class),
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
    @Autowired private ControllableAnalyzer analyzer;

    @BeforeEach
    void reset() {
        analyzer.delegate = new FakeImageAnalyzer();
        analyzer.received.clear();
    }

    private ResultActions upload(String filename, String contentType, byte[] bytes)
            throws Exception {
        return mvc.perform(
                multipart("/api/images/analyze")
                        .file(new MockMultipartFile("file", filename, contentType, bytes)));
    }

    private static byte[] jpegWithGps() {
        return ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg");
    }

    @Test
    void fillsTheSuggestionFromTheAnalyzer() throws Exception {
        analyzer.delegate =
                (image, type) ->
                        Optional.of(
                                new CaseSuggestion(
                                        "Trasig gatlykta",
                                        "Lyktan lyser inte.",
                                        Category.STREET_LIGHTING,
                                        true));

        upload("IMG.jpg", "image/jpeg", jpegWithGps())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latitude").value(closeTo(57.7066, 1e-6)))
                .andExpect(jsonPath("$.suggestion.title").value("Trasig gatlykta"))
                .andExpect(jsonPath("$.suggestion.description").value("Lyktan lyser inte."))
                .andExpect(jsonPath("$.suggestion.category").value("Gatubelysning"))
                .andExpect(jsonPath("$.suggestion.isIssue").value(true));
    }

    @Test
    void withoutARealAiTheDeterministicFallbackIsReturned() throws Exception {
        upload("IMG.jpg", "image/jpeg", jpegWithGps())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion.category").value("Övrigt"))
                .andExpect(jsonPath("$.suggestion.isIssue").value(true));
    }

    @Test
    void analyzerFailureGivesNullSuggestionNot500() throws Exception {
        analyzer.delegate =
                (image, type) -> {
                    throw new IllegalStateException("provider down");
                };

        upload("IMG.jpg", "image/jpeg", jpegWithGps())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.objectKey").isString())
                .andExpect(jsonPath("$", hasKey("suggestion")))
                .andExpect(jsonPath("$.suggestion").value(nullValue()));
    }

    @Test
    void noUsableAnswerGivesNullSuggestion() throws Exception {
        analyzer.delegate = (image, type) -> Optional.empty();

        upload("IMG.jpg", "image/jpeg", jpegWithGps())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion").value(nullValue()));
    }

    @Test
    void theAnalyzerNeverReceivesGps() throws Exception {
        upload("IMG.jpg", "image/jpeg", jpegWithGps()).andExpect(status().isOk());

        assertThat(analyzer.received).hasSize(1);
        assertThat(
                        ImageMetadataReader.readMetadata(
                                        new ByteArrayInputStream(analyzer.received.get(0)))
                                .getFirstDirectoryOfType(GpsDirectory.class))
                .isNull();
    }

    @Test
    void heicIsStoredAndItsAiCopyIsSentWithoutGps() throws Exception {
        upload(
                        "IMG.heic",
                        "image/heic",
                        ImageAnalyzeControllerTest.fixture("/metadata/heic-with-gps.heic"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contentType").value("image/heic"))
                .andExpect(jsonPath("$.latitude").value(closeTo(57.7066, 1e-6)))
                .andExpect(jsonPath("$.suggestion.category").value("Övrigt"));
        assertThat(analyzer.received).hasSize(1);
        assertThat(
                        ImageMetadataReader.readMetadata(
                                        new ByteArrayInputStream(analyzer.received.get(0)))
                                .getFirstDirectoryOfType(GpsDirectory.class))
                .isNull();
    }

    @Test
    void invalidImagesNeverReachTheAnalyzer() throws Exception {
        upload("x.png", "image/png", "<html>".getBytes(StandardCharsets.UTF_8))
                .andExpect(status().isBadRequest());
        assertThat(analyzer.received).isEmpty();
    }
}
