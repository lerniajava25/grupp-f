package se.kommunfix.notification;

import java.util.Properties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import se.kommunfix.storage.StorageService;

/**
 * Spring wiring for sending cases. {@code kommunfix.notification.sender} chooses the {@link
 * CaseSender}: {@code simulated} (also when the setting is missing; tests use it) or {@code email}
 * (the local default through .env: real email to the MailDev test mailbox).
 *
 * <p>The mail sender is built here from {@code kommunfix.notification.email.*} and is not a Spring
 * bean. {@code spring.mail.*} is deliberately not used: it would switch on Spring Boot's mail
 * auto-configuration and its mail health check, and /actuator/health would go DOWN whenever the
 * test mailbox is not running. A mail server that is down is a delivery problem, which the retries
 * handle, not an unhealthy backend.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({NotificationProperties.class, SimulatedSenderProperties.class})
class NotificationConfiguration {

    private static final String SENDER = "kommunfix.notification.sender";

    @Bean
    @ConditionalOnProperty(name = SENDER, havingValue = "simulated", matchIfMissing = true)
    CaseSender simulatedCaseSender(SimulatedSenderProperties properties) {
        return new SimulatedCaseSender(properties);
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = SENDER, havingValue = "email")
    @EnableConfigurationProperties(EmailSenderProperties.class)
    static class Email {

        @Bean
        CaseSender emailCaseSender(EmailSenderProperties properties, StorageService storage) {
            SendSockets sockets = new SendSockets();
            return new EmailCaseSender(
                    mailSender(properties, sockets), sockets, storage, properties);
        }
    }

    /**
     * The SMTP client, with every wait limited (Jakarta Mail's defaults are infinite): connecting,
     * each reply from the server, and each write. No QUIT wait: once the server has accepted the
     * message, a lost reply to QUIT must not turn a delivered case into a failed one. The sockets
     * come from {@code sockets}, so a send can be cut off at its deadline.
     */
    static JavaMailSenderImpl mailSender(EmailSenderProperties properties, SendSockets sockets) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(properties.host());
        mail.setPort(properties.port());
        mail.setDefaultEncoding("UTF-8");
        Properties smtp = new Properties();
        smtp.setProperty(
                "mail.smtp.connectiontimeout",
                Long.toString(properties.connectTimeout().toMillis()));
        smtp.setProperty("mail.smtp.timeout", Long.toString(properties.readTimeout().toMillis()));
        smtp.setProperty(
                "mail.smtp.writetimeout", Long.toString(properties.writeTimeout().toMillis()));
        smtp.setProperty("mail.smtp.quitwait", "false");
        // Our own sockets, so the send deadline can close the connection (EmailCaseSender).
        smtp.put("mail.smtp.socketFactory", sockets);
        // Never on: the protocol log would contain addresses and the whole message.
        smtp.setProperty("mail.debug", "false");
        mail.setJavaMailProperties(smtp);
        return mail;
    }
}
