package se.kommunfix.cases;

import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff work on cases (docs/api-cases.md). Only STAFF reach it: the security chain allows {@code
 * /api/staff/**} to STAFF alone. The only caller of {@link Case#resend}.
 */
@Service
public class StaffCaseService {

    private final CaseRepository repository;

    public StaffCaseService(CaseRepository repository) {
        this.repository = repository;
    }

    /** Every case that needs attention, oldest first. */
    @Transactional(readOnly = true)
    public List<NeedsAttentionCase> needingAttention() {
        return repository.findByStatusOrderByCreatedAtAscIdAsc(CaseStatus.NEEDS_ATTENTION).stream()
                .map(NeedsAttentionCase::from)
                .toList();
    }

    /**
     * NEEDS_ATTENTION → SUBMITTED, due for delivery now with the full schedule again. The row is
     * locked, so two clicks at once give one resend and one 409.
     *
     * @throws CaseNotFoundException if there is no case with this id
     * @throws IllegalStatusChangeException if the case does not need attention
     * @throws NoMunicipalityException if the case has no municipality
     */
    @Transactional
    public CaseResponse resend(UUID id) {
        Case reported = repository.findLockedById(id).orElseThrow(CaseNotFoundException::new);
        reported.resend();
        return CaseResponse.from(reported);
    }
}
