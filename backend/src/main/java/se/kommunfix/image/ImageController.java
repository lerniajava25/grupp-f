package se.kommunfix.image;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.SchemaProperty;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Image upload API (docs/api-images.md, Swagger UI at /swagger-ui.html). Talks only to {@link
 * ImageAnalysisService}.
 */
@RestController
@RequestMapping("/api/images")
@Tag(name = "Images", description = "Upload an image and get metadata plus an AI case suggestion")
public class ImageController {

    private static final String PROBLEM = "application/problem+json";

    private final ImageAnalysisService service;

    public ImageController(ImageAnalysisService service) {
        this.service = service;
    }

    /**
     * Analyses and stores one image sent as multipart field {@code file}. No {@code consumes} on
     * purpose: a non-multipart request gets the same 400 "file missing" problem instead of a 415.
     */
    @PostMapping("/analyze")
    @Operation(
            summary = "Analyse an image: metadata, private storage and an AI suggestion",
            description =
                    "Uploads one JPEG, PNG or WebP image (at most 10 MB) as multipart field"
                            + " `file`; HEIC is rejected (400). Reads EXIF/GPS from the upload, then"
                            + " stores only an upright JPEG copy (at most 2560 px, no metadata) privately"
                            + " (random UUID key, the filename and the original are never stored) and"
                            + " asks the AI for a suggested title, description and category. The AI"
                            + " gets a smaller copy of the stored JPEG. `suggestion` is null when the AI"
                            + " fails, times out or is out of quota.")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            schema = @Schema(type = "object", requiredProperties = "file"),
                            schemaProperties =
                                    @SchemaProperty(
                                            name = "file",
                                            schema =
                                                    @Schema(
                                                            type = "string",
                                                            format = "binary",
                                                            description =
                                                                    "JPEG, PNG or WebP, at most"
                                                                            + " 10 MB (no HEIC)"))))
    @ApiResponse(
            responseCode = "200",
            description = "Image stored and analysed",
            content =
                    @Content(
                            mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = ImageAnalysisResponse.class)))
    @ApiResponse(
            responseCode = "400",
            description =
                    "No `file` part, an empty file, an unsupported format (including HEIC), a"
                            + " declared content type that does not match the file, or an image that"
                            + " cannot be decoded (`reason`: EMPTY, UNSUPPORTED_TYPE,"
                            + " CONTENT_MISMATCH, UNREADABLE)",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class),
                            examples = {
                                @ExampleObject(
                                        name = "HEIC",
                                        value =
                                                """
                                                {"type":"about:blank","title":"Ogiltig bild",\
                                                "status":400,"detail":"HEIC stöds inte. Spara\
                                                 bilden som JPEG (mobilens webbläsare gör det\
                                                 oftast automatiskt).",\
                                                "instance":"/api/images/analyze",\
                                                "reason":"UNSUPPORTED_TYPE"}\
                                                """),
                                @ExampleObject(
                                        name = "CONTENT_MISMATCH",
                                        value =
                                                """
                                                {"type":"about:blank","title":"Ogiltig bild",\
                                                "status":400,"detail":"The file content is\
                                                 image/png but was declared as image/jpeg.",\
                                                "instance":"/api/images/analyze",\
                                                "reason":"CONTENT_MISMATCH"}\
                                                """)
                            }))
    @ApiResponse(
            responseCode = "413",
            description = "The image is larger than 10 MB",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class),
                            examples =
                                    @ExampleObject(
                                            name = "TOO_LARGE",
                                            value =
                                                    """
                                                    {"type":"about:blank",\
                                                    "title":"Bilden är för stor","status":413,\
                                                    "detail":"The upload is larger than the maximum of 10 MB.",\
                                                    "instance":"/api/images/analyze"}\
                                                    """)))
    public ImageAnalysisResponse analyze(
            @Parameter(hidden = true) @RequestPart("file") MultipartFile file) throws IOException {
        return service.analyze(file.getBytes(), file.getContentType());
    }
}
