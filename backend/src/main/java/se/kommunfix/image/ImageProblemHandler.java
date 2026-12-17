package se.kommunfix.image;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;
import se.kommunfix.storage.InvalidImageException;
import se.kommunfix.storage.StorageUnavailableException;

/** RFC 7807 problem responses for the image API. Messages never echo the client's input. */
@RestControllerAdvice(assignableTypes = ImageController.class)
class ImageProblemHandler {

    private static final Logger LOG = LoggerFactory.getLogger(ImageProblemHandler.class);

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

    @ExceptionHandler(InvalidImageKeyException.class)
    ResponseEntity<ProblemDetail> invalidKey(
            InvalidImageKeyException e, HttpServletRequest request) {
        ProblemDetail problem =
                problem(HttpStatus.BAD_REQUEST, "Ogiltig bildnyckel", e.getMessage(), request);
        // The path holds the invalid key: never echo client input.
        problem.setInstance(URI.create("/api/images"));
        return ResponseEntity.of(problem).build();
    }

    @ExceptionHandler(ImageNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(ImageNotFoundException e, HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(HttpStatus.NOT_FOUND, "Bilden finns inte", e.getMessage(), request))
                .build();
    }

    /** The AI saw a face or a licence plate: the image was not stored, or has been deleted. */
    @ExceptionHandler(ImageRejectedException.class)
    ResponseEntity<ProblemDetail> rejected(ImageRejectedException e, HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.UNPROCESSABLE_CONTENT,
                                "Bilden visar en person eller en registreringsskylt",
                                "The image shows a recognisable face or a readable licence plate."
                                        + " It is not stored; take a new photo without them.",
                                request))
                .build();
    }

    /** "Kör AI igen" on an image that a case already uses: refused, and the image is kept. */
    @ExceptionHandler(ImageInUseException.class)
    ResponseEntity<ProblemDetail> inUse(ImageInUseException e, HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.CONFLICT,
                                "Bilden hör redan till ett ärende",
                                "The image already belongs to a case; its suggestion cannot be"
                                        + " made again.",
                                request))
                .build();
    }

    @ExceptionHandler(InvalidPositionException.class)
    ResponseEntity<ProblemDetail> invalidPosition(
            InvalidPositionException e, HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.BAD_REQUEST,
                                "Ogiltig position",
                                e.getMessage(),
                                request))
                .build();
    }

    @ExceptionHandler(HeicNotConvertedException.class)
    ResponseEntity<ProblemDetail> heicNotConverted(
            HeicNotConvertedException e, HttpServletRequest request) {
        return ResponseEntity.of(
                        problem(
                                HttpStatus.SERVICE_UNAVAILABLE,
                                "HEIC kan inte konverteras just nu",
                                e.getMessage(),
                                request))
                .build();
    }

    /** Garage failed: the cause is logged (class only), never sent to the client. */
    @ExceptionHandler(StorageUnavailableException.class)
    ResponseEntity<ProblemDetail> storageUnavailable(
            StorageUnavailableException e, HttpServletRequest request) {
        LOG.warn(
                "Image storage failed: {}",
                e.getCause() == null ? "unknown" : e.getCause().getClass().getSimpleName());
        return ResponseEntity.of(
                        problem(
                                HttpStatus.BAD_GATEWAY,
                                "Bildlagringen svarar inte",
                                "The image storage did not answer. Try again later.",
                                request))
                .build();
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
