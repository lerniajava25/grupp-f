package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import se.kommunfix.ai.Category;
import se.kommunfix.storage.StorageService;

/**
 * The draft clean-up through the whole application and the real PostGIS test database; only the
 * image storage is a mock. The database is shared, so the test checks its own rows only.
 */
@SpringBootTest
class DraftCleanupIntegrationTest {

    @Autowired private DraftCleanupService cleanup;
    @Autowired private CaseRepository repository;
    @Autowired private CaseSubmissionService submission;
    @Autowired private JdbcTemplate jdbc;
    @MockitoBean private StorageService storage;

    /** The reporter's case key: every draft here has it, as a real anonymous draft does. */
    private static final String KEY = CaseKey.generate();

    private UUID draft() {
        Case draft =
                new Case(
                        "Trasig gatlykta",
                        "Lyktan lyser inte.",
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID(),
                        null,
                        new Reporter("Anna", "Andersson", "anna.andersson@example.se", null, null));
        draft.protectWithKeyHash(CaseKey.hash(KEY));
        // Verified, so the test can submit it (a case is submitted only with a verified address).
        draft.markReporterVerified();
        return repository.save(draft).getId();
    }

    private void createdHoursAgo(UUID id, long hours) {
        jdbc.update(
                "update cases set created_at = ? where id = ?",
                Timestamp.from(Instant.now().minus(Duration.ofHours(hours))),
                id);
    }

    private boolean exists(UUID id) {
        return repository.existsById(id);
    }

    private int historyRows(UUID id) {
        Integer rows =
                jdbc.queryForObject(
                        "select count(*) from case_events where case_id = ?", Integer.class, id);
        return rows == null ? 0 : rows;
    }

    private String imageKeyOf(UUID id) {
        return repository.findById(id).orElseThrow().getImageKey().toString();
    }

    @Test
    void aDraftOlderThan24HoursGoesWithItsHistoryAndImage() {
        UUID old = draft();
        String image = imageKeyOf(old);
        createdHoursAgo(old, 25);

        cleanup.deleteExpiredDrafts();

        assertThat(exists(old)).isFalse();
        assertThat(historyRows(old)).isZero();
        verify(storage).delete(image);
    }

    @Test
    void aYoungerDraftAndAnOldSubmittedCaseAreKept() {
        UUID young = draft();
        createdHoursAgo(young, 23);
        UUID submitted = draft();
        submission.submit(submitted, CaseProof.anonymous(List.of(KEY)));
        createdHoursAgo(submitted, 25);

        cleanup.deleteExpiredDrafts();

        assertThat(exists(young)).isTrue();
        assertThat(exists(submitted)).isTrue();
        verify(storage, never()).delete(imageKeyOf(young));
        verify(storage, never()).delete(imageKeyOf(submitted));
    }

    @Test
    void ifTheImageCannotBeDeletedTheDraftAndItsHistoryStay() {
        UUID old = draft();
        String image = imageKeyOf(old);
        createdHoursAgo(old, 25);
        doThrow(new IllegalStateException("storage down")).when(storage).delete(image);

        cleanup.deleteExpiredDrafts();

        assertThat(exists(old)).isTrue();
        assertThat(historyRows(old)).isEqualTo(1);
    }
}
