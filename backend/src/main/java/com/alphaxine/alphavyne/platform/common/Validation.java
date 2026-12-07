package com.alphaxine.alphavyne.platform.common;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Collects every problem found in a request so the UI can show them all at once. */
public final class Validation {
    private final List<String> errors = new ArrayList<>();

    public static Validation start() { return new Validation(); }

    public Validation require(boolean ok, String message) {
        if (!ok) errors.add(message);
        return this;
    }

    public Validation notBlank(String value, String label) {
        if (value == null || value.isBlank()) errors.add(label + " is required.");
        return this;
    }

    public Validation matches(String value, Pattern p, String label, String hint) {
        if (value != null && !value.isBlank() && !p.matcher(value).matches()) errors.add(label + " " + hint);
        return this;
    }

    public Validation maxLength(String value, int max, String label) {
        if (value != null && value.length() > max) errors.add(label + " must be at most " + max + " characters.");
        return this;
    }

    public boolean ok() { return errors.isEmpty(); }

    public List<String> errors() { return List.copyOf(errors); }

    /** Throws 422 with all collected problems, if any. */
    public void check() {
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }
}
