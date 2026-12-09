package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.data.domain.Limit;
import se.kommunfix.ai.Category;

/**
 * The background jobs' queries in {@link CaseRepository} against the real PostGIS test database.
 * The database is shared by all tests and may hold other due cases and old drafts: each test only
 * checks its own rows. Each test runs in a transaction that is rolled back afterwards.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CaseDeliveryRepositoryTest {

    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MICROS);

    @Autowired private CaseRepository repository;
    @Autowired private TestEntityManager entityManager;

    private static Case draft(UUID imageKey) {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                imageKey);
    }

    private UUID saved(Case reported) {
        UUID id = repository.save(reported).getId();
        entityManager.flush();
        return id;
    }

    /** A case in the given state, with its due time set straight in the table. */
    private UUID caseWith(CaseStatus status, Instant nextAttemptAt) {
        Case reported = draft(UUID.randomUUID());
        if (status != CaseStatus.DRAFT) {
            reported.changeStatusTo(CaseStatus.SUBMITTED);
        }
        if (status == CaseStatus.DELIVERY_FAILED || status == CaseStatus.NEEDS_ATTENTION) {
            reported.recordFailedDelivery();
        }
        if (status == CaseStatus.SENT || status == CaseStatus.NEEDS_ATTENTION) {
            reported.changeStatusTo(status);
        }
        UUID id = saved(reported);
        sql("update cases set next_attempt_at = :at where id = :id", id, nextAttemptAt);
        return id;
    }

    private void sql(String statement, UUID id, Instant at) {
        entityManager
                .getEntityManager()
                .createNativeQuery(statement)
                .setParameter("id", id)
                .setParameter("at", at == null ? null : Timestamp.from(at))
                .executeUpdate();
        entityManager.clear();
    }

    private List<UUID> dueIds() {
        return repository.findDueForDelivery(NOW, Limit.of(10_000)).stream()
                .map(Case::getId)
                .toList();
    }

    // ---------------------------------------------------------------- due for delivery

    @Test
    void submittedAndFailedCasesWhoseTimeHasComeAreDue() {
        UUID submitted = caseWith(CaseStatus.SUBMITTED, NOW.minusSeconds(1));
        UUID failed = caseWith(CaseStatus.DELIVERY_FAILED, NOW);

        assertThat(dueIds()).contains(submitted, failed);
    }

    @Test
    void aWaitingCaseWithoutADueTimeIsDueToo() {
        UUID noTime = caseWith(CaseStatus.SUBMITTED, null);

        assertThat(dueIds()).contains(noTime);
    }

    @Test
    void aCaseBookedForLaterIsNotDue() {
        UUID later = caseWith(CaseStatus.DELIVERY_FAILED, NOW.plusSeconds(60));

        assertThat(dueIds()).doesNotContain(later);
    }

    @Test
    void draftsSentCasesAndCasesNeedingAttentionAreNeverDue() {
        UUID draft = caseWith(CaseStatus.DRAFT, null);
        UUID sent = caseWith(CaseStatus.SENT, null);
        UUID attention = caseWith(CaseStatus.NEEDS_ATTENTION, null);

        assertThat(dueIds()).doesNotContain(draft, sent, attention);
    }

    @Test
    void theLimitCapsHowManyAreReturned() {
        caseWith(CaseStatus.SUBMITTED, NOW.minusSeconds(2));
        caseWith(CaseStatus.SUBMITTED, NOW.minusSeconds(1));

        assertThat(repository.findDueForDelivery(NOW, Limit.of(1))).hasSize(1);
    }

    @Test
    void theAttemptCounterAndDueTimeAreStored() {
        Case reported = draft(UUID.randomUUID());
        reported.changeStatusTo(CaseStatus.SUBMITTED);
        reported.startAttempt(NOW.plusSeconds(600));
        UUID id = saved(reported);
        entityManager.clear();

        Case found = repository.findById(id).orElseThrow();
        assertThat(found.getAttemptsStarted()).isEqualTo(1);
        assertThat(found.getNextAttemptAt()).isEqualTo(NOW.plusSeconds(600));
    }

    // ---------------------------------------------------------------- expired drafts

    @Test
    void onlyDraftsCreatedBeforeTheCutoffHaveExpired() {
        UUID old = caseWith(CaseStatus.DRAFT, null);
        sql("update cases set created_at = :at where id = :id", old, NOW.minusSeconds(3600));
        UUID fresh = caseWith(CaseStatus.DRAFT, null);
        UUID oldButSubmitted = caseWith(CaseStatus.SUBMITTED, null);
        sql(
                "update cases set created_at = :at where id = :id",
                oldButSubmitted,
                NOW.minusSeconds(3600));

        List<UUID> expired = repository.findExpiredDraftIds(NOW.minusSeconds(60), Limit.of(10_000));

        assertThat(expired).contains(old).doesNotContain(fresh, oldButSubmitted);
    }

    @Test
    void anImageSharedWithAnotherCaseIsNoticed() {
        UUID sharedKey = UUID.randomUUID();
        UUID first = saved(draft(sharedKey));
        UUID own = saved(draft(UUID.randomUUID()));
        saved(draft(sharedKey));

        assertThat(repository.existsByImageKeyAndIdNot(sharedKey, first)).isTrue();
        assertThat(
                        repository.existsByImageKeyAndIdNot(
                                repository.findById(own).orElseThrow().getImageKey(), own))
                .isFalse();
    }
}
