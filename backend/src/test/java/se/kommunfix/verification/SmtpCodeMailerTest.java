package se.kommunfix.verification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** The code mail: what it says and to whom, and that a failure never names the address. */
class SmtpCodeMailerTest {

    private static final VerificationMailProperties PROPERTIES =
            new VerificationMailProperties(
                    "email", "maildev", 1025, "noreply@kommunfix.example", Duration.ofSeconds(5));

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final SmtpCodeMailer mailer = new SmtpCodeMailer(mailSender, PROPERTIES);

    @BeforeEach
    void realMimeMessages() {
        when(mailSender.createMimeMessage())
                .thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
    }

    private MimeMessage sent() {
        ArgumentCaptor<MimeMessage> message = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(message.capture());
        return message.getValue();
    }

    @Test
    void theMailGoesToTheAddressFromKommunFixWithTheCodeInPlainText() throws Exception {
        mailer.send("anna.andersson@example.se", "042917");

        MimeMessage message = sent();
        assertThat(message.getAllRecipients())
                .containsExactly(new InternetAddress("anna.andersson@example.se"));
        assertThat(message.getFrom())
                .containsExactly(new InternetAddress("noreply@kommunfix.example"));
        assertThat(message.getSubject()).isEqualTo("Din kod till KommunFix");
        assertThat(message.getContentType()).startsWith("text/plain");
        assertThat(message.getHeader("Auto-Submitted")).containsExactly("auto-generated");
        String text = (String) message.getContent();
        assertThat(text)
                .contains("042917")
                .contains("10 minuter")
                .contains("Om du inte har anmält något kan du strunta i det här mejlet.");
    }

    @Test
    void theSubjectDoesNotContainTheCode() throws Exception {
        mailer.send("anna.andersson@example.se", "042917");

        assertThat(sent().getSubject()).doesNotContain("042917");
    }

    @Test
    void aFailedSendIsReportedWithoutTheAddress() {
        doThrow(new MailSendException("550 anna.andersson@example.se: no such user"))
                .when(mailSender)
                .send(any(MimeMessage.class));

        assertThatThrownBy(() -> mailer.send("anna.andersson@example.se", "042917"))
                .isInstanceOf(CodeMailFailedException.class)
                .hasMessageNotContaining("anna")
                .hasNoCause();
    }

    @Test
    void anAddressThatIsNotOnePlainAddressIsNeverSent() {
        assertThatThrownBy(() -> mailer.send("anna@example.se, eva@example.se", "042917"))
                .isInstanceOf(CodeMailFailedException.class)
                .hasMessageNotContaining("anna");
        assertThatThrownBy(() -> mailer.send("anna@example.se\r\nBcc: eva@example.se", "042917"))
                .isInstanceOf(CodeMailFailedException.class);
    }

    @Test
    void theSmtpClientWaitsAtMostTheTimeoutAndNeverLogsTheProtocol() {
        JavaMailSenderImpl client = SmtpCodeMailer.client(PROPERTIES);

        assertThat(client.getHost()).isEqualTo("maildev");
        assertThat(client.getPort()).isEqualTo(1025);
        Properties smtp = client.getJavaMailProperties();
        assertThat(smtp.getProperty("mail.smtp.connectiontimeout")).isEqualTo("5000");
        assertThat(smtp.getProperty("mail.smtp.timeout")).isEqualTo("5000");
        assertThat(smtp.getProperty("mail.smtp.writetimeout")).isEqualTo("5000");
        assertThat(smtp.getProperty("mail.debug")).isEqualTo("false");
    }
}
