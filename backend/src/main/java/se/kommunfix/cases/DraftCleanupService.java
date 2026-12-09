package se.kommunfix.cases;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.storage.StorageService;

/**
 * Deletes drafts that were never submitted (docs/case-lifecycle.md): for an anonymous reporter a
 * draft only lives between create and submit, so one older than {@code draft-max-age} (24 hours)
 * was abandoned. The case, its history ({@code ON DELETE CASCADE}) and its image go. Called by the
 * scheduled job in {@link CaseJobsConfiguration}; tests call it directly.
 *
 * <p>Each draft is deleted in its own transaction: the row is locked and checked again (a submit at
 * the same moment either wins, and the case is kept, or waits and then finds no case). The <b>image
 * goes first</b>, then the row. If the image cannot be deleted, the transaction rolls back and the
 * draft stays for the next run; deleting the row first could leave an image nothing points to. An
 * image another case also points to is kept (any image key is accepted on create, so a draft could
 * name someone else's image).
 */
@Service
public class DraftCleanupService {

    private static final Logger log = LoggerFactory.getLogger(DraftCleanupService.class);

    private final CaseRepository repository;
    private final StorageService storage;
    private final CleanupProperties properties;
    private final Clock clock;
    private final TransactionOperations transactions;

    public DraftCleanupService(
            CaseRepository repository,
            StorageService storage,
            CleanupProperties properties,
            Clock clock,
            TransactionOperations transactions) {
        this.repository = repository;
        this.storage = storage;
        this.properties = properties;
        this.clock = clock;
        this.transactions = transactions;
    }

    /**
     * Deletes the expired drafts (at most {@code batch-size}).
     *
     * @return how many were deleted
     */
    public int deleteExpiredDrafts() {
        Instant cutoff = clock.instant().minus(properties.draftMaxAge());
        int deleted = 0;
        for (UUID id : repository.findExpiredDraftIds(cutoff, Limit.of(properties.batchSize()))) {
            if (deleteIfStillExpired(id, cutoff)) {
                deleted++;
            }
        }
        if (deleted > 0) {
            log.info("Deleted {} drafts that were not submitted in time", deleted);
        }
        return deleted;
    }

    private boolean deleteIfStillExpired(UUID id, Instant cutoff) {
        try {
            return Boolean.TRUE.equals(
                    transactions.execute(status -> deleteInTransaction(id, cutoff)));
        } catch (RuntimeException e) {
            // Kept for the next run. Only the type is logged: messages can quote content.
            log.warn(
                    "Expired draft {} could not be deleted ({})", id, e.getClass().getSimpleName());
            return false;
        }
    }

    private boolean deleteInTransaction(UUID id, Instant cutoff) {
        Case draft = repository.findLockedById(id).orElse(null);
        if (draft == null
                || draft.getStatus() != CaseStatus.DRAFT
                || !draft.getCreatedAt().isBefore(cutoff)) {
            return false;
        }
        if (!repository.existsByImageKeyAndIdNot(draft.getImageKey(), id)) {
            storage.delete(draft.getImageKey().toString());
        }
        repository.delete(draft);
        return true;
    }
}
