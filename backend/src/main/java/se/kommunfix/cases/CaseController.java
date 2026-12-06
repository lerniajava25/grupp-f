package se.kommunfix.cases;

import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Case API (docs/api-cases.md): create a case and read one. Talks only to {@link CaseService},
 * never to the repository (ArchUnit). Errors are turned into problem responses by {@link
 * CaseProblemHandler}.
 */
@RestController
@RequestMapping("/api/cases")
public class CaseController {

    private final CaseService service;

    public CaseController(CaseService service) {
        this.service = service;
    }

    /** {@code @Valid} checks the annotations on {@link CreateCaseRequest} before this runs. */
    @PostMapping
    public ResponseEntity<CaseResponse> create(@Valid @RequestBody CreateCaseRequest request) {
        CaseResponse created = service.create(request);
        return ResponseEntity.created(URI.create("/api/cases/" + created.id())).body(created);
    }

    /** Spring converts the path segment to a UUID; anything else is a 400 (see the handler). */
    @GetMapping("/{id}")
    public CaseResponse get(@PathVariable UUID id) {
        return service.get(id);
    }

    /** The case's history (status changes with their times), oldest first. */
    @GetMapping("/{id}/events")
    public List<CaseEventResponse> events(@PathVariable UUID id) {
        return service.events(id);
    }
}
