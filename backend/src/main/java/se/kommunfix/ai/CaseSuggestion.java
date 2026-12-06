package se.kommunfix.ai;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An AI suggestion for a case, in Swedish.
 *
 * @param isIssue false if the image shows no problem in a public space
 */
@Schema(description = "AI suggestion for a case, in Swedish; the user reviews and edits it")
public record CaseSuggestion(
        @Schema(description = "At most 60 characters", example = "Trasig gatlykta") String title,
        @Schema(
                        description = "Neutral and factual, at most 400 characters",
                        example = "Gatlyktan vid gångvägen lyser inte och glaset är krossat.")
                String description,
        Category category,
        @Schema(description = "false if the image shows no problem in a public space")
                boolean isIssue) {}
