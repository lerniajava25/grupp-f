package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.net.URI;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageProperties;
import se.kommunfix.storage.StorageService;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/** Only the normalised JPEG is stored, and the AI copy is made from exactly that JPEG. */
class ImageAnalysisServiceTest {

    private final S3Client s3 = mock(S3Client.class);
    private final CaseSuggestionService suggestions = mock(CaseSuggestionService.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<CaseSuggestionService> provider = mock(ObjectProvider.class);

    private final ImageAnalysisService service =
            new ImageAnalysisService(
                    new MetadataService(),
                    new StorageService(
                            s3,
                            mock(S3Presigner.class),
                            new StorageProperties(
                                    URI.create("http://localhost:3900"),
                                    "garage",
                                    "kommunfix-images",
                                    "k",
                                    "s",
                                    true,
                                    null)),
                    provider);

    @SuppressWarnings("unchecked")
    private byte[] storedBytes() throws Exception {
        ArgumentCaptor<RequestBody> body = ArgumentCaptor.forClass(RequestBody.class);
        verify(s3).putObject(any(Consumer.class), body.capture());
        try (InputStream in = body.getValue().contentStreamProvider().newStream()) {
            return in.readAllBytes();
        }
    }

    @Test
    void theAiCopyIsMadeFromTheStoredJpegNotFromTheUpload() throws Exception {
        when(provider.getIfAvailable()).thenReturn(suggestions);
        when(suggestions.suggest(any(), any())).thenReturn(Optional.empty());
        byte[] upload = ImageAnalyzeControllerTest.fixture("/ai-image/webp-with-gps.webp");

        ImageAnalysisResponse response = service.analyze(upload, "image/webp");

        byte[] stored = storedBytes();
        verify(suggestions).suggest(eq(stored), eq("image/jpeg"));
        assertThat(response.contentType()).isEqualTo("image/jpeg");
        assertThat(response.size()).isEqualTo(stored.length);
    }

    @Test
    void theStoredObjectIsDeclaredAsJpeg() throws Exception {
        service.analyze(
                ImageAnalyzeControllerTest.fixture("/metadata/png-without-exif.png"), "image/png");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<PutObjectRequest.Builder>> request =
                ArgumentCaptor.forClass(Consumer.class);
        verify(s3).putObject(request.capture(), any(RequestBody.class));
        PutObjectRequest.Builder builder = PutObjectRequest.builder();
        request.getValue().accept(builder);
        assertThat(builder.build().contentType()).isEqualTo("image/jpeg");
    }
}
