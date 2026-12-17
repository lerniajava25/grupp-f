package se.kommunfix.image;

import se.kommunfix.ai.CaseSuggestion;

/**
 * The answer of POST /api/images/{objectKey}/suggestion.
 *
 * @param suggestion the new suggestion, or null when the AI gave no usable answer
 */
public record SuggestionResponse(CaseSuggestion suggestion) {}
