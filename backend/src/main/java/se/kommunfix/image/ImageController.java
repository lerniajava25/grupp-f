package se.kommunfix.image;

import java.io.IOException;
import java.util.Optional;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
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
 * Image API (docs/api-images.md): upload and analyse an image, and view a stored image. Talks only
 * to {@link ImageAnalysisService}.
 */
@RestController
@RequestMapping("/api/images")
public class ImageController {

    private final ImageAnalysisService service;

    public ImageController(ImageAnalysisService service) {
        this.service = service;
    }

    /**
     * Analyses and stores one image sent as multipart field {@code file}. No {@code consumes} on
     * purpose: a non-multipart request gets the same 400 "file missing" problem instead of a 415.
     */
    @PostMapping("/analyze")
    public ImageAnalysisResponse analyze(
            @RequestPart("file") MultipartFile file,
            @RequestParam(required = false) String latitude,
            @RequestParam(required = false) String longitude,
            @RequestParam(required = false) String accuracyMeters)
            throws IOException {
        Optional<DevicePosition> device = DevicePosition.parse(latitude, longitude, accuracyMeters);
        return service.analyze(file.getBytes(), file.getContentType(), device);
    }

    /**
     * "Kör AI igen": asks the AI again about a stored image, without a new upload. Counts toward
     * the analysis rate limit.
     */
    @PostMapping("/{objectKey}/suggestion")
    public SuggestionResponse suggestAgain(@PathVariable String objectKey) {
        return new SuggestionResponse(service.suggestAgain(objectKey).orElse(null));
    }

    /**
     * Streams a stored JPEG from Garage through the backend, so Garage stays internal. Not
     * protected yet (there is no login); see docs/security.md.
     */
    @GetMapping("/{objectKey}")
    public ResponseEntity<InputStreamResource> view(@PathVariable String objectKey) {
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
