package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.ai.ImageAnalyzer;
import se.kommunfix.ai.MetadataStripper;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.user.SecurityConfiguration;

/** POST /api/images/{objectKey}/suggestion for an image that already belongs to a case: 409. */
@WebMvcTest(controllers = ImageController.class)
@Import({
    ImageAnalysisService.class,
    ImageRetryInUseEndpointTest.Beans.class,
    SecurityConfiguration.class
})
class ImageRetryInUseEndpointTest {

    private static final String KEY = "00000000-0000-4000-8000-000000000001";

    @TestConfiguration
    static class Beans {
        final List<byte[]> askedAi = new ArrayList<>();

        @Bean
        ImageAnalyzer analyzer() {
            return (image, type) -> {
                askedAi.add(image);
                return Optional.empty();
            };
        }

        @Bean
        CaseSuggestionService caseSuggestionService(ImageAnalyzer analyzer) {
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

        /** Every image belongs to a case. */
        @Bean
        ImageUse imageUse() {
            return key -> true;
        }
    }

    @Autowired private MockMvc mvc;
    @Autowired private StorageService storage;
    @Autowired private Beans beans;

    @Test
    void anImageOfACaseIs409AndIsNeverDeletedOrSentToTheAi() throws Exception {
        mvc.perform(post("/api/images/" + KEY + "/suggestion"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(jsonPath("$.title").value("Bilden hör redan till ett ärende"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.suggestion").doesNotExist());

        verify(storage, never()).open(anyString());
        verify(storage, never()).delete(anyString());
        assertThat(beans.askedAi).isEmpty();
    }
}
