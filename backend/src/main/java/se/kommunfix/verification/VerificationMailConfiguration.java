package se.kommunfix.verification;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Chooses the {@link CodeMailer} from {@code kommunfix.verification.mail.sender}. The SMTP client
 * is not a Spring bean, for the same reason as in se.kommunfix.notification: no mail health check
 * that turns the backend DOWN when the mailbox is not running.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(VerificationMailProperties.class)
class VerificationMailConfiguration {

    @Bean
    CodeMailer codeMailer(VerificationMailProperties properties) {
        if ("email".equals(properties.sender())) {
            return new SmtpCodeMailer(SmtpCodeMailer.client(properties), properties);
        }
        return new SimulatedCodeMailer();
    }
}
