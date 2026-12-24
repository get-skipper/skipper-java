package io.getskipper.core;

/** Thrown when {@code SKIPPER_MAX_QUARANTINE_FAIL} is set and a date is beyond the limit. */
public final class QuarantineLimitException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public QuarantineLimitException(String message) {
        super(message);
    }
}
