package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * The test database (src/test/resources/config/application.yaml, a Testcontainers {@code jdbc:tc:}
 * URL) must run the same postgis/postgis image as docker-compose.yml, so tests and local
 * development never drift apart.
 */
class TestDatabaseImageTest {

    @Test
    void testDatabaseUsesTheSamePostgisImageAsDockerCompose() throws IOException {
        String testConfig = classpathFile("/config/application.yaml");
        String compose = Files.readString(repoFile("docker-compose.yml"));

        String testTag = find("jdbc:tc:postgis:([^:/\\s]+):///", testConfig);
        String composeTag = find("(?m)^\\s+image:\\s*postgis/postgis:(\\S+)\\s*$", compose);

        assertThat(testTag).isEqualTo(composeTag);
    }

    private static String find(String regex, String text) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        assertThat(matcher.find()).as("pattern %s", regex).isTrue();
        return matcher.group(1);
    }

    private static String classpathFile(String path) throws IOException {
        try (InputStream in = TestDatabaseImageTest.class.getResourceAsStream(path)) {
            assertThat(in).as("classpath file %s", path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /** A file from the repository root (tests run from backend/, or from the root in IDEs). */
    private static Path repoFile(String relative) {
        Path fromBackend = Path.of("..").resolve(relative);
        return Files.exists(fromBackend) ? fromBackend : Path.of(relative);
    }
}
