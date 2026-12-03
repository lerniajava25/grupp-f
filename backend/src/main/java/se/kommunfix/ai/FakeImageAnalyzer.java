package se.kommunfix.ai;

import java.util.Optional;

/**
 * Deterministic analyzer for tests and for when no AI provider is configured. It does not look at
 * the image: it always returns the same, clearly marked placeholder suggestion (through the real
 * {@link SuggestionParser}).
 */
public class FakeImageAnalyzer implements ImageAnalyzer {

    static final String ANSWER =
            "{\"title\":\"Förslag saknas (ingen AI)\","
                    + "\"description\":\"Ingen AI-tjänst är konfigurerad, så det här är ett automatiskt"
                    + " platshållarförslag. Beskriv problemet själv.\","
                    + "\"category\":\"Övrigt\",\"isIssue\":true}";

    private final SuggestionParser parser = new SuggestionParser();

    @Override
    public Optional<CaseSuggestion> analyze(byte[] image, String contentType) {
        return parser.parse(ANSWER);
    }
}
