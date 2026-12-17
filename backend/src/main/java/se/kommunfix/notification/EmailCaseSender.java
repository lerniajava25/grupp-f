package se.kommunfix.notification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailPreparationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import se.kommunfix.storage.StorageService;
import se.kommunfix.storage.StoredObject;

/**
 * Sends a case by email ({@code kommunfix.notification.sender=email}): locally to the MailDev test
 * mailbox, never to a real municipality ({@link RecipientGuard}, and the V3 database CHECK).
 *
 * <p>One send: check the recipient, read the stored JPEG (before any connection to the mail
 * server), build a plain-text message with the image attached and a Message-ID made from the case
 * id, and send it within {@code send-deadline}. Errors are sorted for the delivery's retries:
 * {@link PermanentDeliveryFailureException} when retrying cannot help (a 5xx reply to the recipient
 * or the message, a missing image, an address outside the test domain), otherwise {@link
 * DeliveryFailedException} (or the storage's own exception), which keeps the normal retries. When
 * unsure, an error counts as temporary: a false "permanent" would strand a case.
 *
 * <p>Logs nothing; the delivery logs the case id and the exception type. Exception messages never
 * contain an address or case content (an SMTP reply can quote the address, so it is never copied).
 */
public class EmailCaseSender implements CaseSender {

    /** The stored JPEG is at most 2560 px; anything larger than this is not one of ours. */
    private static final int MAX_IMAGE_BYTES = 10 * 1024 * 1024;

    private final JavaMailSender mailSender;
    private final SendSockets sockets;
    private final StorageService storage;
    private final String from;
    private final String messageIdDomain;
    private final Duration sendDeadline;

    public EmailCaseSender(
            JavaMailSender mailSender,
            SendSockets sockets,
            StorageService storage,
            EmailSenderProperties properties) {
        this.mailSender = mailSender;
        this.sockets = sockets;
        this.storage = storage;
        this.from = RecipientGuard.requireTestAddress(properties.from());
        this.messageIdDomain = properties.messageIdDomain();
        this.sendDeadline = properties.sendDeadline();
    }

    @Override
    public Duration maxSendTime() {
        return sendDeadline;
    }

    @Override
    public void send(CaseMessage message) {
        String to = RecipientGuard.requireTestAddress(message.recipient());
        byte[] image = readImage(message);
        MimeMessage mime = build(message, to, image);
        sendWithinDeadline(mime);
    }

    private byte[] readImage(CaseMessage message) {
        Optional<StoredObject> stored = storage.open(message.imageKey().toString());
        if (stored.isEmpty()) {
            throw new PermanentDeliveryFailureException(
                    "The case's image is not in storage", DeliveryFailure.IMAGE_MISSING);
        }
        try (StoredObject object = stored.get()) {
            byte[] bytes = object.content().readNBytes(MAX_IMAGE_BYTES + 1);
            if (bytes.length > MAX_IMAGE_BYTES) {
                throw new PermanentDeliveryFailureException("The case's image is too large");
            }
            return bytes;
        } catch (IOException e) {
            throw new DeliveryFailedException("The case's image could not be read");
        }
    }

    private MimeMessage build(CaseMessage message, String to, byte[] image) {
        CaseEmail email = CaseEmail.of(message, messageIdDomain);
        MimeMessage mime = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(mime, true, "UTF-8");
            helper.setFrom(from);
            helper.setTo(to);
            helper.setSubject(email.subject());
            helper.setText(email.body(), false);
            helper.addAttachment(
                    email.attachmentName(), new ByteArrayResource(image), "image/jpeg");
            // JavaMailSenderImpl keeps an explicitly set Message-ID when it sends.
            mime.setHeader("Message-ID", email.messageId());
            mime.setHeader("Auto-Submitted", "auto-generated");
        } catch (MessagingException e) {
            throw new PermanentDeliveryFailureException("The message could not be built");
        }
        return mime;
    }

    /**
     * Sends on a virtual thread and waits at most {@code send-deadline}. At the deadline the
     * connection to the mail server is <b>closed</b> ({@link SendSockets}): every read and write of
     * the send ends at once and nothing more of the message goes out. The thread is also
     * interrupted. The attempt counts as failed for now.
     *
     * <p>One window stays, as in every SMTP client: if the end of the message was already sent and
     * the deadline hits before the server's reply arrives, the server may have accepted it. The
     * retry then sends a second mail with the same Message-ID, so the recipient can spot it
     * (docs/case-lifecycle.md, "at least once").
     */
    private void sendWithinDeadline(MimeMessage mime) {
        SendSockets.Send send = new SendSockets.Send();
        FutureTask<Void> task =
                new FutureTask<>(() -> {
                    sockets.bind(send);
                    try {
                        mailSender.send(mime);
                    } finally {
                        sockets.end();
                    }
                    return null;
                });
        Thread.ofVirtual().name("case-email").start(task);
        try {
            task.get(sendDeadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            send.closeAll();
            task.cancel(true);
            throw new DeliveryFailedException(
                    "The mail server did not finish within " + sendDeadline);
        } catch (InterruptedException e) {
            send.closeAll();
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new DeliveryFailedException("Interrupted while sending");
        } catch (ExecutionException e) {
            throw sorted(e.getCause());
        }
    }

    /** Permanent if retrying cannot help, otherwise temporary (see the class comment). */
    static DeliveryFailedException sorted(Throwable failure) {
        if (failure instanceof MailParseException || failure instanceof MailPreparationException) {
            return new PermanentDeliveryFailureException("The message was refused as invalid");
        }
        for (Throwable cause : causes(failure)) {
            if (cause instanceof AddressException) {
                return new PermanentDeliveryFailureException(
                        "An address was refused as invalid", DeliveryFailure.RECIPIENT_REJECTED);
            }
            int code = permanentReplyCode(cause);
            if (code > 0) {
                return new PermanentDeliveryFailureException(
                        "The mail server refused the message permanently (SMTP " + code + ")",
                        cause instanceof SMTPAddressFailedException
                                ? DeliveryFailure.RECIPIENT_REJECTED
                                : DeliveryFailure.OTHER);
            }
        }
        return new DeliveryFailedException(
                "Not delivered for now (" + failure.getClass().getSimpleName() + ")");
    }

    /**
     * A 5xx reply to the recipient (RCPT TO) or to the message (DATA). A 5xx reply to our sender
     * address (MAIL FROM, SMTPSenderFailedException) is our own configuration and hits every case,
     * so it stays temporary.
     */
    private static int permanentReplyCode(Throwable cause) {
        int code = 0;
        if (cause instanceof SMTPAddressFailedException address) {
            code = address.getReturnCode();
        } else if (cause instanceof SMTPSendFailedException send) {
            code = send.getReturnCode();
        }
        return code >= 500 && code < 600 ? code : 0;
    }

    /**
     * Every throwable in the chain: causes, Jakarta Mail's next exceptions, and the per-message
     * exceptions of a {@link MailSendException}. Each one once.
     */
    private static Set<Throwable> causes(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> todo = new ArrayDeque<>();
        todo.push(failure);
        while (!todo.isEmpty()) {
            Throwable next = todo.pop();
            if (!seen.add(next)) {
                continue;
            }
            if (next.getCause() != null) {
                todo.push(next.getCause());
            }
            if (next instanceof MessagingException messaging
                    && messaging.getNextException() != null) {
                todo.push(messaging.getNextException());
            }
            if (next instanceof MailSendException send) {
                for (Exception perMessage : send.getMessageExceptions()) {
                    todo.push(perMessage);
                }
            }
        }
        return seen;
    }
}
