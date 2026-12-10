package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/**
 * HEIC is not supported (JPEG, PNG and WebP only), so nothing needs the native libheif: no JVM
 * flags in the run configuration, Docker image, Maven build or CI.
 */
@ExtendWith(OutputCaptureExtension.class)
class AiImageSupportLogTest {

    private static Path repoFile(String relative) {
        Path fromBackend = Path.of("..").resolve(relative);
        return Files.exists(fromBackend) ? fromBackend : Path.of(relative);
    }

    @Test
    void startupLogsWhichImageFormatsTheAiCopyCanDecode(CapturedOutput output) {
        new ApplicationContextRunner()
                .withUserConfiguration(AiConfiguration.class)
                .run(context -> assertThat(context).hasNotFailed());

        assertThat(output)
                .contains("AI image copy: decodes JPEG, PNG, WebP")
                .doesNotContain("libheif");
    }

    @Test
    void theBackendRunConfigurationNeedsNoNativeLibrary() throws Exception {
        assertThat(Files.readString(repoFile(".run/Backend.run.xml")))
                .doesNotContain("JDK_JAVA_OPTIONS")
                .doesNotContain("--enable-native-access")
                .doesNotContain("java.library.path");
    }

    @Test
    void theDockerImageNeedsNoNativeLibrary() throws Exception {
        assertThat(Files.readString(repoFile("backend/Dockerfile")))
                .doesNotContain("libheif")
                .doesNotContain("--enable-native-access")
                .doesNotContain("java.library.path");
    }

    @Test
    void theBuildAndCiHaveNoHeicDecoder() throws Exception {
        assertThat(Files.readString(repoFile("backend/pom.xml")))
                .doesNotContain("imageio-heif")
                .doesNotContain("nightmonkeys")
                .doesNotContain("--enable-native-access")
                .doesNotContain("java.library.path");
        assertThat(Files.readString(repoFile(".github/workflows/ci.yml")))
                .doesNotContain("libheif");
    }
}
