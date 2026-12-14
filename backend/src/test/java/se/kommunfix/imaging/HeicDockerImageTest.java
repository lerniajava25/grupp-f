package se.kommunfix.imaging;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;
import org.testcontainers.images.builder.Transferable;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * A real HEIC, converted by the real heif-convert in the backend's Docker image (its "runtime"
 * stage: Java and libheif, without the app), with exactly the command {@link HeicConverter} runs.
 */
@Testcontainers
class HeicDockerImageTest {

    @Container
    private static final GenericContainer<?> RUNTIME =
            new GenericContainer<>(
                            new ImageFromDockerfile()
                                    .withFileFromPath("Dockerfile", Path.of("Dockerfile"))
                                    .withTarget("runtime"))
                    .withCommand("sleep", "infinity");

    private static byte[] heic() throws Exception {
        try (InputStream in =
                HeicDockerImageTest.class.getResourceAsStream("/heic/iphone-like.heic")) {
            return in.readAllBytes();
        }
    }

    @Test
    void theImageConvertsAnIphoneHeicToAnUprightJpeg() throws Exception {
        RUNTIME.copyFileToContainer(Transferable.of(heic(), 0644), "/tmp/image.heic");
        List<String> command =
                HeicConverter.command(
                        HeicConverter.DEFAULT_COMMAND, "/tmp/image.heic", "/tmp/image.jpg");

        ExecResult result = RUNTIME.execInContainer(command.toArray(String[]::new));

        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
        byte[] jpeg = RUNTIME.copyFileFromContainer("/tmp/image.jpg", InputStream::readAllBytes);
        NormalizedImage normalized = JpegNormalizer.forStorage().normalizeUpright(jpeg);
        assertThat(normalized.width()).isEqualTo(240);
        assertThat(normalized.height()).isEqualTo(320);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(normalized.jpeg()));
        assertThat(image.getRGB(120, 40) >> 16 & 0xFF).as("red at the top").isGreaterThan(150);
        assertThat(image.getRGB(120, 280) & 0xFF).as("blue at the bottom").isGreaterThan(150);
    }

    @Test
    void theImageDoesNotRunAsRoot() throws Exception {
        assertThat(RUNTIME.execInContainer("id", "-u").getStdout().trim()).isEqualTo("10001");
    }
}
