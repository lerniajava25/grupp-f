package se.kommunfix.image;

import org.springframework.stereotype.Service;
import se.kommunfix.metadata.ImageMetadata;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredImage;

/**
 * Analyses an uploaded image: reads its metadata, then stores it privately. The AI suggestion comes
 * later; until then it is always null.
 */
@Service
public class ImageAnalysisService {

    private final MetadataService metadataService;
    private final StorageService storageService;

    public ImageAnalysisService(MetadataService metadataService, StorageService storageService) {
        this.metadataService = metadataService;
        this.storageService = storageService;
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
                null);
    }
}
