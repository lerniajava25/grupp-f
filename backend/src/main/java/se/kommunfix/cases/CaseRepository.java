package se.kommunfix.cases;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

/**
 * Reads and writes {@link Case} rows. Spring Data creates the implementation at startup. Used by
 * the case services and the background jobs; controllers never use it (ArchUnit).
 */
public interface CaseRepository extends JpaRepository<Case, UUID> {

    /**
     * Reads a case and locks its row until the transaction ends ({@code SELECT ... FOR UPDATE}). A
     * second transaction that wants the same case waits, then sees the first one's result.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Case> findLockedById(UUID id);

    /**
     * Cases waiting for delivery whose time has come (no due time counts as due now), oldest due
     * time first. The rows are locked until the transaction ends, and rows another transaction has
     * locked are skipped rather than waited for ({@code FOR UPDATE SKIP LOCKED}, lock timeout -2):
     * two backend instances never pick the same case.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query(
            """
            select c from Case c
            where c.status in (se.kommunfix.cases.CaseStatus.SUBMITTED,
                               se.kommunfix.cases.CaseStatus.DELIVERY_FAILED)
              and (c.nextAttemptAt is null or c.nextAttemptAt <= :now)
            order by c.nextAttemptAt asc nulls first
            """)
    List<Case> findDueForDelivery(Instant now, Limit limit);

    /** Ids of drafts created before {@code cutoff}, oldest first. Nothing is locked. */
    @Query(
            """
            select c.id from Case c
            where c.status = se.kommunfix.cases.CaseStatus.DRAFT and c.createdAt < :cutoff
            order by c.createdAt asc
            """)
    List<UUID> findExpiredDraftIds(Instant cutoff, Limit limit);

    /** Every case in this status, oldest first, with its municipality. */
    @EntityGraph(attributePaths = "municipality")
    List<Case> findByStatusOrderByCreatedAtAscIdAsc(CaseStatus status);

    /** The account's cases, newest first. */
    List<Case> findByOwnerIdOrderByCreatedAtDescIdDesc(UUID ownerId);

    /** Whether a case's reporter has an email address like this (SQL LIKE pattern). */
    boolean existsByReporterEmailLike(String pattern);

    /** Whether a case other than {@code id} points to the same image. */
    boolean existsByImageKeyAndIdNot(UUID imageKey, UUID id);

    /** Whether any case uses this image (se.kommunfix.image.ImageUse). */
    boolean existsByImageKey(UUID imageKey);
}
