package se.kommunfix.imaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How the converter process is run, with small shell scripts in place of heif-convert. The real
 * program is tested in {@link HeicDockerImageTest}.
 */
class HeicConverterTest {

    private static final byte[] HEIC = "heic-bytes".getBytes(StandardCharsets.UTF_8);

    @TempDir private Path scripts;
    @TempDir private Path temp;

    private Path script;

    @BeforeEach
    void setUp() {
        script = scripts.resolve("heif-convert");
    }

    /** $1 $2 = -q 92, $3 = input, $4 = output. */
    private HeicConverter converter(String body, Duration timeout) throws Exception {
        Files.writeString(script, "#!/bin/sh\n" + body + "\n");
        assertThat(script.toFile().setExecutable(true)).isTrue();
        return new HeicConverter(script.toString(), timeout, temp);
    }

    private void assertNoTempFilesLeft() throws Exception {
        try (Stream<Path> files = Files.list(temp)) {
            assertThat(files).isEmpty();
        }
    }

    @Test
    void returnsTheJpegAndLeavesNoFiles() throws Exception {
        HeicConverter converter = converter("cat \"$3\" > \"$4\"", Duration.ofSeconds(10));
        assertThat(converter.toJpeg(HEIC)).isEqualTo(HEIC);
        assertNoTempFilesLeft();
    }

    @Test
    void usesTheFirstImageWhenTheFileHasSeveral() throws Exception {
        // heif-convert then writes image-1.jpg, image-2.jpg, ... instead of image.jpg.
        HeicConverter converter =
                converter(
                        "printf first > \"${4%.jpg}-1.jpg\"; printf second > \"${4%.jpg}-2.jpg\"",
                        Duration.ofSeconds(10));
        assertThat(converter.toJpeg(HEIC)).asString(StandardCharsets.UTF_8).isEqualTo("first");
        assertNoTempFilesLeft();
    }

    @Test
    void aFileThatCannotBeConvertedIsUnreadable() throws Exception {
        HeicConverter converter = converter("echo broken >&2; exit 1", Duration.ofSeconds(10));
        assertThatThrownBy(() -> converter.toJpeg(HEIC))
                .isInstanceOf(UnreadableImageException.class);
        assertNoTempFilesLeft();
    }

    @Test
    void successWithoutAJpegIsUnreadable() throws Exception {
        HeicConverter converter = converter("exit 0", Duration.ofSeconds(10));
        assertThatThrownBy(() -> converter.toJpeg(HEIC))
                .isInstanceOf(UnreadableImageException.class);
        assertNoTempFilesLeft();
    }

    @Test
    void aMissingConverterIsUnavailable() throws Exception {
        HeicConverter converter =
                new HeicConverter(
                        scripts.resolve("missing").toString(), Duration.ofSeconds(10), temp);
        assertThatThrownBy(() -> converter.toJpeg(HEIC))
                .isInstanceOf(HeicConverterUnavailableException.class);
        assertNoTempFilesLeft();
    }

    @Test
    void aSlowConverterIsStoppedAfterTheTimeout() throws Exception {
        Path pid = scripts.resolve("pid");
        HeicConverter converter =
                converter("echo $$ > '" + pid + "'; exec sleep 60", Duration.ofSeconds(1));
        long start = System.nanoTime();
        assertThatThrownBy(() -> converter.toJpeg(HEIC))
                .isInstanceOf(HeicConverterUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(20));
        assertThat(ProcessHandle.of(Long.parseLong(Files.readString(pid).trim())))
                .as("the process is gone")
                .isEmpty();
        assertNoTempFilesLeft();
    }
}
