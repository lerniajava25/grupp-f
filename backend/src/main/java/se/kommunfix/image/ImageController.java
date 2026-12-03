package se.kommunfix.image;

import java.io.IOException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Image upload API (docs/api-images.md). Talks only to {@link ImageAnalysisService}. */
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
    public ImageAnalysisResponse analyze(@RequestPart("file") MultipartFile file)
            throws IOException {
        return service.analyze(file.getBytes(), file.getContentType());
    }
}
