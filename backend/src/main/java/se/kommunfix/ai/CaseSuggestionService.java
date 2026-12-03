package se.kommunfix.ai;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gets an AI suggestion for an image without ever failing the caller. The image is stripped of all
 * metadata first (no GPS reaches the provider); formats that cannot be stripped are not sent. Only
 * the exception type is logged, never image data or metadata.
 */
public class CaseSuggestionService {

    private static final Logger LOG = LoggerFactory.getLogger(CaseSuggestionService.class);

    private final ImageAnalyzer analyzer;
    private final MetadataStripper stripper;

    public CaseSuggestionService(ImageAnalyzer analyzer, MetadataStripper stripper) {
        this.analyzer = analyzer;
        this.stripper = stripper;
    }

    public Optional<CaseSuggestion> suggest(byte[] image, String contentType) {
        try {
            Optional<byte[]> stripped = stripper.strip(image, contentType);
            if (stripped.isEmpty()) {
                return Optional.empty();
            }
            Optional<CaseSuggestion> suggestion = analyzer.analyze(stripped.get(), contentType);
            return suggestion == null ? Optional.empty() : suggestion;
        } catch (RuntimeException e) {
            LOG.warn(
                    "AI analysis failed ({}); continuing without a suggestion",
                    e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
