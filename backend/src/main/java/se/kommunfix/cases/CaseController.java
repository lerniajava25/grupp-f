package se.kommunfix.cases;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import se.kommunfix.user.AccountPrincipal;
import se.kommunfix.user.CookieProperties;

/**
 * Case API (docs/api-cases.md): create a case and read one. Talks only to {@link CaseService},
 * never to the repository (ArchUnit). Errors are turned into problem responses by {@link
 * CaseProblemHandler}. Who may open a case is decided by {@link CaseAccess} from the request's
 * {@link CaseProof}: an unopenable case is 404, the same as an unknown one.
 */
@RestController
@RequestMapping("/api/cases")
public class CaseController {

    private final CaseService service;
    private final CookieProperties cookies;

    public CaseController(CaseService service, CookieProperties cookies) {
        this.service = service;
        this.cookies = cookies;
    }

    /**
     * {@code @Valid} checks the annotations on {@link CreateCaseRequest} before this runs. An
     * anonymous reporter gets the case key once, in an HttpOnly cookie scoped to this case's URL.
     */
    @PostMapping
    public ResponseEntity<CaseResponse> create(
            @Valid @RequestBody CreateCaseRequest request,
            HttpServletRequest http,
            @AuthenticationPrincipal AccountPrincipal principal) {
        CreatedCase created = service.create(request, CaseProof.of(http, principal));
        String location = "/api/cases/" + created.response().id();
        ResponseEntity.BodyBuilder response = ResponseEntity.created(URI.create(location));
        if (created.key() != null) {
            response.header(HttpHeaders.SET_COOKIE, keyCookie(location, created.key()).toString());
        }
        return response.body(created.response());
    }

    /** Spring converts the path segment to a UUID; anything else is a 400 (see the handler). */
    @GetMapping("/{id}")
    public CaseResponse get(
            @PathVariable UUID id,
            HttpServletRequest http,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return service.get(id, CaseProof.of(http, principal));
    }

    /** The case's history (status changes with their times), oldest first. */
    @GetMapping("/{id}/events")
    public List<CaseEventResponse> events(
            @PathVariable UUID id,
            HttpServletRequest http,
            @AuthenticationPrincipal AccountPrincipal principal) {
        return service.events(id, CaseProof.of(http, principal));
    }

    /**
     * A logged-in CITIZEN (SecurityConfiguration; session and CSRF token) who holds the case's key
     * cookie moves the anonymous case into the account. The key is cleared, so its cookie is
     * expired in the same answer.
     */
    @PostMapping("/{id}/claim")
    public ResponseEntity<CaseResponse> claim(
            @PathVariable UUID id,
            HttpServletRequest http,
            @AuthenticationPrincipal AccountPrincipal principal) {
        CaseResponse claimed = service.claim(id, CaseProof.of(http, principal));
        return ResponseEntity.ok()
                .header(
                        HttpHeaders.SET_COOKIE,
                        keyCookie("/api/cases/" + claimed.id(), "", Duration.ZERO).toString())
                .body(claimed);
    }

    private ResponseCookie keyCookie(String casePath, String key) {
        return keyCookie(casePath, key, cookies.caseKeyMaxAge());
    }

    private ResponseCookie keyCookie(String casePath, String key, Duration maxAge) {
        return ResponseCookie.from(CaseKey.COOKIE, key)
                .path(casePath)
                .maxAge(maxAge)
                .httpOnly(true)
                .secure(cookies.secure())
                .sameSite("Strict")
                .build();
    }
}
