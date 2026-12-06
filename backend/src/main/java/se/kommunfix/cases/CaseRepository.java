package se.kommunfix.cases;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

/**
 * Reads and writes {@link Case} rows. Spring Data creates the implementation at startup. Only
 * {@link CaseService} uses it; controllers never do (ArchUnit).
 */
public interface CaseRepository extends JpaRepository<Case, UUID> {

    /**
     * Reads a case and locks its row until the transaction ends ({@code SELECT ... FOR UPDATE}). A
     * second transaction that wants the same case waits, then sees the first one's result. Used
     * before sending, so a case is never sent twice at the same time.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Case> findLockedById(UUID id);
}
