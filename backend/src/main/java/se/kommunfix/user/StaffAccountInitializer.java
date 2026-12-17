package se.kommunfix.user;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Creates the first staff account at startup from {@link StaffProperties}; staff accounts are never
 * created through the API (docs/security.md).
 *
 * <ul>
 *   <li>Both settings empty: no staff account (one INFO line).
 *   <li>Only one set, or the password breaks {@link PasswordPolicy}: the start stops.
 *   <li>The email has no account: a STAFF account is created.
 *   <li>The email is already a STAFF account: nothing changes; its password is never overwritten,
 *       so a restart never resets it.
 *   <li>The email belongs to a CITIZEN: the start stops; an account is never promoted silently.
 * </ul>
 *
 * Neither value is ever logged or put in an error message.
 */
@Component
@EnableConfigurationProperties(StaffProperties.class)
class StaffAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StaffAccountInitializer.class);

    private final AccountService accounts;
    private final StaffProperties staff;

    StaffAccountInitializer(AccountService accounts, StaffProperties staff) {
        this.accounts = accounts;
        this.staff = staff;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!staff.emailSet() && !staff.passwordSet()) {
            log.info("No staff account configured (KOMMUNFIX_STAFF_EMAIL and _PASSWORD are empty)");
            return;
        }
        if (!staff.emailSet()) {
            throw new IllegalStateException(
                    "KOMMUNFIX_STAFF_PASSWORD is set but KOMMUNFIX_STAFF_EMAIL is empty.");
        }
        if (!staff.passwordSet()) {
            throw new IllegalStateException(
                    "KOMMUNFIX_STAFF_EMAIL is set but KOMMUNFIX_STAFF_PASSWORD is empty.");
        }
        Optional<Account> existing = accounts.find(staff.email());
        if (existing.isPresent()) {
            if (existing.get().getRole() != Role.STAFF) {
                throw new IllegalStateException(
                        "KOMMUNFIX_STAFF_EMAIL belongs to a citizen account; it is never promoted"
                                + " to staff. Use another email.");
            }
            log.info("Staff account exists; left unchanged");
            return;
        }
        if (!PasswordPolicy.isAcceptable(staff.password())) {
            throw new IllegalStateException(
                    "KOMMUNFIX_STAFF_PASSWORD must be 12-64 characters and at most 72 bytes.");
        }
        AccountPrincipal created = accounts.create(staff.email(), staff.password(), Role.STAFF);
        log.info("Staff account created ({})", created.id());
    }
}
