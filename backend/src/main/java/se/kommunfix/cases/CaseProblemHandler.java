package se.kommunfix.cases;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * RFC 7807 problem responses for the case API (docs/api-cases.md), both controllers. Titles are
 * Swedish, details English. Never echoes the client's input and never logs it (descriptions and
 * positions can be personal data): invalid fields are reported by name only.
 */
@RestControllerAdvice(
        assignableTypes = {
            CaseController.class,
            CaseSubmissionController.class,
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
