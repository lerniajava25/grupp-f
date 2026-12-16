package se.kommunfix.cases;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import se.kommunfix.ai.Category;

/** A category's Swedish name or enum name ({@link Category#fromText}); null is invalid too. */
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = KnownCategory.Validator.class)
@interface KnownCategory {

    String message() default "must be a known category";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    /** Checks the text with {@link Category#fromText}. */
    class Validator implements ConstraintValidator<KnownCategory, String> {

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return Category.fromText(value).isPresent();
        }
    }
}
