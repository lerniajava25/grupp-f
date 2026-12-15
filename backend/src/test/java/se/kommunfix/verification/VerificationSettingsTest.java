package se.kommunfix.verification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;

/** The settings in application.properties: code mails use the same SMTP server as cases. */
class VerificationSettingsTest {

    private static Properties applicationProperties() throws IOException {
        Properties properties = new Properties();
        try (InputStream in =
                VerificationSettingsTest.class.getResourceAsStream("/application.properties")) {
            properties.load(in);
        }
        return properties;
    }

    @Test
    void codeMailsFollowTheCaseSenderAndItsSmtpServer() throws IOException {
        Properties properties = applicationProperties();

        assertThat(properties.getProperty("kommunfix.verification.mail.sender"))
                .isEqualTo("${kommunfix.notification.sender}");
        assertThat(properties.getProperty("kommunfix.verification.mail.host"))
                .isEqualTo("${kommunfix.notification.email.host}");
        assertThat(properties.getProperty("kommunfix.verification.mail.port"))
                .isEqualTo("${kommunfix.notification.email.port}");
        assertThat(properties.getProperty("kommunfix.verification.mail.from"))
                .isEqualTo("${kommunfix.notification.email.from}");
    }

    @Test
    void theRulesOfACodeAreTheDocumentedOnes() {
        assertThat(VerificationService.CODE_VALIDITY).hasMinutes(10);
        assertThat(VerificationService.MAX_ATTEMPTS).isEqualTo(5);
        assertThat(VerificationService.MAX_CODE_MAILS).isEqualTo(3);
        assertThat(VerificationService.CODE_MAIL_WINDOW).hasMinutes(10);
        assertThat(VerificationService.KEEP_CODES_FOR).hasHours(24);
    }
}
