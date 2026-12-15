package se.kommunfix.cases;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Who reports the case (docs/api-cases.md): personal data. First name, last name and email are
 * required, phone and address optional (blank counts as missing). No field may contain line breaks
 * or other control characters: they go into a plain-text email. The email must be one plain
 * address. {@link #toString()} shows nothing, so the values can never end up in a log.
 */
public record ReporterRequest(
        @NotBlank @Size(max = 100) @Pattern(regexp = NO_CONTROL_CHARACTERS) String firstName,
        @NotBlank @Size(max = 100) @Pattern(regexp = NO_CONTROL_CHARACTERS) String lastName,
        @NotBlank @Size(max = 254) @Email @Pattern(regexp = ReporterRequest.PLAIN_EMAIL)
                String email,
        @Size(max = 30) @Pattern(regexp = ReporterRequest.PHONE) String phone,
        @Size(max = 200) @Pattern(regexp = NO_CONTROL_CHARACTERS) String address) {

    static final String NO_CONTROL_CHARACTERS = "[^\\p{Cntrl}]*";

    /** local@domain.tld: no spaces, quotes, brackets, commas or semicolons; a dot in the domain. */
    static final String PLAIN_EMAIL =
            "[^@\\s\\p{Cntrl}\"<>,;:()\\[\\]\\\\]+@[^@\\s\\p{Cntrl}\"<>,;:()\\[\\]\\\\]+"
                    + "\\.[^@\\s\\p{Cntrl}\"<>,;:()\\[\\]\\\\.]{2,}";

    /** Digits, spaces, +, -, ( and ), at least five; or blank (missing). */
    static final String PHONE = "\\s*|[0-9+()\\- ]{5,30}";

    @Override
    public String toString() {
        return "ReporterRequest[hidden]";
    }
}
