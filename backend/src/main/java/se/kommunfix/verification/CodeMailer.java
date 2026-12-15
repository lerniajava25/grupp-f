package se.kommunfix.verification;

/**
 * Sends a code mail. {@link SmtpCodeMailer} with {@code kommunfix.verification.mail.sender=email}
 * (to the configured SMTP server, MailDev locally), otherwise {@link SimulatedCodeMailer}.
 */
public interface CodeMailer {

    /**
     * @throws CodeMailFailedException if the mail could not be sent; the message never names the
     *     address
     */
    void send(String email, String code);
}
