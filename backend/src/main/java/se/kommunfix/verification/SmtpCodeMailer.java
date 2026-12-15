package se.kommunfix.verification;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.util.Properties;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;

/**
 * Sends the code as a short plain-text mail through the configured SMTP server. Logs nothing, and
 * an error never carries the address or the SMTP reply (which can quote the address).
 */
final class SmtpCodeMailer implements CodeMailer {

    private final JavaMailSender mailSender;
    private final String from;

    SmtpCodeMailer(JavaMailSender mailSender, VerificationMailProperties properties) {
        this.mailSender = mailSender;
        this.from = properties.from();
    }

    /** The SMTP client with every wait limited (Jakarta Mail's defaults are infinite). */
    static JavaMailSenderImpl client(VerificationMailProperties properties) {
        JavaMailSenderImpl mail = new JavaMailSenderImpl();
        mail.setHost(properties.host());
        mail.setPort(properties.port());
        mail.setDefaultEncoding("UTF-8");
        String millis = Long.toString(properties.timeout().toMillis());
        Properties smtp = new Properties();
        smtp.setProperty("mail.smtp.connectiontimeout", millis);
        smtp.setProperty("mail.smtp.timeout", millis);
        smtp.setProperty("mail.smtp.writetimeout", millis);
        smtp.setProperty("mail.smtp.quitwait", "false");
        // Never on: the protocol log would contain the address and the code.
        smtp.setProperty("mail.debug", "false");
        mail.setJavaMailProperties(smtp);
        return mail;
    }

    @Override
    public void send(String email, String code) {
        MimeMessage message = mailSender.createMimeMessage();
        try {
            MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
            helper.setFrom(from);
            helper.setTo(singleAddress(email));
            helper.setSubject("Din kod till KommunFix");
            helper.setText(text(code), false);
            message.setHeader("Auto-Submitted", "auto-generated");
        } catch (MessagingException e) {
            throw new CodeMailFailedException("The code mail could not be built");
        }
        try {
            mailSender.send(message);
        } catch (MailException e) {
            throw new CodeMailFailedException(
                    "The code mail could not be sent (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** Exactly one plain address, strictly parsed: never a list, never a header. */
    private static InternetAddress singleAddress(String email) {
        try {
            InternetAddress[] parsed = InternetAddress.parse(email, true);
            if (parsed.length != 1 || !parsed[0].getAddress().equals(email)) {
                throw new CodeMailFailedException("The address is not one plain address");
            }
            parsed[0].validate();
            return parsed[0];
        } catch (jakarta.mail.internet.AddressException e) {
            throw new CodeMailFailedException("The address is not one plain address");
        }
    }

    private static String text(String code) {
        return String.join(
                "\n",
                "Hej!",
                "",
                "Din kod till KommunFix är: " + code,
                "",
                "Skriv in koden i appen för att skicka ditt ärende. Koden gäller i 10 minuter.",
                "",
                "Om du inte har anmält något kan du strunta i det här mejlet.",
                "",
                "--",
                "Detta meddelande skickades automatiskt av KommunFix.",
                "");
    }
}
