package se.kommunfix.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.BodyPart;
import jakarta.mail.MessagingException;
import jakarta.mail.SendFailedException;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.io.ByteArrayInputStream;
import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StorageUnavailableException;
import se.kommunfix.storage.StoredObject;

/**
 * The email sender without a mail server: {@link JavaMailSender} and storage are mocks. Real SMTP
 * replies are tested in EmailCaseSenderSmtpStubTest, the whole path in
 * EmailDeliveryIntegrationTest.
 */
@ExtendWith(OutputCaptureExtension.class)
class EmailCaseSenderTest {

    private static final UUID CASE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID IMAGE_KEY = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4};
    private static final Duration DEADLINE = Duration.ofSeconds(60);

    private final JavaMailSender mailSender = mock(JavaMailSender.class);
    private final StorageService storage = mock(StorageService.class);

    private static EmailSenderProperties properties(Duration deadline) {
        return new EmailSenderProperties(
                "localhost",
                1025,
                "noreply@kommunfix.example",
                "kommunfix.example",
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                Duration.ofSeconds(5),
                deadline);
    }

    private EmailCaseSender sender() {
        return new EmailCaseSender(mailSender, new SendSockets(), storage, properties(DEADLINE));
    }

    private static CaseMessage message(String recipient) {
        return new CaseMessage(
                CASE_ID,
                recipient,
                "Göteborg",
                "Anna Anderssons gatlykta",
                "Gatubelysning",
                "Lyktan utanför Storgatan 1 lyser inte.",
                63.825847,
                20.263035,
                IMAGE_KEY,
                Instant.parse("2026-12-06T10:15:30Z"));
    }

    private static CaseMessage message() {
        return message("kommun-1480@kommunfix.example");
    }

    @BeforeEach
    void storageHasTheImage() {
        when(mailSender.createMimeMessage())
                .thenAnswer(call -> new MimeMessage(Session.getInstance(new Properties())));
        when(storage.open(IMAGE_KEY.toString()))
                .thenAnswer(call ->
                        Optional.of(new StoredObject(new ByteArrayInputStream(JPEG), JPEG.length)));
    }

    private MimeMessage sentMessage() {
        ArgumentCaptor<MimeMessage> sent = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(sent.capture());
        return sent.getValue();
    }

    private void mailServerThrows(RuntimeException e) {
        doThrow(e).when(mailSender).send(any(MimeMessage.class));
    }

    /** What JavaMailSenderImpl throws when the server refuses a recipient in RCPT TO. */
    private static MailSendException recipientRejected(int code) throws Exception {
        InternetAddress to = new InternetAddress("kommun-1480@kommunfix.example");
        SendFailedException invalid =
                new SendFailedException(
                        "Invalid Addresses",
                        new SMTPAddressFailedException(
                                to, "RCPT TO", code, code + " No such user kommun-1480"),
                        null,
                        null,
                        new InternetAddress[] {to});
        return new MailSendException(Map.of(new Object(), invalid));
    }

    // ---------------------------------------------------------------- the message

    @Test
    void sendsOnePlainTextMessageToTheMunicipalityWithTheImageAttached() throws Exception {
        sender().send(message());

        MimeMessage sent = sentMessage();
        assertThat(sent.getAllRecipients())
                .extracting(Object::toString)
                .containsExactly("kommun-1480@kommunfix.example");
        assertThat(sent.getFrom())
                .extracting(Object::toString)
                .containsExactly("noreply@kommunfix.example");
        assertThat(sent.getSubject()).isEqualTo("KommunFix-ärende: Anna Anderssons gatlykta");
        assertThat(sent.getHeader("Message-ID"))
                .containsExactly("<case-11111111-1111-4111-8111-111111111111@kommunfix.example>");
        assertThat(sent.getHeader("Auto-Submitted")).containsExactly("auto-generated");

        // Part headers get their final values when the message is saved; JavaMailSenderImpl does
        // that when it really sends (the Message-ID above is checked before, as saving resets it).
        sent.saveChanges();

        MimeMultipart parts = (MimeMultipart) sent.getContent();
        String text = null;
        BodyPart attachment = null;
        for (int i = 0; i < parts.getCount(); i++) {
            BodyPart part = parts.getBodyPart(i);
            if (part.getContent() instanceof MimeMultipart inner) {
                text = (String) inner.getBodyPart(0).getContent();
                assertThat(inner.getBodyPart(0).getContentType()).startsWith("text/plain");
            } else if (part.getContent() instanceof String plain) {
                text = plain;
                assertThat(part.getContentType()).startsWith("text/plain");
            } else {
                attachment = part;
            }
        }
        assertThat(text).contains("Kommun: Göteborg").contains("Lyktan utanför Storgatan 1");
        BodyPart image = java.util.Objects.requireNonNull(attachment, "no attachment");
        assertThat(image.getFileName())
                .isEqualTo("arende-11111111-1111-4111-8111-111111111111.jpg");
        assertThat(image.getContentType()).startsWith("image/jpeg");
        assertThat(image.getInputStream().readAllBytes()).isEqualTo(JPEG);
    }

    @Test
    void itsLongestSendIsItsDeadline() {
        assertThat(sender().maxSendTime()).isEqualTo(DEADLINE);
    }

    // ---------------------------------------------------------------- permanent errors

    @Test
    void anAddressOutsideTheTestDomainIsNeverSent() {
        assertThatThrownBy(() -> sender().send(message("arenden@goteborg.se")))
                .isInstanceOf(PermanentDeliveryFailureException.class);

        verify(mailSender, never()).send(any(MimeMessage.class));
        verify(storage, never()).open(anyString());
    }

    @Test
    void aMissingImageIsPermanentAndNothingIsSent() {
        when(storage.open(IMAGE_KEY.toString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(PermanentDeliveryFailureException.class);
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void aRecipientTheServerRejectsWith5xxIsPermanent() throws Exception {
        mailServerThrows(recipientRejected(550));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(PermanentDeliveryFailureException.class)
                .hasMessageContaining("550")
                .hasMessageNotContaining("kommun-1480");
    }

    @Test
    void aMessageTheServerRejectsWith5xxIsPermanent() {
        mailServerThrows(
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
                                        null))));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(PermanentDeliveryFailureException.class);
    }

    @Test
    void aMessageThatCannotBeParsedIsPermanent() {
        mailServerThrows(new MailParseException("bad", new MessagingException("bad")));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(PermanentDeliveryFailureException.class);
    }

    // ---------------------------------------------------------------- temporary errors

    @Test
    void aRecipientTheServerDefersWith4xxIsTemporary() throws Exception {
        mailServerThrows(recipientRejected(450));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
    }

    @Test
    void aRejectedSenderAddressIsOurConfigurationAndTemporary() throws Exception {
        mailServerThrows(
                new MailSendException(
                        Map.of(
                                new Object(),
                                new SMTPSenderFailedException(
                                        new InternetAddress("noreply@kommunfix.example"),
                                        "MAIL FROM",
                                        553,
                                        "553 not allowed"))));

        assertThatThrownBy(() -> sender().send(message()))
                .isNotInstanceOf(PermanentDeliveryFailureException.class)
                .isInstanceOf(DeliveryFailedException.class);
    }

    @Test
    void aMailServerThatCannotBeReachedIsTemporary() {
        mailServerThrows(
                new MailSendException(
                        "Mail server connection failed",
                        new MessagingException(
                                "Couldn't connect", new ConnectException("refused"))));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
    }

    @Test
    void anAuthenticationErrorIsTemporary() {
        mailServerThrows(new MailAuthenticationException("no"));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
    }

    @Test
    void anUnknownErrorIsTemporary() {
        mailServerThrows(new IllegalStateException("something new"));

        assertThatThrownBy(() -> sender().send(message()))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
    }

    @Test
    void storageThatDoesNotAnswerIsTemporary() {
        when(storage.open(IMAGE_KEY.toString()))
                .thenThrow(new StorageUnavailableException(new RuntimeException("down")));

        assertThatThrownBy(() -> sender().send(message()))
                .isNotInstanceOf(PermanentDeliveryFailureException.class);
        verify(mailSender, never()).send(any(MimeMessage.class));
    }

    @Test
    void aSendThatOutlastsTheDeadlineIsStoppedAndTemporary() throws Exception {
        CountDownLatch interrupted = new CountDownLatch(1);
        doAnswer(
                        call -> {
                            try {
                                Thread.sleep(Duration.ofMinutes(5));
                            } catch (InterruptedException e) {
                                interrupted.countDown();
                            }
                            return null;
                        })
                .when(mailSender)
                .send(any(MimeMessage.class));
        EmailCaseSender sender =
                new EmailCaseSender(
                        mailSender, new SendSockets(), storage, properties(Duration.ofMillis(300)));

        long started = System.nanoTime();
        assertThatThrownBy(() -> sender.send(message()))
                .isInstanceOf(DeliveryFailedException.class)
                .isNotInstanceOf(PermanentDeliveryFailureException.class);

        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
        assertThat(interrupted.await(5, TimeUnit.SECONDS)).isTrue();
    }

    // ---------------------------------------------------------------- privacy

    @Test
    void neitherTheAddressNorTheContentIsEverLogged(CapturedOutput output) throws Exception {
        sender().send(message());
        mailServerThrows(recipientRejected(550));
        assertThatThrownBy(() -> sender().send(message()));

        assertThat(output)
                .doesNotContain("kommun-1480")
                .doesNotContain("Anna")
                .doesNotContain("Storgatan")
                .doesNotContain("63.825847")
                .doesNotContain("Göteborg");
    }
}
