package se.kommunfix.ai;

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
import java.util.Optional;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes the AI copy of an uploaded image (the original in storage stays untouched): decodes JPEG,
 * PNG, WebP (TwelveMonkeys, pure Java) and HEIC (NightMonkeys + the system's libheif), turns it
 * upright, downscales it to at most {@link #MAX_SIDE} px on the longest side (never upscales) and
 * re-encodes it as JPEG at quality {@link #JPEG_QUALITY}. Decoded pixels carry no metadata, so the
 * copy has no EXIF/GPS; {@link MetadataStripper} runs on it as a final safety net.
 *
 * <p>Orientation: JPEG, PNG and WebP use the EXIF orientation. HEIC is already turned upright by
 * libheif (HEIF rotation/mirror properties), so its EXIF orientation is ignored, as the HEIF spec
 * requires; applying both would rotate an iPhone photo twice.
 *
 * <p>Never throws. If an image cannot be decoded the reason is logged (never image data) and the
 * result is empty, so the caller returns {@code suggestion: null}.
 */
public final class AiImageConverter {

    public static final int MAX_SIDE = 1600;
    public static final float JPEG_QUALITY = 0.85f;

    private static final Logger LOG = LoggerFactory.getLogger(AiImageConverter.class);

    private final MetadataStripper stripper;

    public AiImageConverter(MetadataStripper stripper) {
        this.stripper = stripper;
    }

    /** True if an ImageIO decoder for this content type is available (HEIC needs libheif). */
    public static boolean canDecode(String contentType) {
        String type = normalise(contentType);
        return type != null && ImageIO.getImageReadersByMIMEType(type).hasNext();
    }

    public Optional<AiImage> convert(byte[] image, String contentType) {
        String type = normalise(contentType);
        if (image == null || image.length == 0 || type == null) {
            LOG.warn("No AI copy: empty image or unknown content type; suggestion will be null");
            return Optional.empty();
        }
        if (!type.equals("image/jpeg")
                && !type.equals("image/png")
                && !type.equals("image/webp")
                && !type.equals("image/heic")) {
            LOG.warn("No AI copy for {}: unsupported format; suggestion will be null", type);
            return Optional.empty();
        }
        if (!canDecode(type)) {
            LOG.warn(
                    "No AI copy for {}: no decoder available{}; suggestion will be null",
                    type,
                    type.equals("image/heic")
                            ? " (HEIC needs libheif + libde265, see README \"HEIC support\")"
                            : "");
            return Optional.empty();
        }
        try {
            BufferedImage decoded = decode(image, type);
            int orientation = type.equals("image/heic") ? 1 : exifOrientation(image);
            BufferedImage upright = scaleAndOrient(decoded, orientation);
            byte[] jpeg = encodeJpeg(upright);
            Optional<byte[]> clean = stripper.strip(jpeg, AiImage.CONTENT_TYPE);
            if (clean.isEmpty()) {
                LOG.warn("No AI copy for {}: the re-encoded JPEG could not be checked", type);
                return Optional.empty();
            }
            LOG.info(
                    "AI copy: {} {}x{} -> JPEG {}x{}, {} bytes",
                    type,
                    decoded.getWidth(),
                    decoded.getHeight(),
                    upright.getWidth(),
                    upright.getHeight(),
                    clean.get().length);
            return Optional.of(new AiImage(clean.get(), upright.getWidth(), upright.getHeight()));
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            LOG.warn(
                    "No AI copy for {}: the image could not be decoded ({}: {}); suggestion will"
                            + " be null",
                    type,
                    e.getClass().getSimpleName(),
                    shorten(e.getMessage()));
            return Optional.empty();
        }
    }

    private static String normalise(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "image/jpg" -> "image/jpeg";
            case "image/heif" -> "image/heic";
            default -> type;
        };
    }

    private static BufferedImage decode(byte[] image, String type) throws IOException {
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
                    int step = Math.max(1, longest / (MAX_SIDE * 2));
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
    static BufferedImage scaleAndOrient(BufferedImage source, int orientation) {
        boolean swaps = orientation >= 5;
        double scale =
                Math.min(1.0, (double) MAX_SIDE / Math.max(source.getWidth(), source.getHeight()));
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

    private static byte[] encodeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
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
