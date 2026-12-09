package se.kommunfix.cases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionOperations;
import se.kommunfix.ai.Category;
import se.kommunfix.storage.StorageService;

/**
 * {@link DraftCleanupService} without Spring, a database or storage. The real query and deletion
 * are tested in CaseDeliveryRepositoryTest and DraftCleanupIntegrationTest.
 */
@ExtendWith(OutputCaptureExtension.class)
class DraftCleanupServiceTest {

    /** A day and an hour after now: every draft created in the test is older than 24 hours. */
    private static final Instant NOW = Instant.now().plus(Duration.ofHours(25));

    private final CaseRepository repository = mock(CaseRepository.class);
    private final StorageService storage = mock(StorageService.class);
    private final DraftCleanupService service =
            new DraftCleanupService(
                    repository,
                    storage,
                    new CleanupProperties(Duration.ofHours(24), Duration.ofHours(1), 100),
                    Clock.fixed(NOW, ZoneOffset.UTC),
                    TransactionOperations.withoutTransaction());

    private Case draft;

    private Case storedDraft(String description) {
        Case reported =
                new Case(
                        "Anna Anderssons gatlykta",
                        description,
                        Category.STREET_LIGHTING,
                        57.7066,
                        11.9668,
                        UUID.randomUUID());
        ReflectionTestUtils.setField(reported, "id", UUID.randomUUID());
        when(repository.findLockedById(reported.getId())).thenReturn(Optional.of(reported));
        return reported;
    }

    private void expired(Case... drafts) {
        when(repository.findExpiredDraftIds(any(), any()))
                .thenReturn(List.of(drafts).stream().map(Case::getId).toList());
    }

    @BeforeEach
    void oneExpiredDraft() {
        draft = storedDraft("Lyktan utanför Storgatan 1 lyser inte.");
        expired(draft);
    }

    @Test
    void anExpiredDraftIsDeletedImageFirst() {
        int deleted = service.deleteExpiredDrafts();

        assertThat(deleted).isEqualTo(1);
        InOrder order = inOrder(storage, repository);
        order.verify(storage).delete(draft.getImageKey().toString());
        order.verify(repository).delete(draft);
    }

    @Test
    void draftsOlderThan24HoursAreAskedForInBatchesOf100() {
        service.deleteExpiredDrafts();

        ArgumentCaptor<Instant> cutoff = ArgumentCaptor.forClass(Instant.class);
        verify(repository).findExpiredDraftIds(cutoff.capture(), any());
        assertThat(cutoff.getValue()).isEqualTo(NOW.minus(Duration.ofHours(24)));
        verify(repository)
                .findExpiredDraftIds(any(), org.mockito.ArgumentMatchers.eq(Limit.of(100)));
    }

    @Test
    void anImageAnotherCaseUsesIsKeptButTheDraftIsDeleted() {
        when(repository.existsByImageKeyAndIdNot(draft.getImageKey(), draft.getId()))
                .thenReturn(true);

        assertThat(service.deleteExpiredDrafts()).isEqualTo(1);

        verifyNoInteractions(storage);
        verify(repository).delete(draft);
    }

    @Test
    void aDraftSubmittedMeanwhileIsKept() {
        draft.changeStatusTo(CaseStatus.SUBMITTED);

        assertThat(service.deleteExpiredDrafts()).isZero();

        verifyNoInteractions(storage);
        verify(repository, never()).delete(any());
    }

    @Test
    void aDraftAlreadyDeletedMeanwhileIsSkipped() {
        when(repository.findLockedById(draft.getId())).thenReturn(Optional.empty());

        assertThat(service.deleteExpiredDrafts()).isZero();

        verifyNoInteractions(storage);
    }

    @Test
    void aDraftThatIsNotOldEnoughWhenLockedIsKept() {
        ReflectionTestUtils.setField(draft, "createdAt", NOW.minus(Duration.ofHours(1)));

        assertThat(service.deleteExpiredDrafts()).isZero();

        verifyNoInteractions(storage);
        verify(repository, never()).delete(any());
    }

    @Test
    void ifTheImageCannotBeDeletedTheDraftIsKeptAndTheOthersGoOn(CapturedOutput output) {
        Case second = storedDraft("Annan text.");
        expired(draft, second);
        doThrow(new IllegalStateException("Garage down: Storgatan"))
                .when(storage)
                .delete(draft.getImageKey().toString());

        assertThat(service.deleteExpiredDrafts()).isEqualTo(1);

        verify(repository, never()).delete(draft);
        verify(repository).delete(second);
        assertThat(output)
                .contains(String.valueOf(draft.getId()))
                .contains("IllegalStateException")
                .doesNotContain("Storgatan")
                .doesNotContain("Anna");
    }

    @Test
    void nothingExpiredMeansNothingIsDeleted() {
        when(repository.findExpiredDraftIds(any(), any())).thenReturn(List.of());

        assertThat(service.deleteExpiredDrafts()).isZero();

        verify(storage, never()).delete(anyString());
    }
}
