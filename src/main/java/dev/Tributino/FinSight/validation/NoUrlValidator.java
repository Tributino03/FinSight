package dev.Tributino.FinSight.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.text.Normalizer;
import java.util.regex.Pattern;

public class NoUrlValidator implements ConstraintValidator<NoUrl, String> {

    private static final Pattern LINK = Pattern.compile(
            "://"
                    + "|www\\."
                    + "|@"
                    + "|[\\p{L}\\p{M}\\p{N}-]+\\.(\\p{L}[\\p{L}\\p{M}]+|xn--[a-z0-9-]+)"
                    + "|(\\d{1,3}\\.){3}\\d{1,3}"
                    + "|\\p{Cf}",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null) {
            return true;
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC).replace('\u3002', '.');
        return !LINK.matcher(normalized).find();
    }
}
