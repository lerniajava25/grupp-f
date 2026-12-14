package se.kommunfix.imaging;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Converts HEIC (the iPhone camera's format) to JPEG with the program {@code heif-convert} from
 * libheif, installed in the backend's Docker image. Java cannot decode HEIC itself. The result is
 * upright, as heif-convert applies the rotation stored in the file.
 *
 * <p>The program reads and writes files, so the image is briefly in a private temporary folder. The
 * folder is always deleted, because the original holds personal data such as GPS.
 */
public class HeicConverter {

    public static final String DEFAULT_COMMAND = "heif-convert";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(20);

    private static final Logger LOG = LoggerFactory.getLogger(HeicConverter.class);

    private final String command;
    private final Duration timeout;
    private final Path tempRoot;

    public HeicConverter(String command, Duration timeout) {
        this(command, timeout, Path.of(System.getProperty("java.io.tmpdir")));
    }

    HeicConverter(String command, Duration timeout, Path tempRoot) {
        this.command = command;
        this.timeout = timeout;
        this.tempRoot = tempRoot;
    }

    static List<String> command(String program, String input, String output) {
        return List.of(program, "-q", "92", input, output);
    }

    /**
     * @throws UnreadableImageException if the file is not a HEIC that can be decoded
     * @throws HeicConverterUnavailableException if the converter is missing, cannot run or is too
     *     slow
     */
    public byte[] toJpeg(byte[] heic)
            throws UnreadableImageException, HeicConverterUnavailableException {
        Path folder = null;
        try {
            folder = Files.createTempDirectory(tempRoot, "heic-");
            Path input = Files.write(folder.resolve("image.heic"), heic);
            Path output = folder.resolve("image.jpg");
            run(command(command, input.toString(), output.toString()));
            // A file with several images gives image-1.jpg, image-2.jpg, ...
            Path jpeg = Files.exists(output) ? output : folder.resolve("image-1.jpg");
            if (!Files.exists(jpeg)) {
                throw new UnreadableImageException("heif-convert made no JPEG");
            }
            return Files.readAllBytes(jpeg);
        } catch (IOException e) {
            throw new HeicConverterUnavailableException(
                    "heif-convert could not be run (" + e.getClass().getSimpleName() + ")");
        } finally {
            delete(folder);
        }
    }

    private void run(List<String> arguments)
            throws IOException, UnreadableImageException, HeicConverterUnavailableException {
        Process process =
                new ProcessBuilder(arguments)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(ProcessBuilder.Redirect.DISCARD)
                        .start();
        try {
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                throw new HeicConverterUnavailableException(
                        "heif-convert took longer than " + timeout.toSeconds() + " s");
            }
            if (process.exitValue() != 0) {
                throw new UnreadableImageException(
                        "heif-convert failed with exit code " + process.exitValue());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new HeicConverterUnavailableException("heif-convert was interrupted");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly().onExit().join();
            }
        }
    }

    private static void delete(Path folder) {
        if (folder == null) {
            return;
        }
        try (var files = Files.list(folder)) {
            for (Path file : files.toList()) {
                Files.delete(file);
            }
            Files.delete(folder);
        } catch (IOException e) {
            LOG.error("Could not delete a temporary HEIC file: {}", e.getClass().getSimpleName());
        }
    }
}
