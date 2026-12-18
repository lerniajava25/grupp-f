package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredObject;

/**
 * What kind of failure the email sender reports ({@link DeliveryFailure}): the case stores it as a
 * short code for staff, so it must never carry an address or the server's reply.
 */
class EmailFailureKindTest {

    private static final UUID IMAGE_KEY = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4};

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final StorageService storage = mock(StorageService.class);

    private EmailCaseSender sender() {
        return new EmailCaseSender(
                mailSender,
                new SendSockets(),
                storage,
                new EmailSenderProperties(
                        "localhost",
                        1025,
                        "noreply@kommunfix.example",
                        "kommunfix.example",
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(60)));
    }

    private static CaseMessage message() {
        return new CaseMessage(
                UUID.fromString("11111111-1111-4111-8111-111111111111"),
                "kommun-1480@kommunfix.example",
                "Göteborg",
                "Trasig gatlykta",
                "Gatubelysning",
                "Lyktan lyser inte.",
                63.825847,
                20.263035,
                IMAGE_KEY,
                Instant.parse("2026-12-06T10:15:30Z"));
    }

    @BeforeEach
    void storageHasTheImage() {
        when(mailSender.createMimeMessage())
                .thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        when(storage.open(IMAGE_KEY.toString()))
                .thenAnswer(call ->
                        Optional.of(new StoredObject(new ByteArrayInputStream(JPEG), JPEG.length)));
    }

    private DeliveryFailedException failure() {
        return catchThrowableOfType(DeliveryFailedException.class, () -> sender().send(message()));
    }

    @Test
    void aMissingImageIsReportedAsImageMissing() {
        when(storage.open(IMAGE_KEY.toString())).thenReturn(Optional.empty());

        assertThat(failure().failure()).isEqualTo(DeliveryFailure.IMAGE_MISSING);
    }

    @Test
    void aRecipientTheServerRejectsIsReportedAsRecipientRejected() throws Exception {
        InternetAddress to = new InternetAddress("kommun-1480@kommunfix.example");
        SendFailedException invalid =
                new SendFailedException(
                        "Invalid Addresses",
                        new SMTPAddressFailedException(
                                to, "RCPT TO", 550, "550 No such user kommun-1480"),
                        null,
                        null,
                        new InternetAddress[] {to});
        doThrow(new MailSendException(Map.of(new Object(), invalid)))
                .when(mailSender)
                .send(any(MimeMessage.class));

        DeliveryFailedException failure = failure();

        assertThat(failure).isInstanceOf(PermanentDeliveryFailureException.class);
        assertThat(failure.failure()).isEqualTo(DeliveryFailure.RECIPIENT_REJECTED);
    }

    @Test
    void aRejectedMessageIsAnotherKindOfFailure() {
        doThrow(
                        new MailSendException(
                                Map.of(
                                        new Object(),
                                        new SMTPSendFailedException(
                                                "DATA",
                                                554,
                                                "554 Message rejected",
                                                null,
                                                null,
                                                null,
                                                null))))
                .when(mailSender)
                .send(any(MimeMessage.class));

        DeliveryFailedException failure = failure();

        assertThat(failure).isInstanceOf(PermanentDeliveryFailureException.class);
        assertThat(failure.failure()).isEqualTo(DeliveryFailure.OTHER);
    }

    @Test
    void anExceptionWithoutAKindIsOther() {
        assertThat(new DeliveryFailedException("x").failure()).isEqualTo(DeliveryFailure.OTHER);
        assertThat(new PermanentDeliveryFailureException("x").failure())
                .isEqualTo(DeliveryFailure.OTHER);
    }
}
