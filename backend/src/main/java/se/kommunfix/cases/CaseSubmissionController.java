package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Approve-and-send API for cases (docs/api-cases.md). Talks only to {@link CaseSubmissionService}
 * (ArchUnit). Errors become problem responses in {@link CaseProblemHandler}. Both endpoints return
 * 200 with the case; whether it was delivered is in its {@code status}.
 */
@RestController
@RequestMapping("/api/cases")
public class CaseSubmissionController {

    private final CaseSubmissionService service;

    public CaseSubmissionController(CaseSubmissionService service) {
        this.service = service;
    }

    /** The user approves a DRAFT; it is sent right away. */
    @PostMapping("/{id}/submit")
    public CaseResponse submit(@PathVariable UUID id) {
        return service.submit(id);
    }

    /** Sends a DELIVERY_FAILED case again. */
    @PostMapping("/{id}/retry")
    public CaseResponse retry(@PathVariable UUID id) {
        return service.retry(id);
    }
}
