package se.kommunfix.image;

import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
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
import se.kommunfix.ai.ImageAnalyzer;
import se.kommunfix.ai.MetadataStripper;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredImage;
import se.kommunfix.storage.StoredObject;
import se.kommunfix.user.SecurityConfiguration;

/**
 * POST /api/images/{objectKey}/suggestion ("Kör AI igen") and the 422 for an image with a person or
 * a licence plate. The AI is a stub that never looks at the image: no real image of a person or a
 * plate is ever sent to a provider.
 */
@WebMvcTest(controllers = ImageController.class)
@Import({
    ImageAnalysisService.class,
    ImageSuggestionRetryEndpointTest.Beans.class,
    SecurityConfiguration.class
})
class ImageSuggestionRetryEndpointTest {

    private static final String KEY = "0b6f6a4e-3c1d-4d9e-9a51-6f0c2b7d8e11";
    private static final String REJECTED = "Bilden visar en person eller en registreringsskylt";

    /** The stub's answer for the next call. */
    static final class StubAnalyzer implements ImageAnalyzer {
        Optional<CaseSuggestion> answer = Optional.empty();

        @Override
        public Optional<CaseSuggestion> analyze(byte[] image, String contentType) {
            return answer;
        }
    }

    @TestConfiguration
    static class Beans {
        @Bean
        StubAnalyzer analyzer() {
            return new StubAnalyzer();
        }

        @Bean
        CaseSuggestionService caseSuggestionService(StubAnalyzer analyzer) {
            return new CaseSuggestionService(analyzer, new MetadataStripper());
        }

        @Bean
        StorageService storageService() {
            return mock(StorageService.class);
        }

        @Bean
        MetadataService metadataService() {
            return new MetadataService();
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private StubAnalyzer analyzer;
    @Autowired private StorageService storage;

    @BeforeEach
    void setUp() {
        reset(storage);
        analyzer.answer = Optional.empty();
        byte[] jpeg = ImageAnalyzeControllerTest.fixture("/metadata/jpeg-without-exif.jpg");
        when(storage.open(KEY))
                .thenAnswer(call ->
                        Optional.of(new StoredObject(new ByteArrayInputStream(jpeg), jpeg.length)));
        when(storage.store(any(), anyString()))
                .thenReturn(new StoredImage(KEY, "kommunfix-images", "image/jpeg", 1));
    }

    private static Optional<CaseSuggestion> suggestion(boolean face, boolean plate) {
        return Optional.of(
                new CaseSuggestion(
                        "Klotter på elskåp",
                        "Klotter på ett grått elskåp.",
                        Category.GRAFFITI,
                        true,
                        face,
                        plate));
    }

    private ResultActions retry(String key) throws Exception {
        return mvc.perform(post("/api/images/" + key + "/suggestion"));
    }

    private ResultActions upload() throws Exception {
        byte[] jpeg = ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg");
        return mvc.perform(
                multipart("/api/images/analyze")
                        .file(new MockMultipartFile("file", "IMG.jpg", "image/jpeg", jpeg)));
    }

    @Test
    void retryReturnsTheNewSuggestion() throws Exception {
        analyzer.answer = suggestion(false, false);

        retry(KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suggestion.title").value("Klotter på elskåp"))
                .andExpect(
                        jsonPath("$.suggestion.description").value("Klotter på ett grått elskåp."))
                .andExpect(jsonPath("$.suggestion.category").value("Klotter och skadegörelse"))
                .andExpect(jsonPath("$.suggestion.isIssue").value(true))
                .andExpect(jsonPath("$.suggestion", not(hasKey("containsFace"))))
                .andExpect(jsonPath("$.suggestion", not(hasKey("containsLicensePlate"))));
        verify(storage, never()).store(any(), anyString());
    }

    @Test
    void retryWithoutAnAnswerGivesANullSuggestion() throws Exception {
        retry(KEY)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasKey("suggestion")))
                .andExpect(jsonPath("$.suggestion").value(nullValue()));
        verify(storage, never()).delete(anyString());
    }

    @Test
    void retryThatSeesAPersonIs422AndDeletesTheImage() throws Exception {
        analyzer.answer = suggestion(true, false);

        retry(KEY)
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.title").value(REJECTED))
                .andExpect(jsonPath("$.status").value(422))
                .andExpect(jsonPath("$.suggestion").doesNotExist());
        verify(storage).delete(KEY);
    }

    @Test
    void retryThatSeesALicencePlateIs422AndDeletesTheImage() throws Exception {
        analyzer.answer = suggestion(false, true);

        retry(KEY).andExpect(status().isUnprocessableContent());
        verify(storage).delete(KEY);
    }

    @Test
    void anUploadWithAPersonIs422AndNothingIsStored() throws Exception {
        analyzer.answer = suggestion(true, false);

        upload().andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.title").value(REJECTED))
                .andExpect(jsonPath("$.objectKey").doesNotExist());
        verify(storage, never()).store(any(), anyString());
    }

    @Test
    void anUploadWithALicencePlateIs422AndNothingIsStored() throws Exception {
        analyzer.answer = suggestion(false, true);

        upload().andExpect(status().isUnprocessableContent());
        verify(storage, never()).store(any(), anyString());
    }

    @Test
    void anUploadWithNeitherIsStoredAsBefore() throws Exception {
        analyzer.answer = suggestion(false, false);

        upload().andExpect(status().isOk())
                .andExpect(jsonPath("$.objectKey").value(KEY))
                .andExpect(jsonPath("$.suggestion.title").value("Klotter på elskåp"));
    }

    @Test
    void retryWithAKeyThatIsNotAUuidIs400() throws Exception {
        retry("not-a-key").andExpect(status().isBadRequest());
        verify(storage, never()).open(anyString());
    }

    @Test
    void retryOnAMissingImageIs404() throws Exception {
        String missing = "1b6f6a4e-3c1d-4d9e-9a51-6f0c2b7d8e11";
        when(storage.open(missing)).thenReturn(Optional.empty());

        retry(missing).andExpect(status().isNotFound());
    }
}
