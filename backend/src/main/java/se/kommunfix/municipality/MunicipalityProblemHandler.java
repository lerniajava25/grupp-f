package se.kommunfix.municipality;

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

/**
 * RFC 7807 problem responses for the municipality API (docs/api-municipalities.md), in the same
 * style as the case API. A position is personal data: it is never echoed and never logged; invalid
 * fields are reported by name only.
 */
@RestControllerAdvice(assignableTypes = MunicipalityController.class)
class MunicipalityProblemHandler {

    /** Bean validation on {@link MunicipalityLookupRequest} failed. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidPosition(
            MethodArgumentNotValidException e, HttpServletRequest request) {
        List<String> fields =
                e.getBindingResult().getFieldErrors().stream()
                        .map(FieldError::getField)
                        .distinct()
                        .sorted()
                        .toList();
        ProblemDetail problem =
                problem(
                        HttpStatus.BAD_REQUEST,
                        "Ogiltig position",
                        "latitude and longitude must be WGS84 decimal degrees within range.",
                        request);
        problem.setProperty("fields", fields);
        return respond(problem);
    }

    /** The body is missing, is not JSON, or has a value of the wrong JSON type. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpServletRequest request) {
        return respond(
                problem(
                        HttpStatus.BAD_REQUEST,
                        "Ogiltig begäran",
                        "The request body must be a JSON object with latitude and longitude.",
                        request));
    }

    @ExceptionHandler(MunicipalityNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(
            MunicipalityNotFoundException e, HttpServletRequest request) {
        return respond(
                problem(HttpStatus.NOT_FOUND, "Ingen kommun på platsen", e.getMessage(), request));
    }

    private static ProblemDetail problem(
            HttpStatus status, String title, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }

    private static ResponseEntity<ProblemDetail> respond(ProblemDetail problem) {
        return ResponseEntity.of(problem).build();
    }
}
