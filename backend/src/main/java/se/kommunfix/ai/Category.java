package se.kommunfix.ai;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;
import java.util.Optional;

/** Case categories, shown with their Swedish names (also in the API and the prompt). */
public enum Category {
    STREETS("Gator och vägar"),
    STREET_LIGHTING("Gatubelysning"),
    PARKS("Parker och grönområden"),
    TREES("Träd och vegetation"),
    GRAFFITI("Klotter och skadegörelse"),
    LITTER("Nedskräpning och avfall"),
    SIGNS("Skyltar och trafiksignaler"),
    WATER("Vatten och avlopp"),
    SNOW("Snö och halka"),
    OTHER("Övrigt");

    private final String displayName;

    Category(String displayName) {
        this.displayName = displayName;
    }

    @JsonValue
    public String displayName() {
        return displayName;
    }

    /** Matches a Swedish display name or an enum name, ignoring case and surrounding spaces. */
    public static Optional<Category> fromText(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String wanted = text.trim().toLowerCase(Locale.ROOT);
        for (Category category : values()) {
            if (category.displayName.toLowerCase(Locale.ROOT).equals(wanted)
                    || category.name().toLowerCase(Locale.ROOT).equals(wanted)) {
                return Optional.of(category);
            }
        }
        return Optional.empty();
    }
}
