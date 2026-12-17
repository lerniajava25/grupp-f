package se.kommunfix.ai;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Parses the model's answer into a {@link CaseSuggestion}. Strict JSON: exactly one object
 * (optionally inside one ```json code fence), with string "title" (not blank) and "description" and
 * boolean "isIssue". "containsFace" and "containsLicensePlate" must be booleans when present; a
 * missing one counts as false, so an answer without them works as before. Unknown or missing
 * category becomes "Övrigt"; text is normalised, licence plates are redacted and overlong text is
 * trimmed. Anything else gives an empty result: this method never throws.
 */
public final class SuggestionParser {

    public static final int MAX_TITLE = 60;
    public static final int MAX_DESCRIPTION = 400;
    private static final int MAX_ANSWER = 20_000;
    private static final Pattern FENCE =
            Pattern.compile("^```(?:json)?\\s*\\R(.*)\\R```$", Pattern.DOTALL);
    private static final JsonMapper JSON =
            JsonMapper.builder().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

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
                || !title.isString()
                || description == null
                || !description.isString()
                || isIssue == null
                || !isIssue.isBoolean()) {
            return Optional.empty();
        }
        String cleanTitle = clean(title.asString(), MAX_TITLE);
        if (cleanTitle.isEmpty()) {
            return Optional.empty();
        }
        Optional<Boolean> face = flag(node, "containsFace");
        Optional<Boolean> plate = flag(node, "containsLicensePlate");
        if (face.isEmpty() || plate.isEmpty()) {
            return Optional.empty();
        }
        JsonNode category = node.get("category");
        Category parsedCategory =
                category != null && category.isString()
                        ? Category.fromText(category.asString()).orElse(Category.OTHER)
                        : Category.OTHER;
        return Optional.of(
                new CaseSuggestion(
                        cleanTitle,
                        clean(description.asString(), MAX_DESCRIPTION),
                        parsedCategory,
                        isIssue.asBoolean(),
                        face.get(),
                        plate.get()));
    }

    /** False when missing, the value when a boolean, empty (an unusable answer) otherwise. */
    private static Optional<Boolean> flag(JsonNode node, String name) {
        JsonNode value = node.get(name);
        if (value == null) {
            return Optional.of(false);
        }
        return value.isBoolean() ? Optional.of(value.asBoolean()) : Optional.empty();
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
