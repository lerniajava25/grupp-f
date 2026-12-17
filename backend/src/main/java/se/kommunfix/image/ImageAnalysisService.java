package se.kommunfix.image;

import java.io.IOException;
import java.io.InputStream;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.stereotype.Service;
import se.kommunfix.ai.CaseSuggestion;
import se.kommunfix.ai.CaseSuggestionService;
import se.kommunfix.imaging.HeicConverter;
import se.kommunfix.imaging.HeicConverterUnavailableException;
import se.kommunfix.imaging.JpegNormalizer;
import se.kommunfix.imaging.NormalizedImage;
import se.kommunfix.imaging.UnreadableImageException;
import se.kommunfix.metadata.ImageMetadata;
import se.kommunfix.metadata.MetadataService;
import se.kommunfix.storage.ImageType;
import se.kommunfix.storage.ImageValidator;
import se.kommunfix.storage.InvalidImageException;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StorageUnavailableException;
import se.kommunfix.storage.StoredImage;
import se.kommunfix.storage.StoredObject;

/**
 * Analyses an uploaded image. The original is never stored (GDPR data minimisation):
 *
 * <ol>
 *   <li>validate the upload (JPEG, PNG, WebP or HEIC by signature, at most 10 MB),
 *   <li>read EXIF/GPS from the upload (returned to the client, never stored with the image),
 *   <li>convert HEIC to JPEG ({@link HeicConverter}),
 *   <li>convert it to an upright JPEG of at most 2560 px, quality 0.88, without any metadata
 *       ({@link JpegNormalizer#forStorage()}), and store only that JPEG,
 *   <li>make the AI copy from that JPEG; the AI never gets GPS or other metadata,
 *   <li>store the JPEG, unless the AI saw a recognisable face or a readable licence plate: then
 *       nothing is stored and the upload is refused ({@link ImageRejectedException}).
 * </ol>
 *
 * An AI failure only means {@code suggestion: null}, never an error response and never a rejection.
 * {@link #suggestAgain} asks the AI again about a stored image ("Kör AI igen").
 */
@Service
@Import(ImageConfiguration.class)
public class ImageAnalysisService {

    private static final Logger LOG = LoggerFactory.getLogger(ImageAnalysisService.class);

    private final MetadataService metadataService;
    private final StorageService storageService;
    private final ObjectProvider<CaseSuggestionService> suggestions;
    private final HeicConverter heicConverter;
    private final LocationResolver locations;
    private final ImageUse imageUse;
    private final Clock clock;
    private final ImageValidator validator = new ImageValidator();
    private final JpegNormalizer normalizer = JpegNormalizer.forStorage();

    @Autowired
    ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions,
            HeicConverter heicConverter,
            LocationResolver locations,
            ObjectProvider<ImageUse> imageUse) {
        this(
                metadataService,
                storageService,
                suggestions,
                heicConverter,
                locations,
                imageUse.getIfAvailable(() -> NO_CASES),
                Clock.systemUTC());
    }

    /** Without cases (no image belongs to one): for tests. */
    private static final ImageUse NO_CASES = objectKey -> false;

    /** Default settings, without cases. */
    public ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions) {
        this(metadataService, storageService, suggestions, NO_CASES);
    }

    /** Default settings. */
    public ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions,
            ImageUse imageUse) {
        this(
                metadataService,
                storageService,
                suggestions,
                new HeicConverter(HeicConverter.DEFAULT_COMMAND, HeicConverter.DEFAULT_TIMEOUT),
                new LocationResolver(LocationResolver.DEFAULT_MAX_AGE),
                imageUse,
                Clock.systemUTC());
    }

    /** Without cases, with a fixed converter, resolver and clock: for tests. */
    ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions,
            HeicConverter heicConverter,
            LocationResolver locations,
            Clock clock) {
        this(
                metadataService,
                storageService,
                suggestions,
                heicConverter,
                locations,
                NO_CASES,
                clock);
    }

    ImageAnalysisService(
            MetadataService metadataService,
            StorageService storageService,
            ObjectProvider<CaseSuggestionService> suggestions,
            HeicConverter heicConverter,
            LocationResolver locations,
            ImageUse imageUse,
            Clock clock) {
        this.metadataService = metadataService;
        this.storageService = storageService;
        this.suggestions = suggestions;
        this.heicConverter = heicConverter;
        this.locations = locations;
        this.imageUse = imageUse;
        this.clock = clock;
    }

    /** Without a device position. */
    public ImageAnalysisResponse analyze(byte[] bytes, String contentType) {
        return analyze(bytes, contentType, Optional.empty());
    }

    /**
     * @param device the device's position at the upload, if the client sent it
     * @throws InvalidImageException if the file is not an accepted image or cannot be decoded
     * @throws HeicNotConvertedException if the image is HEIC and cannot be converted right now
     */
    public ImageAnalysisResponse analyze(
            byte[] bytes, String contentType, Optional<DevicePosition> device) {
        Instant uploadedAt = clock.instant();
        boolean heic = ImageType.isHeic(bytes) && bytes.length <= ImageValidator.MAX_SIZE_BYTES;
        String type = heic ? "image/heic" : validate(bytes, contentType).contentType();
        ImageMetadata metadata = metadataService.extract(bytes);
        NormalizedImage normalized = normalize(bytes, type, heic);
        CaseSuggestion suggestion = suggestion(normalized.jpeg(), NormalizedImage.CONTENT_TYPE);
        if (suggestion != null && suggestion.showsPersonOrPlate()) {
            LOG.info("Upload rejected: the AI saw a face or a licence plate; nothing was stored");
            throw new ImageRejectedException();
        }
        StoredImage stored = storageService.store(normalized.jpeg(), NormalizedImage.CONTENT_TYPE);
        LOG.info(
                "Stored image: {} {}x{} -> JPEG {}x{}, {} bytes (original not stored)",
                type,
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
                locations.resolve(metadata, device, uploadedAt),
                suggestion);
    }

    /**
     * Asks the AI again about a stored image ("Kör AI igen"). The AI copy is made again from the
     * stored JPEG: nothing is uploaded or stored. If the AI now sees a recognisable face or a
     * readable licence plate, the stored image is deleted. An image that already belongs to a case
     * is refused before the AI or storage is asked, and is never deleted.
     *
     * @return the new suggestion, or empty if the AI gave no usable answer
     * @throws InvalidImageKeyException if the key is not a canonical UUID
     * @throws ImageInUseException if a case already uses the image
     * @throws ImageNotFoundException if there is no such image
     * @throws ImageRejectedException if the image shows a face or a licence plate (it is deleted)
     * @throws StorageUnavailableException if Garage fails, also when deleting
     */
    public Optional<CaseSuggestion> suggestAgain(String objectKey) {
        if (!StorageService.isObjectKey(objectKey)) {
            throw new InvalidImageKeyException();
        }
        if (imageUse.belongsToACase(objectKey)) {
            throw new ImageInUseException();
        }
        byte[] jpeg = read(open(objectKey));
        CaseSuggestion suggestion = suggestion(jpeg, NormalizedImage.CONTENT_TYPE);
        if (suggestion != null && suggestion.showsPersonOrPlate()) {
            delete(objectKey);
            LOG.info("Stored image rejected: the AI saw a face or a licence plate; it was deleted");
            throw new ImageRejectedException();
        }
        return Optional.ofNullable(suggestion);
    }

    private static byte[] read(StoredObject stored) {
        try (stored;
                InputStream in = stored.content()) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new StorageUnavailableException(e);
        }
    }

    private void delete(String objectKey) {
        try {
            storageService.delete(objectKey);
        } catch (RuntimeException e) {
            LOG.error("Could not delete a rejected image ({})", e.getClass().getSimpleName());
            throw new StorageUnavailableException(e);
        }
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

    /**
     * Validates everything but HEIC. iOS may convert a photo to JPEG and still call it HEIC, so
     * then only the content counts.
     */
    private ImageType validate(byte[] bytes, String contentType) {
        if (bytes.length == 0
                || bytes.length > ImageValidator.MAX_SIZE_BYTES
                || !ImageType.isHeicContentType(contentType)) {
            return validator.validate(bytes, contentType);
        }
        return ImageType.detect(bytes).orElseThrow(ImageAnalysisService::unreadable);
    }

    private NormalizedImage normalize(byte[] bytes, String type, boolean heic) {
        try {
            return heic
                    ? normalizer.normalizeUpright(heicConverter.toJpeg(bytes))
                    : normalizer.normalize(bytes, type);
        } catch (UnreadableImageException e) {
            LOG.warn("Upload rejected: {} {}", type, e.getMessage());
            throw unreadable();
        } catch (HeicConverterUnavailableException e) {
            LOG.error("HEIC upload failed: {}", e.getMessage());
            throw new HeicNotConvertedException();
        }
    }

    private static InvalidImageException unreadable() {
        return new InvalidImageException(
                InvalidImageException.Reason.UNREADABLE,
                "The image could not be read. Save it again as JPEG and try once more.");
    }

    /**
     * Only the normalised JPEG goes to the AI service (which makes a smaller copy), never the
     * metadata. Without an AI service, or when it fails, there is no suggestion.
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
