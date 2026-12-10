package se.kommunfix.ai;

import java.awt.image.BufferedImage;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import se.kommunfix.imaging.JpegNormalizer;
import se.kommunfix.imaging.NormalizedImage;
import se.kommunfix.imaging.UnreadableImageException;

/**
 * Makes the AI copy of the stored image (itself an upright JPEG without metadata, see {@link
 * JpegNormalizer#forStorage()}): at most {@link #MAX_SIDE} px on the longest side (never upscaled),
 * JPEG at quality {@link #JPEG_QUALITY}, decoded from JPEG, PNG or WebP with the EXIF orientation
 * applied. HEIC is not supported. The copy has no EXIF/GPS; {@link MetadataStripper} runs on it as
 * a final safety net.
 *
 * <p>Never throws. If an image cannot be decoded the reason is logged (never image data) and the
 * result is empty, so the caller returns {@code suggestion: null}.
 */
public final class AiImageConverter {

    public static final int MAX_SIDE = 1600;
    public static final float JPEG_QUALITY = 0.85f;

    private static final Logger LOG = LoggerFactory.getLogger(AiImageConverter.class);

    private final MetadataStripper stripper;
    private final JpegNormalizer normalizer = new JpegNormalizer(MAX_SIDE, JPEG_QUALITY);

    public AiImageConverter(MetadataStripper stripper) {
        this.stripper = stripper;
    }

    /** True if this content type can be decoded: JPEG, PNG and WebP, never HEIC. */
    public static boolean canDecode(String contentType) {
        return JpegNormalizer.canDecode(contentType);
    }

    public Optional<AiImage> convert(byte[] image, String contentType) {
        String type = JpegNormalizer.normalise(contentType);
        if (image == null || image.length == 0 || type == null) {
            LOG.warn("No AI copy: empty image or unknown content type; suggestion will be null");
            return Optional.empty();
        }
        if (!JpegNormalizer.CONTENT_TYPES.contains(type)) {
            LOG.warn("No AI copy for {}: unsupported format; suggestion will be null", type);
            return Optional.empty();
        }
        NormalizedImage copy;
        try {
            copy = normalizer.normalize(image, type);
        } catch (UnreadableImageException e) {
            LOG.warn("No AI copy for {}: {}; suggestion will be null", type, e.getMessage());
            return Optional.empty();
        }
        Optional<byte[]> clean = stripper.strip(copy.jpeg(), AiImage.CONTENT_TYPE);
        if (clean.isEmpty()) {
            LOG.warn("No AI copy for {}: the re-encoded JPEG could not be checked", type);
            return Optional.empty();
        }
        LOG.info(
                "AI copy: {} {}x{} -> JPEG {}x{}, {} bytes",
                type,
                copy.sourceWidth(),
                copy.sourceHeight(),
                copy.width(),
                copy.height(),
                clean.get().length);
        return Optional.of(new AiImage(clean.get(), copy.width(), copy.height()));
    }

    /** Downscales (never up) to at most {@link #MAX_SIDE} px, then turns it upright exactly. */
    static BufferedImage scaleAndOrient(BufferedImage source, int orientation) {
        return JpegNormalizer.scaleAndOrient(source, orientation, MAX_SIDE);
    }
}
