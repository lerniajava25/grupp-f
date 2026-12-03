package se.kommunfix.image;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import se.kommunfix.storage.InvalidImageException;

/** RFC 7807 problem responses for the image API. Messages never echo the client's input. */
@RestControllerAdvice(assignableTypes = ImageController.class)
class ImageProblemHandler {

    @ExceptionHandler(InvalidImageException.class)
    ResponseEntity<ProblemDetail> invalidImage(
            InvalidImageException e, HttpServletRequest request) {
        boolean tooLarge = e.reason() == InvalidImageException.Reason.TOO_LARGE;
        ProblemDetail problem =
                problem(
                        tooLarge ? HttpStatus.CONTENT_TOO_LARGE : HttpStatus.BAD_REQUEST,
                        tooLarge ? "Bilden är för stor" : "Ogiltig bild",
                        e.getMessage(),
                        request);
        problem.setProperty("reason", e.reason().name());
        return ResponseEntity.of(problem).build();
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ProblemDetail> tooLarge(HttpServletRequest request) {
        return ResponseEntity.of(UploadLimitProblemHandler.tooLargeProblem(request)).build();
    }

    @ExceptionHandler({MissingServletRequestPartException.class, MultipartException.class})
    ResponseEntity<ProblemDetail> missingFile(HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.BAD_REQUEST,
                                "Fil saknas",
                                "Send the image as multipart/form-data in the field \"file\".",
                                request))
                .build();
    }

    static ProblemDetail problem(
            HttpStatus status, String title, String detail, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        problem.setInstance(URI.create(request.getRequestURI()));
        return problem;
    }
}
