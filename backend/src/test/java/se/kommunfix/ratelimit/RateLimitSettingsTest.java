package se.kommunfix.ratelimit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/**
 * The limits the application runs with. Read from the main application.properties: the test
 * configuration raises them, so that other tests can create many cases.
 */
class RateLimitSettingsTest {

    @Test
    void theDefaultsAre20ImagesAnd10CasesPerMinute() throws Exception {
        Properties settings =
                PropertiesLoaderUtils.loadProperties(
                        new ClassPathResource("application.properties"));
        assertThat(settings.getProperty("kommunfix.rate-limit.image-analysis-per-minute"))
                .isEqualTo("20");
        assertThat(settings.getProperty("kommunfix.rate-limit.case-creation-per-minute"))
                .isEqualTo("10");
    }
}
