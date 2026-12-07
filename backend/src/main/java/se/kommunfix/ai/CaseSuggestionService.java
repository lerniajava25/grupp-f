package se.kommunfix.ai;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gets an AI suggestion for an image without ever failing the caller. The provider only gets the AI
 * copy from {@link AiImageConverter} (upright JPEG, at most 1600 px, no metadata, so no GPS); the
 * original is never sent or changed. Images that cannot be converted are not sent. Only the
 * exception type is logged, never image data or metadata.
 */
public class CaseSuggestionService {

    private static final Logger LOG = LoggerFactory.getLogger(CaseSuggestionService.class);

    private final ImageAnalyzer analyzer;
    private final AiImageConverter converter;

    public CaseSuggestionService(ImageAnalyzer analyzer, MetadataStripper stripper) {
        this(analyzer, new AiImageConverter(stripper));
    }

    public CaseSuggestionService(ImageAnalyzer analyzer, AiImageConverter converter) {
        this.analyzer = analyzer;
        this.converter = converter;
    }

    public Optional<CaseSuggestion> suggest(byte[] image, String contentType) {
        try {
            Optional<AiImage> copy = converter.convert(image, contentType);
            if (copy.isEmpty()) {
                return Optional.empty(); // the converter logged why
            }
            Optional<CaseSuggestion> suggestion =
                    analyzer.analyze(copy.get().jpeg(), AiImage.CONTENT_TYPE);
            return suggestion == null ? Optional.empty() : suggestion;
        } catch (RuntimeException e) {
            LOG.warn(
                    "AI analysis failed ({}); continuing without a suggestion",
                    e.getClass().getSimpleName());
            return Optional.empty();
        }
    }
}
