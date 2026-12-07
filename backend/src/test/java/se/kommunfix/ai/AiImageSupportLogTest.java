package se.kommunfix.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

/** Startup says whether HEIC can be decoded, and the run configurations make it possible. */
@ExtendWith(OutputCaptureExtension.class)
class AiImageSupportLogTest {

    static final String NATIVE_OPTIONS =
            "--enable-native-access=ALL-UNNAMED -Djava.library.path=/opt/homebrew/lib:/usr/local/lib:"
                    + "/usr/lib/x86_64-linux-gnu:/usr/lib/aarch64-linux-gnu:/usr/lib";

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
                .contains("HEIC: yes (libheif)");
    }

    @Test
    void theBackendRunConfigurationEnablesLibheif() throws Exception {
        assertThat(Files.readString(repoFile(".run/Backend.run.xml")))
                .contains("<env name=\"JDK_JAVA_OPTIONS\" value=\"" + NATIVE_OPTIONS + "\" />");
    }

    @Test
    void theDockerImageInstallsAndFindsLibheif() throws Exception {
        String dockerfile = Files.readString(repoFile("backend/Dockerfile"));

        assertThat(dockerfile)
                .contains("libheif1")
                .contains("libheif-plugin-libde265")
                .contains("--enable-native-access=ALL-UNNAMED")
                .contains("-Djava.library.path=");
    }
}
