package se.kommunfix.ai;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * An AI suggestion for a case, in Swedish; the user reviews and edits it.
 *
 * @param title at most 60 characters
 * @param description neutral and factual, at most 400 characters
 * @param isIssue false if the image shows no problem in a public space
 * @param containsFace the image shows a recognisable human face (not a person far away or from
 *     behind). Never sent to the client: such an image is rejected (docs/api-images.md).
 * @param containsLicensePlate the image shows a readable licence plate; never sent to the client
 */
public record CaseSuggestion(
        String title,
        String description,
        Category category,
        boolean isIssue,
        @JsonIgnore boolean containsFace,
        @JsonIgnore boolean containsLicensePlate) {

    /** A suggestion for an image without a face or a licence plate. */
    public CaseSuggestion(String title, String description, Category category, boolean isIssue) {
        this(title, description, category, isIssue, false, false);
    }

    /** The image must not be kept: it shows a recognisable face or a readable licence plate. */
    @JsonIgnore
    public boolean showsPersonOrPlate() {
        return containsFace || containsLicensePlate;
    }
}
