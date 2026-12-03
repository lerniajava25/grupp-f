package se.kommunfix.ai;

/**
 * An AI suggestion for a case, in Swedish.
 *
 * @param isIssue false if the image shows no problem in a public space
 */
public record CaseSuggestion(
        String title, String description, Category category, boolean isIssue) {}
