package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * scripts/init-env.sh creates a local .env from .env.example with random secrets, so docker compose
 * (incl. garage-init) works without manual steps. It never prints secrets and never overwrites
 * values that are already set.
 */
class InitEnvScriptTest {

    private static Path repoFile(String relative) {
        Path fromBackend = Path.of("..").resolve(relative);
        return Files.exists(fromBackend) ? fromBackend : Path.of(relative);
    }

    private static String run(Path dir) throws IOException, InterruptedException {
        Process process =
                new ProcessBuilder(
                                "/bin/sh", // absolute: no PATH lookup
                                repoFile("scripts/init-env.sh").toAbsolutePath().toString(),
                                dir.resolve(".env").toString(),
                                repoFile(".env.example").toAbsolutePath().toString())
                        .redirectErrorStream(true)
                        .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).as(output).isZero();
        return output;
    }

    private static Map<String, String> read(Path env) throws IOException {
        Map<String, String> values = new LinkedHashMap<>();
        for (String line : Files.readAllLines(env, StandardCharsets.UTF_8)) {
            int eq = line.indexOf('=');
            if (!line.startsWith("#") && eq > 0) {
                values.put(line.substring(0, eq), line.substring(eq + 1));
            }
        }
        return values;
    }

    @Test
    void createsDotEnvWithRandomSecretsInTheFormatsGarageNeeds(@TempDir Path dir) throws Exception {
        String output = run(dir);

        Map<String, String> env = read(dir.resolve(".env"));
        assertThat(env.get("POSTGRES_PASSWORD")).matches("[0-9a-f]{32}");
        assertThat(env.get("GARAGE_RPC_SECRET")).matches("[0-9a-f]{64}");
        assertThat(env.get("GARAGE_ADMIN_TOKEN")).matches("[0-9a-f]{64}");
        assertThat(env.get("S3_ACCESS_KEY_ID")).matches("GK[0-9a-f]{24}");
        assertThat(env.get("S3_SECRET_ACCESS_KEY")).matches("[0-9a-f]{64}");
        assertThat(env.get("S3_BUCKET")).isEqualTo("kommunfix-images");
        assertThat(env.get("GOOGLE_API_KEY")).isEmpty();
        assertThat(env.get("GEMINI_MODEL")).isEqualTo("gemini-3.8-flash");
        for (String secret :
                new String[] {
                    env.get("POSTGRES_PASSWORD"),
                    env.get("GARAGE_RPC_SECRET"),
                    env.get("GARAGE_ADMIN_TOKEN"),
                    env.get("S3_SECRET_ACCESS_KEY")
                }) {
            assertThat(output).doesNotContain(secret);
        }
    }

    @Test
    void keepsValuesThatAreAlreadySet(@TempDir Path dir) throws Exception {
        run(dir);
        Path envFile = dir.resolve(".env");
        Map<String, String> first = read(envFile);
        Files.writeString(
                envFile,
                Files.readString(envFile).replace("GOOGLE_API_KEY=\n", "GOOGLE_API_KEY=my-key\n"));

        run(dir);

        Map<String, String> second = read(envFile);
        assertThat(second.get("GOOGLE_API_KEY")).isEqualTo("my-key");
        assertThat(second.get("S3_ACCESS_KEY_ID")).isEqualTo(first.get("S3_ACCESS_KEY_ID"));
        assertThat(second.get("GARAGE_RPC_SECRET")).isEqualTo(first.get("GARAGE_RPC_SECRET"));
        assertThat(second.get("POSTGRES_PASSWORD")).isEqualTo(first.get("POSTGRES_PASSWORD"));
    }
}
