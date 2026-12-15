package se.kommunfix.cases;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** The JSON body of POST /api/cases/{id}/verification/confirm: the six digits from the mail. */
public record ConfirmCodeRequest(@NotNull @Pattern(regexp = "[0-9]{6}") String code) {

    @Override
    public String toString() {
        return "ConfirmCodeRequest[hidden]";
    }
}
