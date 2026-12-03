package se.kommunfix.image;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 413 for uploads above the multipart limit (spring.servlet.multipart.max-file-size = 10MB, the
 * same limit as StorageService). Spring rejects such requests while parsing the multipart body,
 * before a controller is chosen, so this advice cannot be scoped to ImageController; it handles
 * only this one exception.
 */
@RestControllerAdvice
class UploadLimitProblemHandler {

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> tooLarge(HttpServletRequest request) {
        return ResponseEntity.of(tooLargeProblem(request)).build();
    }

    static ProblemDetail tooLargeProblem(HttpServletRequest request) {
        return ImageProblemHandler.problem(
                HttpStatus.PAYLOAD_TOO_LARGE,
                "Bilden är för stor",
                "The upload is larger than the maximum of 10 MB.",
                request);
    }
}
