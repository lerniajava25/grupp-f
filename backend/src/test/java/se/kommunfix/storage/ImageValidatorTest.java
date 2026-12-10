package se.kommunfix.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ImageValidatorTest {

    private final ImageValidator validator = new ImageValidator();

    // ---------------------------------------------------------------- real file signatures

    static byte[] jpeg() {
        return withPadding(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0});
    }

    static byte[] png() {
        return withPadding(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
    }

    static byte[] webp() {
        return withPadding(ascii("RIFF\u0000\u0000\u0000\u0000WEBPVP8 "));
    }

    /** ISO base media file: [size]"ftyp"[major brand][minor version][compatible brands...]. */
    static byte[] ftyp(String majorBrand, String... compatibleBrands) {
        StringBuilder box =
                new StringBuilder("ftyp").append(majorBrand).append("\u0000\u0000\u0000\u0000");
        for (String brand : compatibleBrands) {
            box.append(brand);
        }
        byte[] body = ascii(box.toString());
        byte[] out = new byte[4 + body.length];
        out[3] = (byte) out.length;
        System.arraycopy(body, 0, out, 4, body.length);
        return withPadding(out);
    }

    static byte[] heic() {
        return ftyp("heic", "mif1", "heic");
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] withPadding(byte[] header) {
        return Arrays.copyOf(header, header.length + 64);
    }

    // ---------------------------------------------------------------- accepted

    @Test
    void acceptsJpegPngAndWebpBySignature() {
        assertThat(validator.validate(jpeg(), "image/jpeg")).isEqualTo(ImageType.JPEG);
        assertThat(validator.validate(png(), "image/png")).isEqualTo(ImageType.PNG);
        assertThat(validator.validate(webp(), "image/webp")).isEqualTo(ImageType.WEBP);
    }

    static final String HEIC_DETAIL =
            "HEIC stöds inte. Spara bilden som JPEG (mobilens webbläsare gör det oftast"
                    + " automatiskt).";

    private void assertHeicRejected(byte[] bytes, String declared) {
        assertThatThrownBy(() -> validator.validate(bytes, declared))
                .isInstanceOf(InvalidImageException.class)
                .hasMessage(HEIC_DETAIL)
                .extracting(e -> ((InvalidImageException) e).reason())
                .isEqualTo(InvalidImageException.Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void rejectsHeicAndHeifWithASwedishHint() {
        assertHeicRejected(heic(), "image/heic");
        assertHeicRejected(ftyp("mif1", "mif1", "heic"), "image/heif");
        assertHeicRejected(ftyp("heix", "mif1"), "image/heic");
        assertHeicRejected(heic(), "image/jpeg");
        assertHeicRejected(jpeg(), "image/heic");
    }

    @Test
    void acceptsCommonContentTypeVariants() {
        assertThat(validator.validate(jpeg(), "image/jpg")).isEqualTo(ImageType.JPEG);
        assertThat(validator.validate(png(), "IMAGE/PNG")).isEqualTo(ImageType.PNG);
        assertThat(validator.validate(png(), "image/png; charset=binary")).isEqualTo(ImageType.PNG);
    }

    @Test
    void acceptsExactlyTenMegabytes() {
        byte[] bytes = Arrays.copyOf(jpeg(), (int) ImageValidator.MAX_SIZE_BYTES);
        assertThat(validator.validate(bytes, "image/jpeg")).isEqualTo(ImageType.JPEG);
    }

    // ---------------------------------------------------------------- rejected

    @Test
    void rejectsFilesLargerThanTenMegabytes() {
        byte[] bytes = Arrays.copyOf(jpeg(), (int) ImageValidator.MAX_SIZE_BYTES + 1);
        assertThatThrownBy(() -> validator.validate(bytes, "image/jpeg"))
                .isInstanceOf(InvalidImageException.class)
                .hasMessageContaining("10 MB")
                .extracting(e -> ((InvalidImageException) e).reason())
                .isEqualTo(InvalidImageException.Reason.TOO_LARGE);
    }

    @Test
    void rejectsEmptyAndMissingFiles() {
        assertReason(new byte[0], "image/png", InvalidImageException.Reason.EMPTY);
        assertReason(null, "image/png", InvalidImageException.Reason.EMPTY);
    }

    @Test
    void rejectsFormatsThatAreNotAllowed() {
        assertReason(
                withPadding(ascii("GIF89a")),
                "image/gif",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
        assertReason(
                withPadding(ascii("%PDF-1.7")),
                "application/pdf",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
        assertReason(
                ftyp("avif", "mif1", "avif"),
                "image/avif",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
        assertReason(
                ftyp("mif1", "mif1", "avif"),
                "image/heif",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void rejectsADisguisedFileBecauseTheSignatureIsCheckedNotTheDeclaredType() {
        byte[] html = withPadding(ascii("<html><script>alert(1)</script></html>"));
        assertThatThrownBy(() -> validator.validate(html, "image/png"))
                .isInstanceOf(InvalidImageException.class)
                .extracting(e -> ((InvalidImageException) e).reason())
                .isEqualTo(InvalidImageException.Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void rejectsWhenTheDeclaredTypeDoesNotMatchTheContent() {
        assertThatThrownBy(() -> validator.validate(png(), "image/jpeg"))
                .isInstanceOf(InvalidImageException.class)
                .hasMessageContaining("image/png")
                .hasMessageContaining("image/jpeg")
                .extracting(e -> ((InvalidImageException) e).reason())
                .isEqualTo(InvalidImageException.Reason.CONTENT_MISMATCH);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "image/gif", "text/plain", "application/octet-stream"})
    void rejectsMissingOrUnsupportedDeclaredTypes(String declared) {
        assertReason(png(), declared, InvalidImageException.Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void rejectsANullDeclaredType() {
        assertReason(png(), null, InvalidImageException.Reason.UNSUPPORTED_TYPE);
    }

    @Test
    void rejectsTruncatedSignatures() {
        assertReason(
                new byte[] {(byte) 0xFF, (byte) 0xD8},
                "image/jpeg",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
        assertReason(
                ascii("RIFF\u0000\u0000\u0000\u0000WEB"),
                "image/webp",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
        assertReason(
                ascii("\u0000\u0000\u0000\u0010ftyphe"),
                "image/heic",
                InvalidImageException.Reason.UNSUPPORTED_TYPE);
    }

    private void assertReason(byte[] bytes, String declared, InvalidImageException.Reason reason) {
        assertThatThrownBy(() -> validator.validate(bytes, declared))
                .isInstanceOf(InvalidImageException.class)
                .extracting(e -> ((InvalidImageException) e).reason())
                .isEqualTo(reason);
    }
}
