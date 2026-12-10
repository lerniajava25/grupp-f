package se.kommunfix.ai;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * One image of the prompt evaluation ({@link PromptEvaluation}) and what its suggestion should
 * focus on.
 *
 * @param image the image file, inside the evaluation folder
 * @param focus words of which at least one should appear in the suggested title
 * @param expectedCategory the expected category's Swedish name, or null if not checked
 */
record PromptEvalCase(Path image, List<String> focus, String expectedCategory) {

    PromptEvalCase {
        focus = List.copyOf(focus);
    }

    /** MIME type by file extension: JPEG, PNG or WebP. */
    String contentType() {
        return contentTypeOf(image.getFileName().toString());
    }

    static String contentTypeOf(String fileName) {
        String name = fileName.toLowerCase(Locale.ROOT);
        if (name.endsWith(".jpg") || name.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (name.endsWith(".png")) {
            return "image/png";
        }
        if (name.endsWith(".webp")) {
            return "image/webp";
        }
        return null;
    }
}
