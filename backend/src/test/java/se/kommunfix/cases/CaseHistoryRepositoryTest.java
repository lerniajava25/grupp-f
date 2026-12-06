package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.persistence.PersistenceException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import se.kommunfix.ai.Category;

/**
 * The history of a case (table {@code case_events}, migration V2) against the real PostGIS test
 * database. The database is shared by all tests: never assume a table is empty. Each test runs in a
 * transaction that is rolled back afterwards.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CaseHistoryRepositoryTest {

    @Autowired private CaseRepository repository;
    @Autowired private TestEntityManager entityManager;

    private static Case draft() {
        return new Case(
                "Trasig gatlykta",
                "Lyktan lyser inte.",
                Category.STREET_LIGHTING,
                57.7066,
                11.9668,
                UUID.fromString("00000000-0000-4000-8000-000000000001"));
    }

    /** Writes everything, then forgets Hibernate's cache so the next read hits the tables. */
    private void flushAndClear() {
        entityManager.flush();
        entityManager.clear();
    }

    private Case reload(UUID id) {
        return repository.findById(id).orElseThrow();
    }

    @Test
    void savingANewCaseAlsoSavesItsDraftEvent() {
        Case saved = repository.save(draft());
        flushAndClear();

        List<CaseEvent> events = reload(saved.getId()).getEvents();

        assertThat(events).extracting(CaseEvent::getStatus).containsExactly(CaseStatus.DRAFT);
        assertThat(events.get(0).getOccurredAt()).isEqualTo(saved.getCreatedAt());
    }

    @Test
    void statusChangesOfASavedCaseAreStoredInOrder() {
        UUID id = repository.save(draft()).getId();
        flushAndClear();

        Case loaded = reload(id);
        loaded.changeStatusTo(CaseStatus.SUBMITTED);
        loaded.recordFailedDelivery();
        loaded.recordFailedDelivery();
        loaded.changeStatusTo(CaseStatus.SENT);
        flushAndClear();

        Case found = reload(id);
        assertThat(found.getStatus()).isEqualTo(CaseStatus.SENT);
        assertThat(found.getEvents())
                .extracting(CaseEvent::getStatus)
                .containsExactly(
                        CaseStatus.DRAFT,
                        CaseStatus.SUBMITTED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.DELIVERY_FAILED,
                        CaseStatus.SENT);
        assertThat(found.deliveryAttempts()).isEqualTo(3);
    }

    @Test
    void theLockedReadFindsTheCase() {
        UUID id = repository.save(draft()).getId();
        flushAndClear();

        assertThat(repository.findLockedById(id)).get().extracting(Case::getId).isEqualTo(id);
        assertThat(repository.findLockedById(UUID.randomUUID())).isEmpty();
    }

    // ------------------------------------------------ the migration's constraints

    private int insertEvent(UUID caseId, String status) {
        return entityManager
                .getEntityManager()
                .createNativeQuery(
                        "insert into case_events (case_id, status, occurred_at)"
                                + " values (:caseId, :status, now())")
                .setParameter("caseId", caseId)
                .setParameter("status", status)
                .executeUpdate();
    }

    @Test
    void theDatabaseAcceptsAnEventOfAnExistingCase() {
        UUID id = repository.save(draft()).getId();
        flushAndClear();

        assertThat(insertEvent(id, "SENT")).isEqualTo(1);
    }

    @Test
    void theDatabaseRejectsAnEventOfAnUnknownCase() {
        assertThatThrownBy(() -> insertEvent(UUID.randomUUID(), "DRAFT"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("case_events_case_fkey");
    }

    @Test
    void theDatabaseRejectsAnUnknownStatus() {
        UUID id = repository.save(draft()).getId();
        flushAndClear();

        assertThatThrownBy(() -> insertEvent(id, "ARCHIVED"))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("case_events_status_valid");
    }

    @Test
    void deletingACaseDeletesItsHistory() {
        UUID id = repository.save(draft()).getId();
        flushAndClear();

        entityManager
                .getEntityManager()
                .createNativeQuery("delete from cases where id = :id")
                .setParameter("id", id)
                .executeUpdate();

        Number left =
                (Number)
                        entityManager
                                .getEntityManager()
                                .createNativeQuery(
                                        "select count(*) from case_events where case_id = :id")
                                .setParameter("id", id)
                                .getSingleResult();
        assertThat(left.intValue()).isZero();
    }
}
