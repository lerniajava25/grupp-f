package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.GpsDirectory;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Arrays;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/**
 * The AI copy: decoded (JPEG, PNG, WebP, HEIC), turned upright, at most 1600 px, JPEG, and without
 * any metadata. Fixtures: src/test/resources/ai-image (README.md); each shows a red block in the
 * top-left corner when displayed correctly.
 */
class AiImageConverterTest {

    private final AiImageConverter converter = new AiImageConverter(new MetadataStripper());

    static byte[] fixture(String path) {
        try (InputStream in = AiImageConverterTest.class.getResourceAsStream(path)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static BufferedImage decode(byte[] jpeg) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(jpeg));
    }

    private static boolean isRed(int rgb) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        return r > 170 && g < 90 && b < 90;
    }

    private static boolean isBlue(int rgb) {
        int r = (rgb >> 16) & 0xFF, b = rgb & 0xFF;
        return b > 140 && r < 90;
    }

    /** Upright: red top-left (inside the block), blue in the other three corners. */
    private static void assertUpright(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        assertThat(isRed(image.getRGB(w / 20, h / 40))).as("red top-left").isTrue();
        assertThat(isBlue(image.getRGB(w - 1 - w / 20, h / 40))).as("blue top-right").isTrue();
        assertThat(isBlue(image.getRGB(w / 20, h - 1 - h / 40))).as("blue bottom-left").isTrue();
        assertThat(isBlue(image.getRGB(w - 1 - w / 20, h - 1 - h / 40)))
                .as("blue bottom-right")
                .isTrue();
    }

    private static void assertJpegWithoutMetadata(byte[] jpeg) throws Exception {
        assertThat(Arrays.copyOf(jpeg, 3)).containsExactly(0xFF, 0xD8, 0xFF);
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg));
        assertThat(metadata.getFirstDirectoryOfType(GpsDirectory.class)).as("GPS").isNull();
        assertThat(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class)).as("EXIF").isNull();
    }

    private AiImage convert(String fixture, String contentType) {
        return converter
                .convert(fixture(fixture), contentType)
                .orElseThrow(() -> new AssertionError("no AI copy for " + fixture));
    }

    @Test
    void appliesTheExifOrientationOfARotatedJpegAndRemovesGps() throws Exception {
        AiImage copy = convert("/ai-image/jpeg-rotated-6.jpg", "image/jpeg");

        BufferedImage image = decode(copy.jpeg());
        assertThat(image.getWidth()).isEqualTo(100);
        assertThat(image.getHeight()).isEqualTo(200);
        assertThat(copy.width()).isEqualTo(100);
        assertThat(copy.height()).isEqualTo(200);
        assertUpright(image);
        assertJpegWithoutMetadata(copy.jpeg());
    }

    @Test
    void downscalesALargeJpegToAtMost1600PixelsAndKeepsTheAspectRatio() throws Exception {
        byte[] original = fixture("/ai-image/jpeg-large-4000x3000.jpg");

        AiImage copy = converter.convert(original, "image/jpeg").orElseThrow();

        BufferedImage image = decode(copy.jpeg());
        assertThat(image.getWidth()).isEqualTo(AiImageConverter.MAX_SIDE);
        assertThat(image.getHeight()).isEqualTo(1200);
        assertUpright(image);
        assertJpegWithoutMetadata(copy.jpeg());
    }

    @Test
    void neverUpscalesASmallImage() throws Exception {
        AiImage copy = convert("/metadata/jpeg-without-exif.jpg", "image/jpeg");

        BufferedImage image = decode(copy.jpeg());
        assertThat(image.getWidth()).isEqualTo(16);
        assertThat(image.getHeight()).isEqualTo(16);
    }

    @Test
    void convertsWebpToJpegWithoutGps() throws Exception {
        AiImage copy = convert("/ai-image/webp-with-gps.webp", "image/webp");

        BufferedImage image = decode(copy.jpeg());
        assertThat(image.getWidth()).isEqualTo(300);
        assertThat(image.getHeight()).isEqualTo(150);
        assertUpright(image);
        assertJpegWithoutMetadata(copy.jpeg());
    }

    @Test
    void convertsAnIphoneStyleHeicUprightWithoutRotatingItTwice() throws Exception {
        AiImage copy = convert("/ai-image/heic-rotated.heic", "image/heic");

        BufferedImage image = decode(copy.jpeg());
        assertThat(image.getWidth()).isEqualTo(100);
        assertThat(image.getHeight()).isEqualTo(200);
        assertUpright(image);
        assertJpegWithoutMetadata(copy.jpeg());
    }

    @Test
    void convertsPngToJpeg() throws Exception {
        AiImage copy = convert("/metadata/png-without-exif.png", "image/png");

        assertThat(decode(copy.jpeg()).getWidth()).isEqualTo(16);
        assertJpegWithoutMetadata(copy.jpeg());
    }

    @Test
    void anImageThatCannotBeDecodedGivesNoCopy() {
        byte[] heic = fixture("/ai-image/heic-rotated.heic");
        byte[] truncated = Arrays.copyOf(heic, heic.length / 3);

        assertThat(converter.convert(truncated, "image/heic")).isEmpty();
        assertThat(converter.convert(new byte[] {1, 2, 3}, "image/jpeg")).isEmpty();
        assertThat(converter.convert(new byte[0], "image/png")).isEmpty();
        assertThat(converter.convert(null, "image/png")).isEmpty();
        assertThat(converter.convert(fixture("/metadata/jpeg-without-exif.jpg"), null)).isEmpty();
        assertThat(converter.convert(fixture("/metadata/jpeg-without-exif.jpg"), "image/gif"))
                .isEmpty();
    }

    @Test
    void theHeicDecoderIsAvailable() {
        assertThat(AiImageConverter.canDecode("image/heic"))
                .as("libheif must be installed (README: HEIC support)")
                .isTrue();
        assertThat(AiImageConverter.canDecode("image/webp")).isTrue();
    }
}
