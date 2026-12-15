package se.kommunfix.verification;

import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Reads and writes {@link EmailVerification} rows. Used only by {@link VerificationService}. */
interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

    /**
     * The newest code of an address (the last one written), locked until the transaction ends
     * ({@code SELECT ... FOR UPDATE}): parallel guesses are counted one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<EmailVerification> findFirstByEmailOrderBySeqDesc(String email);

    /** Code mails to an address since {@code since}. */
    long countByEmailAndCreatedAtAfter(String email, Instant since);

    /** The oldest code mail to an address since {@code since}. */
    Optional<EmailVerification> findFirstByEmailAndCreatedAtAfterOrderByCreatedAtAsc(
            String email, Instant since);

    @Modifying
    @Query("delete from EmailVerification v where v.createdAt < :cutoff")
    int deleteCreatedBefore(Instant cutoff);
}
