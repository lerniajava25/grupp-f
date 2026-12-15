package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The reporter columns of migration V7 against the real test database: stored and read back, and
 * the CHECKs that keep a reporter whole. Each test is rolled back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class CaseReporterRepositoryTest {

    @Autowired private CaseRepository repository;
    @Autowired private TestEntityManager entityManager;
    @Autowired private JdbcTemplate jdbc;

    private Case saveAndRead(Case reported) {
        UUID id = repository.saveAndFlush(reported).getId();
        entityManager.clear();
        return repository.findById(id).orElseThrow();
    }

    @Test
    void theReporterIsStoredAndReadBack() {
        Case read = saveAndRead(CaseReporterTest.draftBy(CaseReporterTest.ANNA));

        Reporter reporter = read.getReporter();
        assertThat(reporter.getFirstName()).isEqualTo("Anna");
        assertThat(reporter.getLastName()).isEqualTo("Andersson");
        assertThat(reporter.getEmail()).isEqualTo("anna.andersson@example.se");
        assertThat(reporter.getPhone()).isEqualTo("070-123 45 67");
        assertThat(reporter.getAddress()).isEqualTo("Storgatan 1, 411 01 Göteborg");
        assertThat(read.isReporterVerified()).isFalse();
    }

    @Test
    void phoneAndAddressMayBeMissing() {
        Case read =
                saveAndRead(
                        CaseReporterTest.draftBy(
                                new Reporter("Anna", "Andersson", "anna@example.se", null, null)));

        assertThat(read.getReporter().getPhone()).isNull();
        assertThat(read.getReporter().getAddress()).isNull();
    }

    @Test
    void theVerificationIsStored() {
        Case reported = CaseReporterTest.draftBy(CaseReporterTest.ANNA);
        reported.markReporterVerified();

        Case read = saveAndRead(reported);

        assertThat(read.isReporterVerified()).isTrue();
        assertThat(read.getReporterVerifiedAt()).isEqualTo(reported.getReporterVerifiedAt());
    }

    @Test
    void aCaseFromBeforeV7HasNoReporter() {
        Case read = saveAndRead(CaseReporterTest.draftBy(null));

        assertThat(read.getReporter()).isNull();
        assertThat(read.isReporterVerified()).isFalse();
    }

    private void update(String set, UUID id) {
        jdbc.update("update cases set " + set + " where id = ?", id);
    }

    @Test
    void theDatabaseRefusesAReporterWithoutAnEmail() {
        UUID id = repository.saveAndFlush(CaseReporterTest.draftBy(CaseReporterTest.ANNA)).getId();

        assertThatThrownBy(() -> update("reporter_email = null", id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseRefusesANameWithoutTheRestOfTheReporter() {
        UUID id = repository.saveAndFlush(CaseReporterTest.draftBy(null)).getId();

        assertThatThrownBy(() -> update("reporter_first_name = 'Anna'", id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseRefusesAPhoneWithoutAReporter() {
        UUID id = repository.saveAndFlush(CaseReporterTest.draftBy(null)).getId();

        assertThatThrownBy(() -> update("reporter_phone = '070'", id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void theDatabaseRefusesAVerificationWithoutAReporter() {
        UUID id = repository.saveAndFlush(CaseReporterTest.draftBy(null)).getId();

        assertThatThrownBy(() -> update("reporter_verified_at = now()", id))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
