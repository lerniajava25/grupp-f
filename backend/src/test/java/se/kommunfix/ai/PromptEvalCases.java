package se.kommunfix.ai;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

/**
 * Reads the prompt evaluation's YAML file:
 *
 * <pre>
 * cases:
 *   - image: pothole.jpg              # relative to the folder; JPEG, PNG or WebP
 *     focus: [potthål, hål]           # one word or a list; one must appear in the title
 *     category: Gator och vägar       # optional
 * </pre>
 *
 * Only plain YAML is accepted (SnakeYAML's SafeConstructor: no Java types), and every image must
 * stay inside the folder.
 */
final class PromptEvalCases {

    private PromptEvalCases() {}

    static List<PromptEvalCase> parse(String yaml, Path folder) {
        Object root;
        try {
            root = new Yaml(new SafeConstructor(new LoaderOptions())).load(yaml);
        } catch (YAMLException e) {
            throw new IllegalArgumentException("Invalid YAML: " + e.getMessage(), e);
        }
        if (root == null) {
            return List.of();
        }
        if (!(root instanceof Map<?, ?> map) || !(map.get("cases") instanceof List<?> items)) {
            if (root instanceof Map<?, ?> map
                    && map.containsKey("cases")
                    && map.get("cases") == null) {
                return List.of();
            }
            throw new IllegalArgumentException("The YAML file needs a top-level list \"cases\"");
        }
        Path base = folder.toAbsolutePath().normalize();
        List<PromptEvalCase> cases = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            cases.add(parseCase(items.get(i), i + 1, base));
        }
        return List.copyOf(cases);
    }

    private static PromptEvalCase parseCase(Object item, int number, Path base) {
        String where = "case " + number;
        if (!(item instanceof Map<?, ?> entry)) {
            throw new IllegalArgumentException(where + ": expected image, focus and category");
        }
        if (!(entry.get("image") instanceof String image) || image.isBlank()) {
            throw new IllegalArgumentException(where + ": \"image\" is missing");
        }
        Path path = base.resolve(image).normalize();
        if (Path.of(image).isAbsolute() || !path.startsWith(base)) {
            throw new IllegalArgumentException(where + ": the image must be inside " + base);
        }
        if (PromptEvalCase.contentTypeOf(image) == null) {
            throw new IllegalArgumentException(where + ": images must be JPEG, PNG or WebP");
        }
        List<String> focus = focus(entry.get("focus"));
        if (focus.isEmpty()) {
            throw new IllegalArgumentException(where + ": \"focus\" needs at least one word");
        }
        Object category = entry.get("category");
        return new PromptEvalCase(
                path, focus, category == null ? null : String.valueOf(category).trim());
    }

    private static List<String> focus(Object value) {
        List<String> words = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object word : list) {
                if (word != null && !String.valueOf(word).isBlank()) {
                    words.add(String.valueOf(word).trim());
                }
            }
        } else if (value != null && !String.valueOf(value).isBlank()) {
            words.add(String.valueOf(value).trim());
        }
        return words;
    }
}
