package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.ai.Category;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredObject;

/** "Kör AI igen" is refused for an image that already belongs to a case; it is never deleted. */
class ImageRetryInUseServiceTest {

    private static final String KEY = "00000000-0000-4000-8000-000000000001";

    private final StorageService storage = mock(StorageService.class);
    private final CaseSuggestionService suggestions = mock(CaseSuggestionService.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<CaseSuggestionService> provider = mock(ObjectProvider.class);

    private ImageAnalysisService serviceWhere(boolean belongsToACase) {
        when(provider.getIfAvailable()).thenReturn(suggestions);
        when(suggestions.suggest(any(), any()))
                .thenReturn(
                        Optional.of(
                                new CaseSuggestion(
                                        "Person",
                                        "En person.",
                                        Category.OTHER,
                                        true,
                                        true,
                                        false)));
        when(storage.open(KEY))
                .thenAnswer(call ->
                        Optional.of(new StoredObject(new ByteArrayInputStream(new byte[] {1}), 1)));
        return new ImageAnalysisService(
                new MetadataService(), storage, provider, key -> belongsToACase);
    }

    @Test
    void anImageOfACaseIsRefusedBeforeTheAiOrStorageIsAsked() {
        ImageAnalysisService service = serviceWhere(true);

        assertThatThrownBy(() -> service.suggestAgain(KEY)).isInstanceOf(ImageInUseException.class);

        verify(storage, never()).open(anyString());
        verify(storage, never()).delete(anyString());
        verify(suggestions, never()).suggest(any(), any());
    }

    @Test
    void anImageWithoutACaseIsAskedAboutAsBefore() {
        ImageAnalysisService service = serviceWhere(false);

        assertThatThrownBy(() -> service.suggestAgain(KEY))
                .isInstanceOf(ImageRejectedException.class);

        verify(storage).delete(KEY);
    }

    @Test
    void theKeyIsCheckedBeforeTheCases() {
        ImageUse use = mock(ImageUse.class);
        ImageAnalysisService service =
                new ImageAnalysisService(new MetadataService(), storage, provider, use);

        assertThatThrownBy(() -> service.suggestAgain("not-a-key"))
                .isInstanceOf(InvalidImageKeyException.class);

        verify(use, never()).belongsToACase(anyString());
    }
}
