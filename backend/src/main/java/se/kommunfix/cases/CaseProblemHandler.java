package se.kommunfix.cases;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import se.kommunfix.verification.CodeMailFailedException;
import se.kommunfix.verification.TooManyCodeMailsException;

/**
 * RFC 7807 problem responses for the case API (docs/api-cases.md), all its controllers. Titles are
 * Swedish, details English. Never echoes the client's input and never logs it (descriptions and
 * positions can be personal data, the reporter always is): invalid fields are reported by name
 * only. Problems of the email verification carry a {@code reason} (e.g. WRONG_CODE), so a client
 * can show the right message without reading the Swedish title.
 */
@RestControllerAdvice(
        assignableTypes = {
            CaseController.class,
            CaseSubmissionController.class,
            CaseVerificationController.class,
            StaffCaseController.class
        })
class CaseProblemHandler {

    private static final String INVALID_CASE = "Ogiltigt ärende";
    private static final String INVALID_FIELDS = "One or more fields are missing or invalid.";

    /** Bean validation on {@link CreateCaseRequest} failed. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidFields(
            MethodArgumentNotValidException e, HttpServletRequest request) {
        List<String> fields =
                e.getBindingResult().getFieldErrors().stream()
                        .map(FieldError::getField)
                        .distinct()
                        .sorted()
                        .toList();
        return invalidFields(fields, request);
    }

    @ExceptionHandler(UnknownCategoryException.class)
    ResponseEntity<ProblemDetail> unknownCategory(HttpServletRequest request) {
        return invalidFields(List.of("category"), request);
    }

    /** No municipality covers the position (perhaps the category is unknown too). */
    @ExceptionHandler(PositionOutsideMunicipalityException.class)
    ResponseEntity<ProblemDetail> positionOutsideMunicipality(
            PositionOutsideMunicipalityException e, HttpServletRequest request) {
        return invalidFields(e.fields(), request);
    }

    /** The body is missing, is not JSON, or has a value of the wrong JSON type. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpServletRequest request) {
        return respond(
                problem(
                        HttpStatus.BAD_REQUEST,
                        "Ogiltig begäran",
                        "The request body must be a JSON object with the documented fields.",
                        request.getRequestURI()));
    }

    /** The id in the path is not a UUID. The path is client input, so it is not echoed. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ProblemDetail> invalidId() {
        return respond(
                problem(
                        HttpStatus.BAD_REQUEST,
                        "Ogiltigt id",
                        "The case id must be a UUID.",
                        "/api/cases"));
    }

    @ExceptionHandler(CaseNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(CaseNotFoundException e, HttpServletRequest request) {
        return respond(
                problem(
                        HttpStatus.NOT_FOUND,
                        "Ärendet finns inte",
                        e.getMessage(),
                        request.getRequestURI()));
    }

    /** The case's status does not allow this action (CaseStatus.canChangeTo). */
    @ExceptionHandler(IllegalStatusChangeException.class)
    ResponseEntity<ProblemDetail> illegalStatusChange(
            IllegalStatusChangeException e, HttpServletRequest request) {
        ProblemDetail problem =
                problem(
                        HttpStatus.CONFLICT,
                        "Otillåten statusändring",
                        e.getMessage(),
                        request.getRequestURI());
        problem.setProperty("currentStatus", e.current());
        return respond(problem);
    }

    /** Submit before the reporter's email address is verified. */
    @ExceptionHandler(ReporterNotVerifiedException.class)
    ResponseEntity<ProblemDetail> notVerified(
            ReporterNotVerifiedException e, HttpServletRequest request) {
        return respond(
                reason(
                        problem(
                                HttpStatus.FORBIDDEN,
                                "E-postadressen är inte bekräftad",
                                e.getMessage(),
                                request.getRequestURI()),
                        "EMAIL_NOT_VERIFIED"));
    }

    /** A case from before reporters: there is no address to send a code to. */
    @ExceptionHandler(MissingReporterException.class)
    ResponseEntity<ProblemDetail> missingReporter(
            MissingReporterException e, HttpServletRequest request) {
        return respond(
                reason(
                        problem(
                                HttpStatus.CONFLICT,
                                "Ärendet saknar anmälare",
                                e.getMessage(),
                                request.getRequestURI()),
                        "MISSING_REPORTER"));
    }

    /** Wrong (400), expired (400) or out of attempts (429). */
    @ExceptionHandler(CodeRejectedException.class)
    ResponseEntity<ProblemDetail> codeRejected(
            CodeRejectedException e, HttpServletRequest request) {
        String uri = request.getRequestURI();
        ProblemDetail problem =
                switch (e.result()) {
                    case EXPIRED ->
                            reason(
                                    problem(
                                            HttpStatus.BAD_REQUEST,
                                            "Koden har gått ut",
                                            "The code has expired or was already used; request"
                                                    + " a new one.",
                                            uri),
                                    "CODE_EXPIRED");
                    case TOO_MANY_ATTEMPTS ->
                            reason(
                                    problem(
                                            HttpStatus.TOO_MANY_REQUESTS,
                                            "För många felaktiga försök",
                                            "Too many wrong attempts for this code; request a"
                                                    + " new one.",
                                            uri),
                                    "TOO_MANY_ATTEMPTS");
                    default ->
                            reason(
                                    problem(
                                            HttpStatus.BAD_REQUEST,
                                            "Fel kod",
                                            "The code is not the one that was sent.",
                                            uri),
                                    "WRONG_CODE");
                };
        return respond(problem);
    }

    /** Three code mails to the address in ten minutes: 429 with Retry-After in seconds. */
    @ExceptionHandler(TooManyCodeMailsException.class)
    ResponseEntity<ProblemDetail> tooManyCodeMails(
            TooManyCodeMailsException e, HttpServletRequest request) {
        ProblemDetail problem =
                reason(
                        problem(
                                HttpStatus.TOO_MANY_REQUESTS,
                                "För många kodmejl, vänta en stund",
                                e.getMessage(),
                                request.getRequestURI()),
                        "TOO_MANY_CODE_MAILS");
        Duration wait = e.retryAfter();
        long seconds = wait.getSeconds() + (wait.getNano() > 0 ? 1 : 0);
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Long.toString(Math.max(1, seconds)))
                .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    /** The mail server did not take the code mail. */
    @ExceptionHandler(CodeMailFailedException.class)
    ResponseEntity<ProblemDetail> codeMailFailed(HttpServletRequest request) {
        return respond(
                reason(
                        problem(
                                HttpStatus.SERVICE_UNAVAILABLE,
                                "Koden kunde inte skickas",
                                "The code mail could not be sent; try again in a moment.",
                                request.getRequestURI()),
                        "CODE_MAIL_FAILED"));
    }

    /** A claim of a case that is already in the caller's account. */
    @ExceptionHandler(CaseAlreadyOwnedException.class)
    ResponseEntity<ProblemDetail> alreadyOwned(
            CaseAlreadyOwnedException e, HttpServletRequest request) {
        return respond(
                reason(
                        problem(
                                HttpStatus.CONFLICT,
                                "Ärendet finns redan på ditt konto",
                                e.getMessage(),
                                request.getRequestURI()),
                        "ALREADY_OWNED"));
    }

    private static ProblemDetail reason(ProblemDetail problem, String reason) {
        problem.setProperty("reason", reason);
        return problem;
    }

    /** Staff "send again" on a case with no municipality to send it to (D4). */
    @ExceptionHandler(NoMunicipalityException.class)
    ResponseEntity<ProblemDetail> noMunicipality(
            NoMunicipalityException e, HttpServletRequest request) {
        ProblemDetail problem =
                problem(
                        HttpStatus.CONFLICT,
                        "Ärendet kan inte skickas igen",
                        e.getMessage(),
                        request.getRequestURI());
        problem.setProperty("reason", NeedsAttentionCase.Reason.NO_MUNICIPALITY);
        return respond(problem);
    }

    private static ResponseEntity<ProblemDetail> invalidFields(
            List<String> fields, HttpServletRequest request) {
        ProblemDetail problem =
                problem(
                        HttpStatus.BAD_REQUEST,
                        INVALID_CASE,
                        INVALID_FIELDS,
                        request.getRequestURI());
        problem.setProperty("fields", fields);
        return respond(problem);
    }

    private static ProblemDetail problem(
            HttpStatus status, String title, String detail, String instance) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(instance));
        return problem;
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.of(problem).build();
    }
}
