package se.kommunfix.image;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import se.kommunfix.imaging.HeicConverter;

/** The parts of the image upload that have settings. Imported by {@link ImageAnalysisService}. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ImageProperties.class)
class ImageConfiguration {

    @Bean
    HeicConverter heicConverter(ImageProperties properties) {
        return new HeicConverter(properties.heicConverter(), properties.heicTimeout());
    }

    @Bean
    LocationResolver locationResolver(ImageProperties properties) {
        return new LocationResolver(properties.devicePositionMaxAge());
    }
}
