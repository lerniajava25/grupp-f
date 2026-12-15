package se.kommunfix.image;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

/**
 * Defaults of the image settings. Moved unchanged from ImageUploadDocumentationTest, which tested
 * the Swagger document and was removed with Swagger.
 */
@SpringBootTest
class ImageSettingsTest {

    @Autowired private Environment environment;

    @Test
    void theDefaultAgeLimitIs15Minutes() {
        assertThat(environment.getProperty("kommunfix.image.device-position-max-age"))
                .isEqualTo("15m");
    }
}
