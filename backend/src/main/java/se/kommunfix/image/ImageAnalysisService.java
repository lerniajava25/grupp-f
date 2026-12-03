package se.kommunfix.image;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.metadata.ImageMetadata;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredImage;

/**
 * Analyses an uploaded image: reads its metadata, stores it privately and asks the AI for a
 * suggestion. The AI never gets GPS or other metadata, and an AI failure only means {@code
 * suggestion: null}, never an error response.
 */
@Service
public class ImageAnalysisService {

    private final MetadataService metadataService;
    private final StorageService storageService;
    private final ObjectProvider<CaseSuggestionService> suggestions;

    public ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions) {
        this.metadataService = metadataService;
        this.storageService = storageService;
        this.suggestions = suggestions;
    }

    /**
     * @throws se.kommunfix.storage.InvalidImageException if the file is not an accepted image
     */
    public ImageAnalysisResponse analyze(byte[] bytes, String contentType) {
        ImageMetadata metadata = metadataService.extract(bytes);
        StoredImage stored = storageService.store(bytes, contentType);
        return new ImageAnalysisResponse(
                stored.objectKey(),
                stored.contentType(),
                stored.size(),
                metadata.latitude().orElse(null),
                metadata.longitude().orElse(null),
                metadata.capturedAt().orElse(null),
                metadata.orientation().orElse(null),
                suggestion(bytes, stored.contentType()));
    }

    /**
     * Only the stored (validated) image and its detected type go to the AI, never the metadata.
     * Without an AI service, or when it fails, there is no suggestion.
     */
    private CaseSuggestion suggestion(byte[] bytes, String contentType) {
        CaseSuggestionService service = suggestions.getIfAvailable();
        if (service == null) {
            return null;
        }
        try {
            return service.suggest(bytes, contentType).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
