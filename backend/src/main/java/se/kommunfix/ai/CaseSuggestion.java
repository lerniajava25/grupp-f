package se.kommunfix.ai;

/**
 * An AI suggestion for a case, in Swedish; the user reviews and edits it.
 *
 * @param title at most 60 characters
 * @param description neutral and factual, at most 400 characters
 * @param isIssue false if the image shows no problem in a public space
 */
public record CaseSuggestion(
        String title, String description, Category category, boolean isIssue) {}
