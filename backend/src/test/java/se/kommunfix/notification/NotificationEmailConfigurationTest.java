package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.mail.autoconfigure.MailHealthContributorAutoConfiguration;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import se.kommunfix.storage.StorageService;

/**
 * {@code kommunfix.notification.sender} chooses the sender. With {@code email} the backend builds
 * its own mail sender from {@code kommunfix.notification.email.*}, with explicit timeouts (Jakarta
 * Mail waits forever by default), and never through {@code spring.mail.*}: that would also add a
 * mail health check, and /actuator/health would go DOWN whenever the test mailbox is not running.
 */
class NotificationEmailConfigurationTest {

    private static final String[] EMAIL = {
        "kommunfix.notification.sender=email",
        "kommunfix.notification.email.host=maildev",
        "kommunfix.notification.email.port=1025",
        "kommunfix.notification.email.from=noreply@kommunfix.example",
        "kommunfix.notification.email.message-id-domain=kommunfix.example",
        "kommunfix.notification.email.connect-timeout=5s",
        "kommunfix.notification.email.read-timeout=5s",
        "kommunfix.notification.email.write-timeout=5s",
        "kommunfix.notification.email.send-deadline=60s"
    };

    private final ApplicationContextRunner runner =
            new ApplicationContextRunner()
                    .withConfiguration(
                            AutoConfigurations.of(
                                    ValidationAutoConfiguration.class,
                                    MailSenderAutoConfiguration.class,
                                    MailHealthContributorAutoConfiguration.class))
                    .withUserConfiguration(NotificationConfiguration.class)
                    .withBean(StorageService.class, () -> mock(StorageService.class));

    @Test
    void simulatedIsChosenExplicitlyToo() {
        runner.withPropertyValues("kommunfix.notification.sender=simulated")
                .run(context ->
                        assertThat(context.getBean(CaseSender.class))
                                .isInstanceOf(SimulatedCaseSender.class));
    }

    @Test
    void emailMakesTheEmailSenderTheCaseSender() {
        runner.withPropertyValues(EMAIL)
                .run(context -> {
                    assertThat(context).hasSingleBean(CaseSender.class);
                    assertThat(context.getBean(CaseSender.class))
                            .isInstanceOf(EmailCaseSender.class);
                    assertThat(context.getBean(CaseSender.class).maxSendTime())
                            .isEqualTo(Duration.ofSeconds(60));
                });
    }

    @Test
    void noMailSenderBeanAndNoMailHealthCheck() {
        runner.withPropertyValues(EMAIL)
                .run(context -> {
                    assertThat(context).doesNotHaveBean(JavaMailSender.class);
                    assertThat(context).doesNotHaveBean(HealthContributor.class);
                });
    }

    @Test
    void anUnknownSenderStopsTheStartup() {
        runner.withPropertyValues("kommunfix.notification.sender=smtp")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void aMissingEmailSettingStopsTheStartup() {
        runner.withPropertyValues(
                        "kommunfix.notification.sender=email",
                        "kommunfix.notification.email.host=maildev")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void aSenderAddressOutsideTheTestDomainStopsTheStartup() {
        runner.withPropertyValues(EMAIL)
                .withPropertyValues("kommunfix.notification.email.from=noreply@goteborg.se")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void aDeadlineShorterThanOneStepStopsTheStartup() {
        runner.withPropertyValues(EMAIL)
                .withPropertyValues("kommunfix.notification.email.send-deadline=4s")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void theMailSenderHasExplicitTimeoutsInMilliseconds() {
        SendSockets sockets = new SendSockets();
        JavaMailSenderImpl mail =
                NotificationConfiguration.mailSender(
                        new EmailSenderProperties(
                                "maildev",
                                1025,
                                "noreply@kommunfix.example",
                                "kommunfix.example",
                                Duration.ofSeconds(5),
                                Duration.ofSeconds(6),
                                Duration.ofSeconds(7),
                                Duration.ofSeconds(60)),
                        sockets);

        Properties smtp = mail.getJavaMailProperties();
        assertThat(mail.getHost()).isEqualTo("maildev");
        assertThat(mail.getPort()).isEqualTo(1025);
        assertThat(smtp.getProperty("mail.smtp.connectiontimeout")).isEqualTo("5000");
        assertThat(smtp.getProperty("mail.smtp.timeout")).isEqualTo("6000");
        assertThat(smtp.getProperty("mail.smtp.writetimeout")).isEqualTo("7000");
        assertThat(smtp.getProperty("mail.smtp.quitwait")).isEqualTo("false");
        assertThat(smtp.getProperty("mail.debug")).isEqualTo("false");
        // Its own sockets, so the send deadline can close them (EmailCaseSender).
        assertThat(smtp.get("mail.smtp.socketFactory")).isSameAs(sockets);
        assertThat(mail.getDefaultEncoding()).isEqualTo("UTF-8");
    }
}
