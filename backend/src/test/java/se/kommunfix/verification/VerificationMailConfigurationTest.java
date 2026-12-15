package se.kommunfix.verification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * Which {@link CodeMailer} runs: {@code kommunfix.verification.mail.sender} follows {@code
 * kommunfix.notification.sender} in application.properties, so code mails go to the same SMTP
 * server (MailDev) as cases, and tests never send a mail.
 */
class VerificationMailConfigurationTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner()
                    .withUserConfiguration(VerificationMailConfiguration.class)
                    .withPropertyValues(
                            "kommunfix.verification.mail.host=maildev",
                            "kommunfix.verification.mail.port=1025",
                            "kommunfix.verification.mail.from=noreply@kommunfix.example",
                            "kommunfix.verification.mail.timeout=5s");

    @Test
    void simulatedSendsNothing() {
        context.withPropertyValues("kommunfix.verification.mail.sender=simulated")
                .run(c ->
                        assertThat(c)
                                .getBean(CodeMailer.class)
                                .isInstanceOf(SimulatedCodeMailer.class));
    }

    @Test
    void emailSendsThroughSmtp() {
        context.withPropertyValues("kommunfix.verification.mail.sender=email")
                .run(c ->
                        assertThat(c).getBean(CodeMailer.class).isInstanceOf(SmtpCodeMailer.class));
    }

    @Test
    void anUnknownSenderStopsTheStart() {
        context.withPropertyValues("kommunfix.verification.mail.sender=pigeon")
                .run(c -> assertThat(c).hasFailed());
    }

    @Test
    void aMissingHostStopsTheStartWithEmail() {
        new ApplicationContextRunner()
                .withUserConfiguration(VerificationMailConfiguration.class)
                .withPropertyValues(
                        "kommunfix.verification.mail.sender=email",
                        "kommunfix.verification.mail.port=1025",
                        "kommunfix.verification.mail.from=noreply@kommunfix.example",
                        "kommunfix.verification.mail.timeout=5s")
                .run(c -> assertThat(c).hasFailed());
    }
}
