package se.kommunfix.user;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/** Reads and writes {@link Account} rows. Used by {@link AccountService} only. */
public interface AccountRepository extends JpaRepository<Account, UUID> {

    Optional<Account> findByEmail(String email);

    /**
     * Reads an account and locks its row until the transaction ends, so parallel logins of the same
     * account count their failures one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Account> findLockedByEmail(String email);
}
