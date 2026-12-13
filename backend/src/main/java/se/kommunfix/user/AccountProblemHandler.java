package se.kommunfix.user;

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
 * Problem responses for the accounts API. Titles Swedish, details English. Never echoes an email or
 * a password, and every failed login gets exactly the same answer.
 */
@RestControllerAdvice(assignableTypes = {AuthController.class, MeController.class})
class AccountProblemHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ProblemDetail> invalidFields(
            MethodArgumentNotValidException e, HttpServletRequest request) {
        return invalidFields(
                e.getBindingResult().getFieldErrors().stream()
                        .map(FieldError::getField)
                        .distinct()
                        .sorted()
                        .toList(),
                request);
    }

    @ExceptionHandler(InvalidAccountFieldsException.class)
    ResponseEntity<ProblemDetail> invalidFields(
            InvalidAccountFieldsException e, HttpServletRequest request) {
        return invalidFields(e.fields(), request);
    }

    @ExceptionHandler(EmailTakenException.class)
    ResponseEntity<ProblemDetail> emailTaken(EmailTakenException e, HttpServletRequest request) {
        return respond(
                HttpStatus.CONFLICT,
                "E-postadressen används redan",
                e.getMessage(),
                request.getRequestURI());
    }

    @ExceptionHandler(LoginFailedException.class)
    ResponseEntity<ProblemDetail> loginFailed(LoginFailedException e, HttpServletRequest request) {
        return respond(
                HttpStatus.UNAUTHORIZED,
                "Inloggningen misslyckades",
                e.getMessage(),
                request.getRequestURI());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ProblemDetail> unreadable(HttpServletRequest request) {
        return respond(
                HttpStatus.BAD_REQUEST,
                "Ogiltig begäran",
                "The request body must be a JSON object with the documented fields.",
                request.getRequestURI());
    }

    private static ResponseEntity<ProblemDetail> invalidFields(
            List<String> fields, HttpServletRequest request) {
        ProblemDetail problem =
                problem(
                        HttpStatus.BAD_REQUEST,
                        "Ogiltigt konto",
                        "One or more fields are missing or invalid.",
                        request.getRequestURI());
        problem.setProperty("fields", fields);
        return ResponseEntity.of(problem).build();
    }

    private static ResponseEntity<ProblemDetail> respond(
            HttpStatus status, String title, String detail, String instance) {
        return ResponseEntity.of(problem(status, title, detail, instance)).build();
    }

    private static ProblemDetail problem(
            HttpStatus status, String title, String detail, String instance) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(instance));
        return problem;
    }
}
