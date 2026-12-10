package se.kommunfix.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The prompt evaluation's short report: one line per image and how many matched their focus. */
final class PromptEvalReport {

    private final Path folder;
    private final List<String> lines = new ArrayList<>();
    private int matched;

    PromptEvalReport() {
        this(null);
    }

    /** Image names are shown relative to {@code folder} (null: as given). */
    PromptEvalReport(Path folder) {
        this.folder = folder == null ? null : folder.toAbsolutePath().normalize();
    }

    /** True if the title contains one of the focus words (case-insensitive). */
    static boolean focusMatched(PromptEvalCase evalCase, CaseSuggestion suggestion) {
        String title = suggestion.title().toLowerCase(Locale.ROOT);
        return evalCase.focus().stream()
                .anyMatch(word -> title.contains(word.toLowerCase(Locale.ROOT)));
    }

    void add(PromptEvalCase evalCase, Optional<CaseSuggestion> suggestion) {
        String name = name(evalCase.image());
        if (suggestion.isEmpty()) {
            lines.add(name + " | no suggestion (see the log) | focus: no");
            return;
        }
        CaseSuggestion s = suggestion.get();
        boolean focus = focusMatched(evalCase, s);
        if (focus) {
            matched++;
        }
        String category = s.category().displayName();
        StringBuilder line =
                new StringBuilder(name)
                        .append(" | ")
                        .append(s.title())
                        .append(" | ")
                        .append(category)
                        .append(" | focus: ")
                        .append(focus ? "yes" : "no");
        if (evalCase.expectedCategory() != null
                && !evalCase.expectedCategory().equalsIgnoreCase(category)) {
            line.append(" | expected category ").append(evalCase.expectedCategory());
        }
        lines.add(line.toString());
    }

    int matched() {
        return matched;
    }

    int total() {
        return lines.size();
    }

    String text() {
        return String.join("\n", lines) + "\n\nFocus matched: " + matched + " of " + total() + "\n";
    }

    private String name(Path image) {
        Path absolute = image.toAbsolutePath().normalize();
        if (folder != null && absolute.startsWith(folder)) {
            return folder.relativize(absolute).toString().replace('\\', '/');
        }
        return image.toString();
    }
}
