package fi.otsonip.agentic.core.validation;

import java.util.List;

/** The single result type shared by every validator in the core. */
public record ValidationResult(boolean ok, List<String> errors) {

    public ValidationResult {
        errors = errors == null ? List.of() : List.copyOf(errors);
    }

    public static ValidationResult success() {
        return new ValidationResult(true, List.of());
    }

    public static ValidationResult failed(List<String> errors) {
        return new ValidationResult(false, errors);
    }

    public static ValidationResult of(List<String> errors) {
        return errors.isEmpty() ? success() : failed(errors);
    }

    public String message() {
        return ok ? "ok" : String.join("; ", errors);
    }

    public void throwIfInvalid() {
        if (!ok) {
            throw new InvalidModelException(message());
        }
    }

    public static final class InvalidModelException extends RuntimeException {
        public InvalidModelException(String message) {
            super(message);
        }
    }
}
