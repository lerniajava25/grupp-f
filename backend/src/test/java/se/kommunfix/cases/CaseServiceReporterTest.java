package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import se.kommunfix.municipality.Municipality;
import se.kommunfix.municipality.MunicipalityService;

/** {@link CaseService#create} keeps the reporter on the new case, tidied and unverified. */
class CaseServiceReporterTest {

    private final CaseRepository repository = mock(CaseRepository.class);
    private final MunicipalityService municipalities = mock(MunicipalityService.class);
    private final CaseService service = new CaseService(repository, municipalities);

    @BeforeEach
    void goteborg() {
        when(municipalities.findAt(57.7066, 11.9668))
                .thenReturn(Optional.of(mock(Municipality.class)));
        when(repository.save(any(Case.class))).thenAnswer(call -> call.getArgument(0));
    }

    private Case createdWith(ReporterRequest reporter) {
        service.create(
                new CreateCaseRequest(
                        "Trasig gatlykta",
                        "Gatubelysning",
                        "Lyktan lyser inte.",
                        57.7066,
                        11.9668,
                        "00000000-0000-4000-8000-000000000001",
                        reporter),
                CaseProof.anonymous(List.of()));
        ArgumentCaptor<Case> saved = ArgumentCaptor.forClass(Case.class);
        verify(repository).save(saved.capture());
        return saved.getValue();
    }

    @Test
    void theReporterIsSavedWithTheCaseUnverified() {
        Case saved =
                createdWith(
                        new ReporterRequest(
                                "Anna",
                                "Andersson",
                                "anna.andersson@example.se",
                                "070-123 45 67",
                                "Storgatan 1"));

        Reporter reporter = saved.getReporter();
        assertThat(reporter.getFirstName()).isEqualTo("Anna");
        assertThat(reporter.getLastName()).isEqualTo("Andersson");
        assertThat(reporter.getEmail()).isEqualTo("anna.andersson@example.se");
        assertThat(reporter.getPhone()).isEqualTo("070-123 45 67");
        assertThat(reporter.getAddress()).isEqualTo("Storgatan 1");
        assertThat(saved.isReporterVerified()).isFalse();
    }

    @Test
    void valuesAreTrimmedAndABlankOptionalFieldIsMissing() {
        Case saved =
                createdWith(
                        new ReporterRequest(
                                " Anna ", " Andersson ", " anna.andersson@example.se ", " ", ""));

        Reporter reporter = saved.getReporter();
        assertThat(reporter.getFirstName()).isEqualTo("Anna");
        assertThat(reporter.getLastName()).isEqualTo("Andersson");
        assertThat(reporter.getEmail()).isEqualTo("anna.andersson@example.se");
        assertThat(reporter.getPhone()).isNull();
        assertThat(reporter.getAddress()).isNull();
    }
}
