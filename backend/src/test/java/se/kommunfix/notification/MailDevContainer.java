package se.kommunfix.notification;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The MailDev test mailbox for integration tests: the same image as docker-compose.yml (read from
 * it, so the two can never differ). Mails are read back through MailDev's REST API.
 */
final class MailDevContainer extends GenericContainer<MailDevContainer> {

    private static final int SMTP_PORT = 1025;
    private static final int WEB_PORT = 1080;
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final HttpClient http =
            HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    MailDevContainer() {
        super(DockerImageName.parse(imageFromDockerCompose()));
        withExposedPorts(SMTP_PORT, WEB_PORT);
        waitingFor(Wait.forHttp("/healthz").forPort(WEB_PORT).forStatusCode(200));
    }

    String smtpHost() {
        return getHost();
    }

    int smtpPort() {
        return getMappedPort(SMTP_PORT);
    }

    /** Every mail MailDev has received, oldest first. */
    JsonNode emails() {
        return JSON.readTree(new String(get("/email"), java.nio.charset.StandardCharsets.UTF_8));
    }

    /** The bytes of one attachment, by MailDev's generated file name. */
    byte[] attachment(String emailId, String generatedFileName) {
        return get("/email/" + emailId + "/attachment/" + generatedFileName);
    }

    private byte[] get(String path) {
        URI uri = URI.create("http://" + getHost() + ":" + getMappedPort(WEB_PORT) + path);
        try {
            HttpResponse<byte[]> response =
                    http.send(
                            HttpRequest.newBuilder(uri).GET().build(),
                            HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                throw new IllegalStateException("MailDev answered " + response.statusCode());
            }
            return response.body();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** The maildev/maildev image of docker-compose.yml. */
    static String imageFromDockerCompose() {
        try {
            Path fromBackend = Path.of("..", "docker-compose.yml");
            Path compose = Files.exists(fromBackend) ? fromBackend : Path.of("docker-compose.yml");
            Matcher image =
                    Pattern.compile("(?m)^\\s+image:\\s*(maildev/maildev:\\S+)\\s*$")
                            .matcher(Files.readString(compose));
            if (!image.find()) {
                throw new IllegalStateException("No maildev/maildev image in docker-compose.yml");
            }
            return image.group(1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
