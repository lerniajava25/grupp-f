package se.kommunfix.ai;

import java.util.Optional;

/**
 * Provider-independent image analysis. Implementations receive only the image (already stripped of
 * metadata by {@link CaseSuggestionService}) and its content type: never GPS or other metadata.
 */
public interface ImageAnalyzer {

    /**
     * A suggestion, or empty if the provider gave no usable answer. May throw on provider errors.
     */
    Optional<CaseSuggestion> analyze(byte[] image, String contentType);
}
