package com.site.webapp.security;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.nio.charset.StandardCharsets;

import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Target(FIELD)
@Retention(RUNTIME)
@Constraint(validatedBy = NewPassword.Validator.class)
public @interface NewPassword {
    String MESSAGE = "Пароль должен содержать не менее 8 символов и занимать не более 72 байт в UTF-8";

    String message() default MESSAGE;
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<NewPassword, String> {
        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return value == null || value.isBlank() || meetsPolicy(value);
        }

        public static boolean meetsPolicy(String value) {
            return value != null && !value.isBlank() && value.codePointCount(0, value.length()) >= 8
                    && value.getBytes(StandardCharsets.UTF_8).length <= 72;
        }
    }
}
