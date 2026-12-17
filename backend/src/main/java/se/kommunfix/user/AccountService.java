package se.kommunfix.user;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registration and the password check with lockout (docs/security.md). Emails are normalised
 * (trimmed, lower-case) everywhere. Never logs an email or a password.
 */
@Service
public class AccountService {

    private final AccountRepository repository;
    private final PasswordEncoder encoder;
    private final LoginProperties properties;
    private final Clock clock;

    /** Checked against when the email is unknown or locked, so those answers take as long. */
    private final String dummyHash;

    public AccountService(
            AccountRepository repository,
            PasswordEncoder encoder,
            LoginProperties properties,
            Clock clock) {
        this.repository = repository;
        this.encoder = encoder;
        this.properties = properties;
        this.clock = clock;
        this.dummyHash = encoder.encode("not a real password, only for equal timing");
    }

    static String normalize(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * A new CITIZEN account. The format of the email is checked on the request.
     *
     * @throws InvalidAccountFieldsException if the password breaks {@link PasswordPolicy}
     * @throws EmailTakenException if the email already has an account
     */
    @Transactional
    public AccountPrincipal register(String email, String password) {
        return create(email, password, Role.CITIZEN);
    }

    /** A new account with the given role; also used for the first staff account. */
    @Transactional
    AccountPrincipal create(String email, String password, Role role) {
        if (!PasswordPolicy.isAcceptable(password)) {
            throw new InvalidAccountFieldsException(List.of("password"));
        }
        Account account =
                new Account(normalize(email), encoder.encode(password), role, clock.instant());
        try {
            return repository.saveAndFlush(account).toPrincipal();
        } catch (DataIntegrityViolationException e) {
            throw new EmailTakenException();
        }
    }

    /** The account with this email, if any. */
    @Transactional(readOnly = true)
    Optional<Account> find(String email) {
        return repository.findByEmail(normalize(email));
    }

    /**
     * Checks email and password. The account's row is locked, so parallel attempts count one after
     * the other. A locked account is refused without checking the password. The failure count is
     * saved even though the method then throws ({@code noRollbackFor}).
     *
     * @throws LoginFailedException for a wrong password, an unknown email or a locked account
     */
    @Transactional(noRollbackFor = LoginFailedException.class)
    public AccountPrincipal authenticate(String email, String password) {
        Instant now = clock.instant();
        Optional<Account> found = repository.findLockedByEmail(normalize(email));
        if (found.isEmpty() || found.get().isLockedAt(now)) {
            encoder.matches(password == null ? "" : password, dummyHash);
            throw new LoginFailedException();
        }
        Account account = found.get();
        if (password == null || !encoder.matches(password, account.getPasswordHash())) {
            account.recordFailedLogin(now, properties.maxFailures(), properties.lockDuration());
            throw new LoginFailedException();
        }
        account.recordSuccessfulLogin();
        return account.toPrincipal();
    }
}
