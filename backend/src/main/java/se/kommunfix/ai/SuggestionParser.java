package se.kommunfix.ai;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses the model's answer into a {@link CaseSuggestion}. Strict JSON: exactly one object
 * (optionally inside one ```json code fence), with string "title" (not blank) and "description" and
 * boolean "isIssue". Unknown or missing category becomes "Övrigt"; text is normalised, licence
 * plates are redacted and overlong text is trimmed. Anything else gives an empty result: this
 * method never throws.
 */
public final class SuggestionParser {

    public static final int MAX_TITLE = 60;
    public static final int MAX_DESCRIPTION = 400;
    private static final int MAX_ANSWER = 20_000;
    private static final Pattern FENCE =
            Pattern.compile("^```(?:json)?\\s*\\R(.*)\\R```$", Pattern.DOTALL);
    private static final ObjectMapper JSON =
            new ObjectMapper().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public Optional<CaseSuggestion> parse(String answer) {
        try {
            return parseStrict(answer);
        } catch (Exception e) { // malformed JSON or anything unexpected: no suggestion
            return Optional.empty();
        }
    }

    private static Optional<CaseSuggestion> parseStrict(String answer) throws Exception {
        if (answer == null || answer.length() > MAX_ANSWER) {
            return Optional.empty();
        }
        String text = answer.trim();
        Matcher fenced = FENCE.matcher(text);
        if (fenced.matches()) {
            text = fenced.group(1).trim();
        }
        if (text.isEmpty()) {
            return Optional.empty();
        }
        JsonNode node = JSON.readTree(text);
        if (node == null || !node.isObject()) {
            return Optional.empty();
        }
        JsonNode title = node.get("title");
        JsonNode description = node.get("description");
        JsonNode isIssue = node.get("isIssue");
        if (title == null
                || !title.isTextual()
                || description == null
                || !description.isTextual()
                || isIssue == null
                || !isIssue.isBoolean()) {
            return Optional.empty();
        }
        String cleanTitle = clean(title.asText(), MAX_TITLE);
        if (cleanTitle.isEmpty()) {
            return Optional.empty();
        }
        JsonNode category = node.get("category");
        Category parsedCategory =
                category != null && category.isTextual()
                        ? Category.fromText(category.asText()).orElse(Category.OTHER)
                        : Category.OTHER;
        return Optional.of(
                new CaseSuggestion(
                        cleanTitle,
                        clean(description.asText(), MAX_DESCRIPTION),
                        parsedCategory,
                        isIssue.asBoolean()));
    }

    /** Normalises whitespace, redacts licence plates and trims to {@code max} characters. */
    static String clean(String text, int max) {
        String normalised = LicensePlateRedactor.redact(text.replaceAll("\\s+", " ").trim());
        if (normalised.length() <= max) {
            return normalised;
        }
        String cut = normalised.substring(0, max - 1);
        int space = cut.lastIndexOf(' ');
        if (space > max / 2) {
            cut = cut.substring(0, space);
        }
        return cut.replaceAll("[\\s,.;:–-]+$", "") + "…";
    }
}
