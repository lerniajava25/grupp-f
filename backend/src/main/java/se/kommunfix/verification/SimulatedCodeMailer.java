package se.kommunfix.verification;

/**
 * Sends nothing ({@code kommunfix.verification.mail.sender=simulated}, as in tests). Logs nothing
 * either: the address and the code are both secret. With it, a guest cannot confirm a code; run
 * with {@code NOTIFICATION_SENDER=email} and MailDev to try the flow (docs/demo.md).
 */
final class SimulatedCodeMailer implements CodeMailer {

    @Override
    public void send(String email, String code) {
        // Nothing is sent.
    }
}
