package se.kommunfix.ai;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Collectors;

/**
 * The instruction sent to the AI provider, from resource ai/case-suggestion-prompt.txt. The
 * category list comes from {@link Category}, so the prompt and the parser always agree. The prompt
 * never contains GPS or other metadata.
 */
public final class CaseSuggestionPrompt {

    static final String RESOURCE = "/ai/case-suggestion-prompt.txt";

    private static final String CATEGORIES = "{{categories}}";

    private CaseSuggestionPrompt() {}

    public static String text() {
        return Holder.TEXT;
    }

    private static final class Holder {
        static final String TEXT = render(load(RESOURCE));
    }

    /** The template from a classpath resource, read as UTF-8. */
    static String load(String resource) {
        try (InputStream in = CaseSuggestionPrompt.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing prompt resource " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Replaces {{categories}} with one "- name" line per {@link Category}. */
    static String render(String template) {
        if (!template.contains(CATEGORIES)) {
            throw new IllegalStateException("The prompt template has no " + CATEGORIES);
        }
        String categories =
                Arrays.stream(Category.values())
                        .map(category -> "- " + category.displayName())
                        .collect(Collectors.joining("\n"));
        return template.replace(CATEGORIES, categories);
    }
}
