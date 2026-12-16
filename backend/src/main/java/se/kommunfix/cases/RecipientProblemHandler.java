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

/**
 * RFC 7807 problem responses for POST /api/recipients/lookup, in the same style as the municipality
 * lookup. A position is personal data: it is never echoed and never logged; invalid fields are
 * reported by name only.
 */
@RestControllerAdvice(assignableTypes = RecipientController.class)
class RecipientProblemHandler {

    private static final String INVALID_REQUEST = "Ogiltig begäran";

    /** Bean validation on {@link RecipientLookupRequest} failed. */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidFields(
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
                        INVALID_REQUEST,
                        "latitude and longitude must be WGS84 decimal degrees within range, and"
                                + " category a known category.",
                        request);
        problem.setProperty("fields", fields);
        return ResponseEntity.of(problem).build();
    }

    /** The body is missing, is not JSON, or has a value of the wrong JSON type. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.BAD_REQUEST,
                                INVALID_REQUEST,
                                "The request body must be a JSON object with latitude, longitude"
                                        + " and category.",
                                request))
                .build();
    }

    @ExceptionHandler(PositionOutsideMunicipalityException.class)
    ResponseEntity<ProblemDetail> noMunicipality(HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.NOT_FOUND,
                                "Ingen kommun på platsen",
                                "No Swedish municipality covers this position.",
                                request))
                .build();
    }

    private static ProblemDetail problem(
            HttpStatus status, String title, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }
}
