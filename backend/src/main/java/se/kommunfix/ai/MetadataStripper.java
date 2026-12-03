package se.kommunfix.ai;

import java.io.ByteArrayOutputStream;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Removes metadata before an image is sent to an AI provider: GPS position and other EXIF data are
 * personal data and must never leave the backend. Supports JPEG and PNG; any other format (HEIC,
 * WebP) or a structure it cannot parse gives an empty result, so nothing is sent.
 */
public final class MetadataStripper {

    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };

    /** PNG chunks with metadata or free text. */
    private static final Set<String> PNG_METADATA = Set.of("eXIf", "tEXt", "zTXt", "iTXt", "tIME");

    public Optional<byte[]> strip(byte[] image, String contentType) {
        if (image == null || image.length == 0 || contentType == null) {
            return Optional.empty();
        }
        String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        try {
            return switch (type) {
                case "image/jpeg", "image/jpg" -> stripJpeg(image);
                case "image/png" -> stripPng(image);
                default -> Optional.empty();
            };
        } catch (RuntimeException e) { // malformed structure: send nothing
            return Optional.empty();
        }
    }

    /**
     * Copies all segments up to the image data except APP1 (EXIF, XMP), APP3–APP13 and APP15 (e.g.
     * IPTC) and comments. Keeps APP0 (JFIF), APP2 (ICC colour profile) and APP14 (Adobe colour).
     */
    private static Optional<byte[]> stripJpeg(byte[] b) {
        if (b.length < 4 || (b[0] & 0xFF) != 0xFF || (b[1] & 0xFF) != 0xD8) {
            return Optional.empty();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        out.write(b, 0, 2);
        int pos = 2;
        while (pos + 1 < b.length) {
            if ((b[pos] & 0xFF) != 0xFF) {
                return Optional.empty();
            }
            int marker = b[pos + 1] & 0xFF;
            if (marker == 0xFF) { // fill byte
                pos++;
                continue;
            }
            if (marker == 0xDA) { // start of scan: the rest is image data
                out.write(b, pos, b.length - pos);
                return Optional.of(out.toByteArray());
            }
            if (marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) { // standalone markers
                out.write(b, pos, 2);
                pos += 2;
                continue;
            }
            if (pos + 4 > b.length) {
                return Optional.empty();
            }
            int length = ((b[pos + 2] & 0xFF) << 8) | (b[pos + 3] & 0xFF);
            if (length < 2 || pos + 2 + length > b.length) {
                return Optional.empty();
            }
            boolean metadata =
                    marker == 0xE1
                            || (marker >= 0xE3 && marker <= 0xED)
                            || marker == 0xEF
                            || marker == 0xFE;
            if (!metadata) {
                out.write(b, pos, 2 + length);
            }
            pos += 2 + length;
        }
        return Optional.empty(); // no image data found
    }

    /** Copies all chunks up to and including IEND except metadata and text chunks. */
    private static Optional<byte[]> stripPng(byte[] b) {
        if (b.length < PNG_SIGNATURE.length
                || !java.util.Arrays.equals(b, 0, 8, PNG_SIGNATURE, 0, 8)) {
            return Optional.empty();
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(b.length);
        out.write(b, 0, 8);
        int pos = 8;
        while (pos + 12 <= b.length) {
            long length =
                    ((long) (b[pos] & 0xFF) << 24)
                            | ((b[pos + 1] & 0xFF) << 16)
                            | ((b[pos + 2] & 0xFF) << 8)
                            | (b[pos + 3] & 0xFF);
            if (pos + 12 + length > b.length) {
                return Optional.empty();
            }
            String type = new String(b, pos + 4, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            int chunk = (int) (12 + length);
            if (!PNG_METADATA.contains(type)) {
                out.write(b, pos, chunk);
            }
            pos += chunk;
            if ("IEND".equals(type)) {
                return Optional.of(out.toByteArray());
            }
        }
        return Optional.empty(); // no IEND: truncated
    }
}
