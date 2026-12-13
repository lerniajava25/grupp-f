package se.kommunfix.cases;

import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff endpoints for cases (docs/api-cases.md). STAFF only (SecurityConfiguration); the resend
 * needs the CSRF token. Errors become problem responses in {@link CaseProblemHandler}.
 */
@RestController
@RequestMapping("/api/staff/cases")
public class StaffCaseController {

    private final StaffCaseService service;

    public StaffCaseController(StaffCaseService service) {
        this.service = service;
    }

    @GetMapping("/needs-attention")
    public List<NeedsAttentionCase> needingAttention() {
        return service.needingAttention();
    }

    /** "Skicka igen": the case is SUBMITTED again and the delivery picks it up. */
    @PostMapping("/{id}/resend")
    public CaseResponse resend(@PathVariable UUID id) {
        return service.resend(id);
    }
}
