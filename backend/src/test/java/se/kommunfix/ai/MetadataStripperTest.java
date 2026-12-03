package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.GpsDirectory;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.zip.CRC32;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Fixtures: src/test/resources/metadata (see its README.md). */
class MetadataStripperTest {

    private final MetadataStripper stripper = new MetadataStripper();

    static byte[] fixture(String name) {
        try (InputStream in = MetadataStripperTest.class.getResourceAsStream("/metadata/" + name)) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Metadata read(byte[] bytes) throws Exception {
        return ImageMetadataReader.readMetadata(new ByteArrayInputStream(bytes));
    }

    /** Inserts a PNG chunk right after IHDR (8-byte signature + 25-byte IHDR chunk). */
    static byte[] withPngChunk(byte[] png, String type, byte[] data) {
        ByteBuffer chunk = ByteBuffer.allocate(12 + data.length);
        chunk.putInt(data.length).put(type.getBytes(StandardCharsets.ISO_8859_1)).put(data);
        CRC32 crc = new CRC32();
        crc.update(type.getBytes(StandardCharsets.ISO_8859_1));
        crc.update(data);
        chunk.putInt((int) crc.getValue());
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(png, 0, 33);
        out.writeBytes(chunk.array());
        out.write(png, 33, png.length - 33);
        return out.toByteArray();
    }

    @Test
    void removesExifAndGpsFromAJpegAndKeepsTheImage() throws Exception {
        byte[] original = fixture("jpeg-with-gps.jpg");
        assertThat(read(original).getFirstDirectoryOfType(GpsDirectory.class)).isNotNull();

        byte[] stripped = stripper.strip(original, "image/jpeg").orElseThrow();

        Metadata metadata = read(stripped);
        assertThat(metadata.getFirstDirectoryOfType(GpsDirectory.class)).isNull();
        assertThat(metadata.getFirstDirectoryOfType(ExifIFD0Directory.class)).isNull();
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(stripped));
        assertThat(image.getWidth()).isEqualTo(16);
        assertThat(image.getHeight()).isEqualTo(16);
    }

    @Test
    void jpegWithoutMetadataIsUnchanged() {
        byte[] original = fixture("jpeg-without-exif.jpg");
        assertThat(stripper.strip(original, "image/jpeg"))
                .hasValueSatisfying(b -> assertThat(b).isEqualTo(original));
    }

    @Test
    void removesExifAndTextChunksFromAPngAndKeepsTheImage() throws Exception {
        byte[] png = fixture("png-without-exif.png");
        byte[] exif =
                Arrays.copyOfRange(
                        fixture("jpeg-with-gps.jpg"),
                        10,
                        10 + 120); // TIFF bytes of the JPEG's EXIF
        byte[] tagged =
                withPngChunk(
                        withPngChunk(png, "eXIf", exif),
                        "tEXt",
                        "Comment\0Gustaf Adolfs torg".getBytes(StandardCharsets.ISO_8859_1));

        byte[] stripped = stripper.strip(tagged, "image/png").orElseThrow();

        assertThat(stripped).isEqualTo(png);
        assertThat(ImageIO.read(new ByteArrayInputStream(stripped)).getWidth()).isEqualTo(16);
    }

    @Test
    void heicAndWebpAreNotSupportedSoNothingIsSent() {
        assertThat(stripper.strip(fixture("heic-with-gps.heic"), "image/heic")).isEmpty();
        assertThat(
                        stripper.strip(
                                "RIFF\0\0\0\0WEBPVP8 ".getBytes(StandardCharsets.ISO_8859_1),
                                "image/webp"))
                .isEmpty();
    }

    @Test
    void brokenInputGivesAnEmptyResult() {
        byte[] jpeg = fixture("jpeg-with-gps.jpg");
        assertThat(stripper.strip(null, "image/jpeg")).isEmpty();
        assertThat(stripper.strip(new byte[0], "image/png")).isEmpty();
        assertThat(stripper.strip("not a jpeg".getBytes(StandardCharsets.UTF_8), "image/jpeg"))
                .isEmpty();
        assertThat(stripper.strip(Arrays.copyOf(jpeg, 30), "image/jpeg")).isEmpty();
        assertThat(stripper.strip(Arrays.copyOf(fixture("png-without-exif.png"), 40), "image/png"))
                .isEmpty();
        assertThat(stripper.strip(jpeg, null)).isEmpty();
    }
}
