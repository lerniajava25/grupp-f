package se.kommunfix.imaging;

import com.drew.imaging.ImageMetadataReader;
import com.drew.imaging.ImageProcessingException;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;

/**
 * Turns an uploaded JPEG, PNG or WebP into an upright JPEG without any metadata: decodes it
 * (TwelveMonkeys for WebP, pure Java), applies the EXIF orientation, downscales it to at most
 * {@link #maxSide()} px on the longest side (never upscales) and re-encodes it as JPEG at {@link
 * #quality()}. Decoded pixels carry no metadata, and the JPEG is written without any, so the result
 * has no EXIF, GPS or other metadata.
 *
 * <p>Used twice: {@link #forStorage()} makes the only copy that is stored (GDPR data minimisation:
 * originals are never stored), and the AI copy is made from that stored JPEG. HEIC is converted
 * first, by {@link HeicConverter}.
 */
public final class JpegNormalizer {

    /** Longest side of the stored image. */
    public static final int STORED_MAX_SIDE = 2560;

    /** JPEG quality of the stored image. */
    public static final float STORED_JPEG_QUALITY = 0.88f;

    /** Formats that can be decoded. */
    public static final Set<String> CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp");

    private final int maxSide;
    private final float quality;

    public JpegNormalizer(int maxSide, float quality) {
        if (maxSide < 1 || quality <= 0 || quality > 1) {
            throw new IllegalArgumentException("maxSide must be >= 1 and quality in (0, 1]");
        }
        this.maxSide = maxSide;
        this.quality = quality;
    }

    /** The settings for the stored image: at most 2560 px, quality 0.88. */
    public static JpegNormalizer forStorage() {
        return new JpegNormalizer(STORED_MAX_SIDE, STORED_JPEG_QUALITY);
    }

    public int maxSide() {
        return maxSide;
    }

    public float quality() {
        return quality;
    }

    /**
     * Lower-case MIME type without parameters ({@code image/jpg} → {@code image/jpeg}), or null.
     */
    public static String normalise(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return type.equals("image/jpg") ? "image/jpeg" : type;
    }

    /** True for JPEG, PNG and WebP when an ImageIO decoder is available; never for HEIC. */
    public static boolean canDecode(String contentType) {
        String type = normalise(contentType);
        return type != null
                && CONTENT_TYPES.contains(type)
                && ImageIO.getImageReadersByMIMEType(type).hasNext();
    }

    /**
     * @throws UnreadableImageException if the format is not supported or the image cannot be
     *     decoded; the message names the reason, never image data
     */
    public NormalizedImage normalize(byte[] image, String contentType)
            throws UnreadableImageException {
        return normalize(image, contentType, exifOrientation(image));
    }

    /** For a JPEG whose pixels are already upright, whatever its EXIF orientation says. */
    public NormalizedImage normalizeUpright(byte[] jpeg) throws UnreadableImageException {
        return normalize(jpeg, "image/jpeg", 1);
    }

    private NormalizedImage normalize(byte[] image, String contentType, int orientation)
            throws UnreadableImageException {
        String type = normalise(contentType);
        if (image == null || image.length == 0 || type == null) {
            throw new UnreadableImageException("empty image or unknown content type");
        }
        if (!CONTENT_TYPES.contains(type)) {
            throw new UnreadableImageException("unsupported format " + type);
        }
        if (!canDecode(type)) {
            throw new UnreadableImageException("no decoder available for " + type);
        }
        try {
            BufferedImage decoded = decode(image, type);
            BufferedImage upright = scaleAndOrient(decoded, orientation, maxSide);
            return new NormalizedImage(
                    encodeJpeg(upright),
                    upright.getWidth(),
                    upright.getHeight(),
                    decoded.getWidth(),
                    decoded.getHeight());
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            throw new UnreadableImageException(
                    "the image could not be decoded ("
                            + e.getClass().getSimpleName()
                            + ": "
                            + shorten(e.getMessage())
                            + ")");
        }
    }

    private BufferedImage decode(byte[] image, String type) throws IOException {
        try (ImageInputStream in =
                ImageIO.createImageInputStream(new ByteArrayInputStream(image))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByMIMEType(type);
            if (in == null || !readers.hasNext()) {
                throw new IOException("no reader");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, true, true);
                ImageReadParam param = reader.getDefaultReadParam();
                if (type.equals("image/jpeg")) {
                    // Big photos: let the JPEG decoder skip pixels (still >= 2x the target size).
                    int longest = Math.max(reader.getWidth(0), reader.getHeight(0));
                    int step = Math.max(1, longest / (maxSide * 2));
                    param.setSourceSubsampling(step, step, 0, 0);
                }
                BufferedImage decoded = reader.read(0, param);
                if (decoded == null) {
                    throw new IOException("decoder returned no image");
                }
                return decoded;
            } finally {
                reader.dispose();
            }
        }
    }

    /** EXIF orientation 1–8, or 1 if missing, invalid or unreadable. */
    private static int exifOrientation(byte[] image) {
        if (image == null) {
            return 1;
        }
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(image));
            for (ExifIFD0Directory exif : metadata.getDirectoriesOfType(ExifIFD0Directory.class)) {
                Integer value = exif.getInteger(ExifIFD0Directory.TAG_ORIENTATION);
                if (value != null && value >= 1 && value <= 8) {
                    return value;
                }
            }
        } catch (ImageProcessingException | IOException | RuntimeException e) { // unreadable
            return 1;
        }
        return 1;
    }

    /** Downscales (never up) in the stored orientation, then turns it upright exactly. */
    public static BufferedImage scaleAndOrient(BufferedImage source, int orientation, int maxSide) {
        boolean swaps = orientation >= 5;
        double scale =
                Math.min(1.0, (double) maxSide / Math.max(source.getWidth(), source.getHeight()));
        int width = Math.max(1, (int) Math.round(source.getWidth() * scale));
        int height = Math.max(1, (int) Math.round(source.getHeight() * scale));
        BufferedImage scaled = resize(source, width, height);
        if (orientation == 1) {
            return scaled;
        }
        int w = scaled.getWidth();
        int h = scaled.getHeight();
        AffineTransform transform =
                switch (orientation) {
                    case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0); // mirror horizontally
                    case 3 -> new AffineTransform(-1, 0, 0, -1, w, h); // rotate 180°
                    case 4 -> new AffineTransform(1, 0, 0, -1, 0, h); // mirror vertically
                    case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0); // transpose
                    case 6 -> new AffineTransform(0, 1, -1, 0, h, 0); // rotate 90° clockwise
                    case 7 -> new AffineTransform(0, -1, -1, 0, h, w); // transverse
                    case 8 -> new AffineTransform(0, -1, 1, 0, 0, w); // rotate 90° counter-cw
                    default -> new AffineTransform();
                };
        BufferedImage upright =
                new BufferedImage(swaps ? h : w, swaps ? w : h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = upright.createGraphics();
        try {
            g.drawImage(scaled, transform, null);
        } finally {
            g.dispose();
        }
        return upright;
    }

    /**
     * RGB copy at the given size on a white background (transparent PNG/WebP areas become white).
     * Large reductions are done in halving steps, which keeps fine detail better than one step.
     */
    private static BufferedImage resize(BufferedImage source, int width, int height) {
        BufferedImage current = source;
        int w = source.getWidth();
        int h = source.getHeight();
        do {
            w = w / 2 >= width ? w / 2 : width;
            h = h / 2 >= height ? h / 2 : height;
            BufferedImage step = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = step.createGraphics();
            try {
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, w, h);
                g.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(
                        RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(current, 0, 0, w, h, null);
            } finally {
                g.dispose();
            }
            current = step;
        } while (w != width || h != height);
        return current;
    }

    private byte[] encodeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(image, null, null), param); // no metadata
        } finally {
            writer.dispose();
        }
        return bytes.toByteArray();
    }

    private static String shorten(String message) {
        if (message == null) {
            return "no details";
        }
        String oneLine = message.replaceAll("\\s+", " ").trim();
        return oneLine.length() <= 200 ? oneLine : oneLine.substring(0, 200) + "…";
    }
}
