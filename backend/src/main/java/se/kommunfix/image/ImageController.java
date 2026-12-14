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
import java.util.Optional;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import se.kommunfix.storage.StoredObject;

/**
 * Image API (docs/api-images.md, Swagger UI at /swagger-ui.html): upload and analyse an image, and
 * view a stored image. Talks only to {@link ImageAnalysisService}.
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
                    "Uploads one JPEG, PNG, WebP or HEIC image (at most 10 MB) as multipart field"
                            + " `file`. HEIC (iPhone) is converted to JPEG. Reads EXIF/GPS from the upload, then"
                            + " stores only an upright JPEG copy (at most 2560 px, no metadata) privately"
                            + " (random UUID key, the filename and the original are never stored) and"
                            + " asks the AI for a suggested title, description and category. The AI"
                            + " gets a smaller copy of the stored JPEG. `suggestion` is null when the AI"
                            + " fails, times out or is out of quota. Send the device's position too:"
                            + " `location` then uses it for a new photo without GPS"
                            + " (`source`: EXIF, DEVICE or NONE).")
    @io.swagger.v3.oas.annotations.parameters.RequestBody(
            required = true,
            content =
                    @Content(
                            mediaType = MediaType.MULTIPART_FORM_DATA_VALUE,
                            schema = @Schema(type = "object", requiredProperties = "file"),
                            schemaProperties = {
                                @SchemaProperty(
                                        name = "file",
                                        schema =
                                                @Schema(
                                                        type = "string",
                                                        format = "binary",
                                                        description =
                                                                "JPEG, PNG, WebP or HEIC, at most"
                                                                        + " 10 MB")),
                                @SchemaProperty(
                                        name = "latitude",
                                        schema =
                                                @Schema(
                                                        type = "number",
                                                        minimum = "-90",
                                                        maximum = "90",
                                                        description =
                                                                "The device's WGS84 latitude; only"
                                                                        + " with longitude")),
                                @SchemaProperty(
                                        name = "longitude",
                                        schema =
                                                @Schema(
                                                        type = "number",
                                                        minimum = "-180",
                                                        maximum = "180",
                                                        description =
                                                                "The device's WGS84 longitude; only"
                                                                        + " with latitude")),
                                @SchemaProperty(
                                        name = "accuracyMeters",
                                        schema =
                                                @Schema(
                                                        type = "number",
                                                        minimum = "0",
                                                        description =
                                                                "Accuracy of the device's position"
                                                                        + " in metres"))
                            }))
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
                    "No `file` part, an empty file, an unsupported format, a"
                            + " declared content type that does not match the file, or an image that"
                            + " cannot be decoded (`reason`: EMPTY, UNSUPPORTED_TYPE,"
                            + " CONTENT_MISMATCH, UNREADABLE). Also an invalid position (`title`:"
                            + " Ogiltig position)",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class),
                            examples = {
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
    @ApiResponse(
            responseCode = "503",
            description = "The image is HEIC and cannot be converted right now; JPEG still works",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class)))
    public ImageAnalysisResponse analyze(
            @Parameter(hidden = true) @RequestPart("file") MultipartFile file,
            @Parameter(hidden = true) @RequestParam(required = false) String latitude,
            @Parameter(hidden = true) @RequestParam(required = false) String longitude,
            @Parameter(hidden = true) @RequestParam(required = false) String accuracyMeters)
            throws IOException {
        Optional<DevicePosition> device = DevicePosition.parse(latitude, longitude, accuracyMeters);
        return service.analyze(file.getBytes(), file.getContentType(), device);
    }

    /**
     * Streams a stored JPEG from Garage through the backend, so Garage stays internal. Not
     * protected yet (there is no login); see docs/security.md.
     */
    @GetMapping("/{objectKey}")
    @Operation(
            summary = "View a stored image",
            description =
                    "Streams the stored JPEG (the normalised copy, never the original upload) with"
                            + " `Cache-Control: private`. The key is the `objectKey` from POST"
                            + " /api/images/analyze and must be a UUID. **Not protected yet:** there"
                            + " is no login; when login arrives this endpoint must only serve images"
                            + " the caller may see (docs/security.md).")
    @ApiResponse(
            responseCode = "200",
            description = "The stored JPEG",
            content =
                    @Content(
                            mediaType = MediaType.IMAGE_JPEG_VALUE,
                            schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(
            responseCode = "400",
            description = "The key is not a UUID (nothing is sent to storage)",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "404",
            description = "There is no image with this key",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class)))
    @ApiResponse(
            responseCode = "502",
            description = "The image storage (Garage) did not answer",
            content =
                    @Content(
                            mediaType = PROBLEM,
                            schema = @Schema(implementation = ProblemDetail.class)))
    public ResponseEntity<InputStreamResource> view(
            @Parameter(
                            description = "The image's key from POST /api/images/analyze",
                            schema = @Schema(type = "string", format = "uuid"))
                    @PathVariable
                    String objectKey) {
        StoredObject image = service.open(objectKey);
        ResponseEntity.BodyBuilder response =
                ResponseEntity.ok()
                        .contentType(MediaType.IMAGE_JPEG)
                        .cacheControl(CacheControl.empty().cachePrivate())
                        .header("X-Content-Type-Options", "nosniff");
        if (image.size() >= 0) {
            response.contentLength(image.size());
        }
        return response.body(new InputStreamResource(image.content()));
    }
}
