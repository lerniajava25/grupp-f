package se.kommunfix.image;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.imaging.JpegNormalizer;
import se.kommunfix.imaging.NormalizedImage;
import se.kommunfix.imaging.UnreadableImageException;
import se.kommunfix.metadata.ImageMetadata;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.ImageType;
import se.kommunfix.storage.ImageValidator;
import se.kommunfix.storage.InvalidImageException;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredImage;
import se.kommunfix.storage.StoredObject;

/**
 * Analyses an uploaded image. The original is never stored (GDPR data minimisation):
 *
 * <ol>
 *   <li>validate the upload (JPEG, PNG or WebP by signature, at most 10 MB; HEIC is rejected),
 *   <li>read EXIF/GPS from the upload (returned to the client, never stored with the image),
 *   <li>convert it to an upright JPEG of at most 2560 px, quality 0.88, without any metadata
 *       ({@link JpegNormalizer#forStorage()}), and store only that JPEG,
 *   <li>make the AI copy from the stored JPEG; the AI never gets GPS or other metadata.
 * </ol>
 *
 * An AI failure only means {@code suggestion: null}, never an error response.
 */
@Service
public class ImageAnalysisService {

    private static final Logger LOG = LoggerFactory.getLogger(ImageAnalysisService.class);

    private final MetadataService metadataService;
    private final StorageService storageService;
    private final ObjectProvider<CaseSuggestionService> suggestions;
    private final ImageValidator validator = new ImageValidator();
    private final JpegNormalizer normalizer = JpegNormalizer.forStorage();

    public ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions) {
        this.metadataService = metadataService;
        this.storageService = storageService;
        this.suggestions = suggestions;
    }

    /**
     * @throws InvalidImageException if the file is not an accepted image or cannot be decoded
     */
    public ImageAnalysisResponse analyze(byte[] bytes, String contentType) {
        ImageType type = validator.validate(bytes, contentType);
        ImageMetadata metadata = metadataService.extract(bytes);
        NormalizedImage normalized = normalize(bytes, type);
        StoredImage stored = storageService.store(normalized.jpeg(), NormalizedImage.CONTENT_TYPE);
        LOG.info(
                "Stored image: {} {}x{} -> JPEG {}x{}, {} bytes (original not stored)",
                type.contentType(),
                normalized.sourceWidth(),
                normalized.sourceHeight(),
                normalized.width(),
                normalized.height(),
                stored.size());
        return new ImageAnalysisResponse(
                stored.objectKey(),
                stored.contentType(),
                stored.size(),
                metadata.latitude().orElse(null),
                metadata.longitude().orElse(null),
                metadata.capturedAt().orElse(null),
                metadata.orientation().orElse(null),
                suggestion(normalized.jpeg(), stored.contentType()));
    }

    /**
     * Opens the stored JPEG with this key. The key is checked before anything is sent to storage.
     *
     * @throws InvalidImageKeyException if the key is not a canonical UUID
     * @throws ImageNotFoundException if there is no such image
     * @throws se.kommunfix.storage.StorageUnavailableException if Garage fails
     */
    public StoredObject open(String objectKey) {
        if (!StorageService.isObjectKey(objectKey)) {
            throw new InvalidImageKeyException();
        }
        return storageService.open(objectKey).orElseThrow(ImageNotFoundException::new);
    }

    private NormalizedImage normalize(byte[] bytes, ImageType type) {
        try {
            return normalizer.normalize(bytes, type.contentType());
        } catch (UnreadableImageException e) {
            LOG.warn("Upload rejected: {} {}", type.contentType(), e.getMessage());
            throw new InvalidImageException(
                    InvalidImageException.Reason.UNREADABLE,
                    "The image could not be read. Save it again as JPEG and try once more.");
        }
    }

    /**
     * Only the stored JPEG goes to the AI service (which makes a smaller copy), never the metadata.
     * Without an AI service, or when it fails, there is no suggestion.
     */
    private CaseSuggestion suggestion(byte[] storedJpeg, String contentType) {
        CaseSuggestionService service = suggestions.getIfAvailable();
        if (service == null) {
            return null;
        }
        try {
            return service.suggest(storedJpeg, contentType).orElse(null);
        } catch (RuntimeException e) {
            return null;
        }
    }
}
