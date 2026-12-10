package se.kommunfix.imaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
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
 * The stored image: decoded (JPEG, PNG, WebP), turned upright, at most 2560 px, JPEG at quality
 * 0.88, and without any metadata. The fixtures are described in test/resources/ai-image/README.md.
 */
public class JpegNormalizerTest {

    private final JpegNormalizer normalizer = JpegNormalizer.forStorage();

    static byte[] fixture(String path) {
        try (InputStream in = JpegNormalizerTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("missing fixture " + path);
            }
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The first half of a small JPEG: right signature, but no image data. */
    public static byte[] brokenJpeg() {
        byte[] jpeg = fixture("/metadata/jpeg-without-exif.jpg");
        return Arrays.copyOf(jpeg, jpeg.length / 2);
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

    /** Upright: red top-left, blue bottom-right. */
    private static void assertUpright(BufferedImage image) {
        int w = image.getWidth(), h = image.getHeight();
        assertThat(isRed(image.getRGB(w / 20, h / 40))).as("red top-left").isTrue();
        assertThat(isBlue(image.getRGB(w - 1 - w / 20, h - 1 - h / 40)))
                .as("blue bottom-right")
                .isTrue();
    }

    static void assertJpegWithoutMetadata(byte[] jpeg) throws Exception {
        assertThat(Arrays.copyOf(jpeg, 3)).containsExactly(0xFF, 0xD8, 0xFF);
        Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg));
        assertThat(metadata.getFirstDirectoryOfType(GpsDirectory.class)).as("GPS").isNull();
        assertThat(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class)).as("EXIF").isNull();
        assertThat(metadata.getFirstDirectoryOfType(ExifSubIFDDirectory.class))
                .as("EXIF SubIFD")
                .isNull();
    }

    @Test
    void storesAtMost2560PixelsAtQuality88() {
        assertThat(JpegNormalizer.STORED_MAX_SIDE).isEqualTo(2560);
        assertThat(JpegNormalizer.STORED_JPEG_QUALITY).isEqualTo(0.88f);
        assertThat(normalizer.maxSide()).isEqualTo(2560);
        assertThat(normalizer.quality()).isEqualTo(0.88f);
    }

    @Test
    void downscalesALargePhotoTo2560PixelsAndStripsGps() throws Exception {
        NormalizedImage image =
                normalizer.normalize(fixture("/ai-image/jpeg-large-4000x3000.jpg"), "image/jpeg");

        assertThat(image.width()).isEqualTo(2560);
        assertThat(image.height()).isEqualTo(1920);
        assertThat(image.sourceWidth()).isEqualTo(4000);
        assertThat(image.sourceHeight()).isEqualTo(3000);
        BufferedImage decoded = decode(image.jpeg());
        assertThat(decoded.getWidth()).isEqualTo(2560);
        assertThat(decoded.getHeight()).isEqualTo(1920);
        assertJpegWithoutMetadata(image.jpeg());
    }

    @Test
    void appliesTheExifOrientationSoTheStoredImageIsUpright() throws Exception {
        NormalizedImage image =
                normalizer.normalize(fixture("/ai-image/jpeg-rotated-6.jpg"), "image/jpeg");

        BufferedImage decoded = decode(image.jpeg());
        assertThat(decoded.getWidth()).isEqualTo(100);
        assertThat(decoded.getHeight()).isEqualTo(200);
        assertUpright(decoded);
        assertJpegWithoutMetadata(image.jpeg());
    }

    @Test
    void normalisingTheStoredJpegAgainKeepsItUpright() throws Exception {
        byte[] stored =
                normalizer.normalize(fixture("/ai-image/jpeg-rotated-6.jpg"), "image/jpeg").jpeg();

        NormalizedImage again = new JpegNormalizer(1600, 0.85f).normalize(stored, "image/jpeg");

        assertUpright(decode(again.jpeg()));
    }

    @Test
    void convertsWebpAndPngToJpegWithoutMetadata() throws Exception {
        NormalizedImage webp =
                normalizer.normalize(fixture("/ai-image/webp-with-gps.webp"), "image/webp");
        assertThat(decode(webp.jpeg()).getWidth()).isEqualTo(300);
        assertJpegWithoutMetadata(webp.jpeg());

        NormalizedImage png =
                normalizer.normalize(fixture("/metadata/png-without-exif.png"), "image/png");
        assertThat(decode(png.jpeg()).getWidth()).isEqualTo(16);
        assertJpegWithoutMetadata(png.jpeg());
    }

    @Test
    void neverUpscales() throws Exception {
        NormalizedImage image =
                normalizer.normalize(fixture("/metadata/jpeg-without-exif.jpg"), "image/jpeg");

        assertThat(image.width()).isEqualTo(16);
        assertThat(image.height()).isEqualTo(16);
    }

    @Test
    void anImageThatCannotBeDecodedIsRejected() {
        assertThatThrownBy(() -> normalizer.normalize(brokenJpeg(), "image/jpeg"))
                .isInstanceOf(UnreadableImageException.class);
        assertThatThrownBy(() -> normalizer.normalize(new byte[0], "image/png"))
                .isInstanceOf(UnreadableImageException.class);
        assertThatThrownBy(() ->
                        normalizer.normalize(
                                fixture("/metadata/jpeg-without-exif.jpg"), "image/gif"))
                .isInstanceOf(UnreadableImageException.class);
        assertThatThrownBy(() ->
                        normalizer.normalize(fixture("/metadata/heic-with-gps.heic"), "image/heic"))
                .isInstanceOf(UnreadableImageException.class);
    }

    @Test
    void decodesJpegPngAndWebpOnlyAndNoHeic() {
        assertThat(JpegNormalizer.canDecode("image/jpeg")).isTrue();
        assertThat(JpegNormalizer.canDecode("image/png")).isTrue();
        assertThat(JpegNormalizer.canDecode("image/webp")).isTrue();
        assertThat(JpegNormalizer.canDecode("image/heic")).isFalse();
        assertThat(JpegNormalizer.canDecode("image/heif")).isFalse();
    }
}
