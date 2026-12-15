package se.kommunfix.verification;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends and confirms six-digit email codes (docs/security.md). The rules:
 *
 * <ul>
 *   <li>a code is random ({@link SecureRandom}) and stored only as a hash ({@link CodeHasher});
 *   <li>it is valid for {@link #CODE_VALIDITY}, and works once;
 *   <li>only the newest code of an address works;
 *   <li>after {@link #MAX_ATTEMPTS} wrong attempts it no longer works, not even the right one;
 *   <li>at most {@link #MAX_CODE_MAILS} code mails to an address per {@link #CODE_MAIL_WINDOW}.
 * </ul>
 *
 * <p>Addresses are compared trimmed and in lower case. Nothing is logged: the address is personal
 * data and the code is a secret. Every call commits on its own, so a wrong attempt counts even
 * though the caller then fails.
 */
@Service
public class VerificationService {

    static final Duration CODE_VALIDITY = Duration.ofMinutes(10);
    static final int MAX_ATTEMPTS = 5;
    static final int MAX_CODE_MAILS = 3;
    static final Duration CODE_MAIL_WINDOW = Duration.ofMinutes(10);
    static final Duration KEEP_CODES_FOR = Duration.ofHours(24);

    private static final Pattern CODE = Pattern.compile("[0-9]{6}");

    private final EmailVerificationRepository repository;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final CodeMailer mailer;
    private final CodeHasher hasher;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public VerificationService(
            EmailVerificationRepository repository,
            JdbcTemplate jdbc,
            PlatformTransactionManager transactionManager,
            CodeMailer mailer,
            CodeHasher hasher,
            Clock clock) {
        this.repository = repository;
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
        this.mailer = mailer;
        this.hasher = hasher;
        this.clock = clock;
    }

    /**
     * Mails a new code to the address. The code mail counts towards the limit also if sending it
     * fails.
     *
     * @throws TooManyCodeMailsException if the address already got {@link #MAX_CODE_MAILS} code
     *     mails in the last {@link #CODE_MAIL_WINDOW}; nothing is sent
     * @throws CodeMailFailedException if the mail could not be sent
     */
    public void sendCode(String email) {
        String address = normalized(email);
        String code = "%06d".formatted(random.nextInt(1_000_000));
        transactions.executeWithoutResult(status -> store(address, code));
        mailer.send(address, code);
    }

    private void store(String address, String code) {
        // One sender per address at a time, so parallel requests cannot pass the limit together.
        jdbc.query("select pg_advisory_xact_lock(hashtext(?))", rs -> null, address);
        Instant now = clock.instant();
        Instant windowStart = now.minus(CODE_MAIL_WINDOW);
        if (repository.countByEmailAndCreatedAtAfter(address, windowStart) >= MAX_CODE_MAILS) {
            Instant oldest =
                    repository
                            .findFirstByEmailAndCreatedAtAfterOrderByCreatedAtAsc(
                                    address, windowStart)
                            .orElseThrow()
                            .getCreatedAt();
            Duration wait = Duration.between(now, oldest.plus(CODE_MAIL_WINDOW));
            throw new TooManyCodeMailsException(
                    wait.compareTo(Duration.ofSeconds(1)) < 0 ? Duration.ofSeconds(1) : wait);
        }
        repository.save(
                new EmailVerification(
                        address, hasher.hash(address, code), now, now.plus(CODE_VALIDITY)));
    }

    /** Checks a code against the newest code of the address. A wrong code counts as an attempt. */
    public VerificationResult confirm(String email, String code) {
        if (code == null || !CODE.matcher(code).matches()) {
            return VerificationResult.WRONG_CODE;
        }
        String address = normalized(email);
        return transactions.execute(status -> check(address, code));
    }

    private VerificationResult check(String address, String code) {
        EmailVerification newest = repository.findFirstByEmailOrderBySeqDesc(address).orElse(null);
        if (newest == null || newest.isVerified()) {
            return VerificationResult.EXPIRED;
        }
        if (newest.getFailedAttempts() >= MAX_ATTEMPTS) {
            return VerificationResult.TOO_MANY_ATTEMPTS;
        }
        if (!clock.instant().isBefore(newest.getExpiresAt())) {
            return VerificationResult.EXPIRED;
        }
        if (hasher.matches(address, code, newest.getCodeHash())) {
            newest.markVerified(clock.instant());
            return VerificationResult.VERIFIED;
        }
        newest.countFailedAttempt();
        return newest.getFailedAttempts() >= MAX_ATTEMPTS
                ? VerificationResult.TOO_MANY_ATTEMPTS
                : VerificationResult.WRONG_CODE;
    }

    /** Deletes code rows older than {@link #KEEP_CODES_FOR}; returns how many. */
    public int deleteOldCodes() {
        Integer deleted =
                transactions.execute(status ->
                        repository.deleteCreatedBefore(clock.instant().minus(KEEP_CODES_FOR)));
        return deleted == null ? 0 : deleted;
    }

    private static String normalized(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }
}
