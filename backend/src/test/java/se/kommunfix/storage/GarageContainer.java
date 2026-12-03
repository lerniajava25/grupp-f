package se.kommunfix.storage;

import com.github.dockerjava.api.command.InspectContainerResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * A real Garage node for integration tests: the same image as docker-compose.yml and the same
 * infra/garage/garage.toml, set up like infra/garage/README.md (layout, bucket, key). Secrets are
 * random per run and never leave the test.
 */
final class GarageContainer extends GenericContainer<GarageContainer> {

    static final String BUCKET = "kommunfix-images";
    private static final int S3_PORT = 3900;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final String accessKeyId = "GK" + randomHex(12);
    private final String secretAccessKey = randomHex(32);

    GarageContainer() {
        super(DockerImageName.parse(imageFromDockerCompose()));
        withEnv("GARAGE_RPC_SECRET", randomHex(32));
        withEnv("GARAGE_ADMIN_TOKEN", randomHex(16));
        withCopyFileToContainer(
                MountableFile.forHostPath(repoFile("infra/garage/garage.toml")),
                "/etc/garage.toml");
        withExposedPorts(S3_PORT);
        waitingFor(Wait.forLogMessage(".*S3 API server listening.*", 1));
    }

    @Override
    protected void containerIsStarted(InspectContainerResponse containerInfo) {
        String status = garage("status");
        Matcher node = Pattern.compile("(?m)^([0-9a-f]{16})\\s").matcher(status);
        if (!node.find()) {
            throw new IllegalStateException("No Garage node id in:\n" + status);
        }
        garage("layout", "assign", "-z", "dc1", "-c", "1G", node.group(1));
        garage("layout", "apply", "--version", "1");
        garage("bucket", "create", BUCKET);
        garage("key", "import", "--yes", "-n", "kommunfix-test", accessKeyId, secretAccessKey);
        garage(
                "bucket",
                "allow",
                "--read",
                "--write",
                "--owner",
                BUCKET,
                "--key",
                "kommunfix-test");
    }

    /** Properties pointing the service at this container. */
    StorageProperties storageProperties(java.time.Duration presignedUrlTtl) {
        return new StorageProperties(
                URI.create("http://" + getHost() + ":" + getMappedPort(S3_PORT)),
                "garage",
                BUCKET,
                accessKeyId,
                secretAccessKey,
                true,
                presignedUrlTtl);
    }

    private String garage(String... args) {
        String[] command = new String[args.length + 1];
        command[0] = "/garage";
        System.arraycopy(args, 0, command, 1, args.length);
        try {
            ExecResult result = execInContainer(command);
            if (result.getExitCode() != 0) {
                throw new IllegalStateException(
                        "garage " + String.join(" ", args) + " failed:\n" + result.getStderr());
            }
            return result.getStdout();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** The Garage image from docker-compose.yml, so tests always use the same version. */
    static String imageFromDockerCompose() {
        try {
            String compose = Files.readString(repoFile("docker-compose.yml"));
            Matcher image =
                    Pattern.compile("(?m)^\\s+image:\\s*(dxflrs/garage:\\S+)\\s*$")
                            .matcher(compose);
            if (!image.find()) {
                throw new IllegalStateException("No dxflrs/garage image in docker-compose.yml");
            }
            return image.group(1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A file from the repository root (tests run from backend/, or from the root in IDEs). */
    static Path repoFile(String relative) {
        Path fromBackend = Path.of("..").resolve(relative);
        return Files.exists(fromBackend) ? fromBackend : Path.of(relative);
    }

    private static String randomHex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }
}
