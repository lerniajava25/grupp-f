package se.kommunfix.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.ToStringConsumer;
import org.testcontainers.containers.startupcheck.OneShotStartupCheckStrategy;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * infra/garage/init.sh (the garage-init service in docker-compose.yml) sets up a fresh Garage node
 * with no manual steps: same images and garage.toml as docker-compose.yml, keys like .env.
 */
class GarageInitScriptTest {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String ADMIN_TOKEN = hex(16);
    private static final String ACCESS_KEY_ID = "GK" + hex(12);
    private static final String SECRET_ACCESS_KEY = hex(32);

    private static Network network;
    private static GenericContainer<?> garage;

    @BeforeAll
    static void startGarage() {
        network = Network.newNetwork();
        garage =
                new GenericContainer<>(
                                DockerImageName.parse(GarageContainer.imageFromDockerCompose()))
                        .withNetwork(network)
                        .withNetworkAliases("garage")
                        .withEnv("GARAGE_RPC_SECRET", hex(32))
                        .withEnv("GARAGE_ADMIN_TOKEN", ADMIN_TOKEN)
                        .withCopyFileToContainer(
                                MountableFile.forHostPath(
                                        GarageContainer.repoFile("infra/garage/garage.toml")),
                                "/etc/garage.toml")
                        .withExposedPorts(3900)
                        .waitingFor(Wait.forLogMessage(".*S3 API server listening.*", 1));
        garage.start();
    }

    @AfterAll
    static void stopGarage() {
        garage.stop();
        network.close();
    }

    @Test
    void createsLayoutBucketAndTheBackendKeyAndIsSafeToRunAgain() {
        String first = runInit(Map.of());
        assertThat(first)
                .contains("storage layout applied")
                .contains("bucket kommunfix-images created")
                .contains("access key " + ACCESS_KEY_ID + " imported")
                .doesNotContain(SECRET_ACCESS_KEY)
                .doesNotContain(ADMIN_TOKEN);

        String second = runInit(Map.of());
        assertThat(second)
                .contains("storage layout already set")
                .contains("bucket kommunfix-images already exists")
                .contains("access key " + ACCESS_KEY_ID + " already exists");

        StorageProperties properties =
                new StorageProperties(
                        URI.create("http://" + garage.getHost() + ":" + garage.getMappedPort(3900)),
                        "garage",
                        "kommunfix-images",
                        ACCESS_KEY_ID,
                        SECRET_ACCESS_KEY,
                        true,
                        Duration.ofMinutes(5));
        try (S3Client s3 = StorageClients.s3Client(properties);
                S3Presigner presigner = StorageClients.presigner(properties)) {
            StorageService service = new StorageService(s3, presigner, properties);
            byte[] png = ImageValidatorTest.png();

            StoredImage stored = service.store(png, "image/png");

            assertThat(
                            s3.getObjectAsBytes(b ->
                                            b.bucket("kommunfix-images").key(stored.objectKey()))
                                    .asByteArray())
                    .isEqualTo(png);
        }
    }

    @Test
    void rejectsAMalformedKeyWithAHelpfulMessage() {
        ToStringConsumer logs = new ToStringConsumer();
        GenericContainer<?> init =
                initContainer(Map.of("S3_ACCESS_KEY_ID", "not-a-garage-key")).withLogConsumer(logs);
        try {
            assertThatThrownBy(init::start).isInstanceOf(RuntimeException.class);
            assertThat(logs.toUtf8String()).contains("S3_ACCESS_KEY_ID must be GK");
        } finally {
            init.stop();
        }
    }

    private static String runInit(Map<String, String> overrides) {
        GenericContainer<?> init = initContainer(overrides);
        try {
            init.start();
            return init.getLogs();
        } finally {
            init.stop();
        }
    }

    @SuppressWarnings("resource") // stopped by the caller
    private static GenericContainer<?> initContainer(Map<String, String> overrides) {
        GenericContainer<?> init =
                new GenericContainer<>(DockerImageName.parse(initImageFromDockerCompose()))
                        .withNetwork(network)
                        .withEnv("GARAGE_ADMIN_TOKEN", ADMIN_TOKEN)
                        .withEnv("S3_BUCKET", "kommunfix-images")
                        .withEnv("S3_ACCESS_KEY_ID", ACCESS_KEY_ID)
                        .withEnv("S3_SECRET_ACCESS_KEY", SECRET_ACCESS_KEY)
                        .withEnv(overrides)
                        .withCopyFileToContainer(
                                MountableFile.forHostPath(
                                        GarageContainer.repoFile("infra/garage/init.sh")),
                                "/init.sh")
                        .withCreateContainerCmdModifier(cmd -> cmd.withEntrypoint("sh"))
                        .withCommand("/init.sh")
                        .withStartupCheckStrategy(
                                new OneShotStartupCheckStrategy()
                                        .withTimeout(Duration.ofSeconds(90)));
        return init;
    }

    /** The image of the garage-init service in docker-compose.yml. */
    static String initImageFromDockerCompose() {
        try {
            String compose = Files.readString(GarageContainer.repoFile("docker-compose.yml"));
            Matcher service =
                    Pattern.compile("(?ms)^  garage-init:\\s*$.*?^\\s+image:\\s*(\\S+)\\s*$")
                            .matcher(compose);
            if (!service.find()) {
                throw new IllegalStateException("No garage-init service in docker-compose.yml");
            }
            return service.group(1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String hex(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return HexFormat.of().formatHex(buffer);
    }
}
