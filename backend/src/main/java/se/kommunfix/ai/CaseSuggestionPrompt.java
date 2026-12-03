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

    private static final String RESOURCE = "/ai/case-suggestion-prompt.txt";

    private CaseSuggestionPrompt() {}

    public static String text() {
        return Holder.TEXT;
    }

    private static final class Holder {
        static final String TEXT = load();
    }

    private static String load() {
        try (InputStream in = CaseSuggestionPrompt.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("Missing prompt resource " + RESOURCE);
            }
            String categories =
                    Arrays.stream(Category.values())
                            .map(category -> "- " + category.displayName())
                            .collect(Collectors.joining("\n"));
            return new String(in.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("{{categories}}", categories);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
