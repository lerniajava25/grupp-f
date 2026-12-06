package se.kommunfix.notification;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Spring wiring for sending cases. Today: always the simulated recipient. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(SimulatedSenderProperties.class)
class NotificationConfiguration {

    @Bean
    CaseSender caseSender(SimulatedSenderProperties properties) {
        return new SimulatedCaseSender(properties);
    }
}
