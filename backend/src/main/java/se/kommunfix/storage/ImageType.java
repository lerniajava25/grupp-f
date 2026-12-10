package se.kommunfix.storage;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Image formats KommunFix accepts. HEIC/HEIF is recognised only to reject it with a helpful message
 * ({@link #isHeic(byte[])}, {@link #isHeicContentType(String)}).
 */
public enum ImageType {
    JPEG("image/jpeg"),
    PNG("image/png"),
    WEBP("image/webp");

    private static final byte[] JPEG_SIGNATURE = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };

    /** ISO-BMFF brands of HEIC images (HEVC-coded HEIF). AVIF ("avif") is deliberately not here. */
    private static final Set<String> HEIC_BRANDS =
            Set.of("heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs");

    /** Generic HEIF brands: only HEIC if a compatible brand says so. */
    private static final Set<String> GENERIC_HEIF_BRANDS = Set.of("mif1", "msf1");

    private final String contentType;

    ImageType(String contentType) {
        this.contentType = contentType;
    }

    /** Canonical MIME type stored with the object. */
    public String contentType() {
        return contentType;
    }

    /** Detects the format from the file signature (magic bytes), never from a name or header. */
    public static Optional<ImageType> detect(byte[] bytes) {
        if (bytes == null) {
            return Optional.empty();
        }
        if (startsWith(bytes, 0, JPEG_SIGNATURE)) {
            return Optional.of(JPEG);
        }
        if (startsWith(bytes, 0, PNG_SIGNATURE)) {
            return Optional.of(PNG);
        }
        if (ascii(bytes, 0, "RIFF") && ascii(bytes, 8, "WEBP")) {
            return Optional.of(WEBP);
        }
        return Optional.empty();
    }

    /** Maps a declared MIME type (e.g. from an upload) to a format; parameters and case ignored. */
    public static Optional<ImageType> fromContentType(String contentType) {
        if (contentType == null) {
            return Optional.empty();
        }
        String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return switch (type) {
            case "image/jpeg", "image/jpg" -> Optional.of(JPEG);
            case "image/png" -> Optional.of(PNG);
            case "image/webp" -> Optional.of(WEBP);
            default -> Optional.empty();
        };
    }

    /** True for a declared HEIC/HEIF MIME type (parameters and case ignored). */
    public static boolean isHeicContentType(String contentType) {
        if (contentType == null) {
            return false;
        }
        String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return type.equals("image/heic") || type.equals("image/heif");
    }

    /**
     * True if the content is a HEIC image (HEVC-coded HEIF), by its ISO-BMFF file type box: [box
     * size]"ftyp"[major brand][minor version][compatible brands...].
     */
    public static boolean isHeic(byte[] bytes) {
        if (bytes == null || bytes.length < 12 || !ascii(bytes, 4, "ftyp")) {
            return false;
        }
        String major = brandAt(bytes, 8);
        if (HEIC_BRANDS.contains(major)) {
            return true;
        }
        if (!GENERIC_HEIF_BRANDS.contains(major)) {
            return false;
        }
        int boxSize =
                ((bytes[0] & 0xFF) << 24)
                        | ((bytes[1] & 0xFF) << 16)
                        | ((bytes[2] & 0xFF) << 8)
                        | (bytes[3] & 0xFF);
        int end = Math.min(boxSize, bytes.length);
        for (int offset = 16; offset + 4 <= end; offset += 4) {
            if (HEIC_BRANDS.contains(brandAt(bytes, offset))) {
                return true;
            }
        }
        return false;
    }

    private static String brandAt(byte[] bytes, int offset) {
        return new String(bytes, offset, 4, StandardCharsets.ISO_8859_1);
    }

    private static boolean ascii(byte[] bytes, int offset, String expected) {
        return startsWith(bytes, offset, expected.getBytes(StandardCharsets.ISO_8859_1));
    }

    private static boolean startsWith(byte[] bytes, int offset, byte[] prefix) {
        return bytes.length >= offset + prefix.length
                && Arrays.equals(bytes, offset, offset + prefix.length, prefix, 0, prefix.length);
    }
}
