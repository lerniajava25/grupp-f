package se.kommunfix;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

/**
 * The IntelliJ "Backend" run configuration loads the repository's .env (GOOGLE_API_KEY,
 * GEMINI_MODEL, S3_*) through spring.config.import, so no plugin or manual export is needed.
 */
class LocalEnvFileTest {

    static final String IMPORT = "-Dspring.config.import=optional:file:../.env[.properties]";

    @Configuration(proxyBeanMethods = false)
    static class Empty {}

    private static Path repoFile(String relative) {
        Path fromBackend = Path.of("..").resolve(relative);
        return Files.exists(fromBackend) ? fromBackend : Path.of(relative);
    }

    @Test
    void theBackendRunConfigurationImportsDotEnvFromTheRepositoryRoot() throws Exception {
        String config = Files.readString(repoFile(".run/Backend.run.xml"));

        assertThat(config)
                .contains("value=\"$PROJECT_DIR$/backend\"") // working dir: ../.env is the root
                .contains("name=\"VM_PARAMETERS\" value=\"" + IMPORT + "\"");
    }

    @Test
    void aDotEnvFileIsReadAsPropertiesAndFillsThePlaceholders(@TempDir Path dir) throws Exception {
        Path env = dir.resolve(".env");
        Files.writeString(
                env,
                "# comment\nGEMINI_MODEL=gemini-from-dotenv\nS3_BUCKET=bucket-from-dotenv\n",
                StandardCharsets.UTF_8);

        try (ConfigurableApplicationContext context =
                run("optional:file:" + env + "[.properties]")) {
            assertThat(context.getEnvironment().getProperty("kommunfix.ai.gemini-model"))
                    .isEqualTo("gemini-from-dotenv");
            assertThat(context.getEnvironment().getProperty("kommunfix.storage.bucket"))
                    .isEqualTo("bucket-from-dotenv");
        }
    }

    @Test
    void aMissingDotEnvFileIsFine(@TempDir Path dir) {
        try (ConfigurableApplicationContext context =
                run("optional:file:" + dir.resolve(".env") + "[.properties]")) {
            assertThat(context.getEnvironment().getProperty("kommunfix.ai.gemini-model"))
                    .isEqualTo("gemini-3.8-flash");
        }
    }

    private static ConfigurableApplicationContext run(String configImport) {
        SpringApplication app = new SpringApplication(Empty.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        return app.run("--spring.config.import=" + configImport);
    }
}
