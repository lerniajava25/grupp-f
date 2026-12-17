package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.ai.Category;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StorageUnavailableException;
import se.kommunfix.storage.StoredImage;
import se.kommunfix.storage.StoredObject;

/**
 * "Kör AI igen" on a stored image, and the rejection of images with a recognisable face or a
 * readable licence plate. The AI is a mock: no real image is ever sent to a provider.
 */
class ImagePrivacyAndRetryServiceTest {

    private static final String KEY = "00000000-0000-4000-8000-000000000001";
    private static final byte[] STORED = {(byte) 0xFF, (byte) 0xD8, 1, 2, 3};

    private final StorageService storage = mock(StorageService.class);
    private final CaseSuggestionService suggestions = mock(CaseSuggestionService.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<CaseSuggestionService> provider = mock(ObjectProvider.class);

    private final ImageAnalysisService service =
            new ImageAnalysisService(new MetadataService(), storage, provider);

    private static CaseSuggestion suggestion(boolean face, boolean plate) {
        return new CaseSuggestion(
                "Potthål i körbanan", "Ett hål.", Category.STREETS, true, face, plate);
    }

    @BeforeEach
    void setUp() {
        when(provider.getIfAvailable()).thenReturn(suggestions);
        when(storage.store(any(), anyString()))
                .thenAnswer(call ->
                        new StoredImage(
                                KEY,
                                "kommunfix-images",
                                "image/jpeg",
                                ((byte[]) call.getArgument(0)).length));
        when(storage.open(KEY))
                .thenAnswer(call ->
                        Optional.of(
                                new StoredObject(new ByteArrayInputStream(STORED), STORED.length)));
    }

    private static byte[] upload() {
        return ImageAnalyzeControllerTest.fixture("/metadata/jpeg-with-gps.jpg");
    }

    @Test
    void anImageWithAFaceIsNeverStoredAndIsRejected() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(true, false)));

        assertThatThrownBy(() -> service.analyze(upload(), "image/jpeg"))
                .isInstanceOf(ImageRejectedException.class);

        verify(storage, never()).store(any(), anyString());
    }

    @Test
    void anImageWithALicencePlateIsNeverStoredAndIsRejected() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(false, true)));

        assertThatThrownBy(() -> service.analyze(upload(), "image/jpeg"))
                .isInstanceOf(ImageRejectedException.class);

        verify(storage, never()).store(any(), anyString());
    }

    @Test
    void anImageWithNeitherIsStoredWithItsSuggestion() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(false, false)));

        ImageAnalysisResponse response = service.analyze(upload(), "image/jpeg");

        assertThat(response.objectKey()).isEqualTo(KEY);
        assertThat(response.suggestion().title()).isEqualTo("Potthål i körbanan");
    }

    @Test
    void whenTheAiDoesNotAnswerTheImageIsStoredWithoutASuggestionAsBefore() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.empty());

        ImageAnalysisResponse response = service.analyze(upload(), "image/jpeg");

        assertThat(response.objectKey()).isEqualTo(KEY);
        assertThat(response.suggestion()).isNull();
    }

    @Test
    void retryAsksTheAiAgainWithTheStoredJpegAndStoresNothingNew() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(false, false)));

        Optional<CaseSuggestion> again = service.suggestAgain(KEY);

        assertThat(again).map(CaseSuggestion::title).contains("Potthål i körbanan");
        verify(suggestions).suggest(eq(STORED), eq("image/jpeg"));
        verify(storage, never()).store(any(), anyString());
        verify(storage, never()).delete(anyString());
    }

    @Test
    void retryWithoutAnAnswerGivesNoSuggestionAndKeepsTheImage() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.empty());

        assertThat(service.suggestAgain(KEY)).isEmpty();
        verify(storage, never()).delete(anyString());
    }

    @Test
    void retryWithoutAnAiServiceGivesNoSuggestion() {
        when(provider.getIfAvailable()).thenReturn(null);

        assertThat(service.suggestAgain(KEY)).isEmpty();
    }

    @Test
    void retryThatSeesAFaceDeletesTheStoredImageAndIsRejected() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(true, false)));

        assertThatThrownBy(() -> service.suggestAgain(KEY))
                .isInstanceOf(ImageRejectedException.class);

        verify(storage).delete(KEY);
    }

    @Test
    void retryThatSeesALicencePlateDeletesTheStoredImageAndIsRejected() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(false, true)));

        assertThatThrownBy(() -> service.suggestAgain(KEY))
                .isInstanceOf(ImageRejectedException.class);

        verify(storage).delete(KEY);
    }

    @Test
    void whenTheDeleteFailsTheSuggestionIsNotReturnedEither() {
        when(suggestions.suggest(any(), any())).thenReturn(Optional.of(suggestion(true, false)));
        doThrow(new IllegalStateException("Garage down")).when(storage).delete(KEY);

        assertThatThrownBy(() -> service.suggestAgain(KEY))
                .isInstanceOf(StorageUnavailableException.class);
    }

    @Test
    void retryChecksTheKeyBeforeAskingStorage() {
        assertThatThrownBy(() -> service.suggestAgain("not-a-uuid"))
                .isInstanceOf(InvalidImageKeyException.class);

        verify(storage, never()).open(anyString());
        verify(suggestions, never()).suggest(any(), any());
    }

    @Test
    void retryOnAMissingImageIsNotFound() {
        String missing = "00000000-0000-4000-8000-000000000002";
        when(storage.open(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suggestAgain(missing))
                .isInstanceOf(ImageNotFoundException.class);

        verify(suggestions, never()).suggest(any(), any());
    }
}
