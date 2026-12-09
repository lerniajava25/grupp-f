package se.kommunfix.cases;

import java.util.UUID;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Approve API for cases (docs/api-cases.md). Talks only to {@link CaseSubmissionService}
 * (ArchUnit). Errors become problem responses in {@link CaseProblemHandler}. Delivery happens in
 * the background ({@link CaseDeliveryService}); there is no endpoint to send a case again.
 */
@RestController
@RequestMapping("/api/cases")
public class CaseSubmissionController {

    private final CaseSubmissionService service;

    public CaseSubmissionController(CaseSubmissionService service) {
        this.service = service;
    }

    /** The user approves a DRAFT: 200 with the case, now SUBMITTED ("received"). */
    @PostMapping("/{id}/submit")
    public CaseResponse submit(@PathVariable UUID id) {
        return service.submit(id);
    }
}
