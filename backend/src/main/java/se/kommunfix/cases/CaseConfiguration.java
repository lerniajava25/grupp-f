package se.kommunfix.cases;

import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Spring wiring for cases that is always on, also when the background jobs are switched off ({@link
 * CaseJobsConfiguration}): tests call the services directly.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({DeliveryProperties.class, CleanupProperties.class})
class CaseConfiguration {

    /** The time source of the background services; tests replace it. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    DeliveryPolicy deliveryPolicy(DeliveryProperties properties) {
        return new DeliveryPolicy(properties.pauses());
    }
}
