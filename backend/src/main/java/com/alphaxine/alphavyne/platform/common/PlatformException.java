package com.alphaxine.alphavyne.platform.common;

import java.util.List;

/**
 * Base for every error that maps to an HTTP response of the shape {"errors":["..."]}.
 * Status is a plain int so the domain stays free of web types.
 */
public class PlatformException extends RuntimeException {
    private final int status;
    private final List<String> errors;

    public PlatformException(int status, List<String> errors) {
        super(String.join("; ", errors));
        this.status = status;
        this.errors = List.copyOf(errors);
    }

    public PlatformException(int status, String error) { this(status, List.of(error)); }

    public int status() { return status; }

    public List<String> errors() { return errors; }

    /** 400 - malformed request. */
    public static class BadRequest extends PlatformException {
        public BadRequest(String e) { super(400, e); }
    }

    /** 401 - not authenticated. */
    public static class Unauthorized extends PlatformException {
        public Unauthorized(String e) { super(401, e); }
    }

    /** 403 - authenticated but not allowed. */
    public static class Forbidden extends PlatformException {
        public Forbidden(String e) { super(403, e); }
    }

    /** 404. */
    public static class NotFound extends PlatformException {
        public NotFound(String e) { super(404, e); }
    }

    /** 409 - conflicts with current state (duplicate key, stale version...). */
    public static class Conflict extends PlatformException {
        public Conflict(String e) { super(409, e); }
    }

    /** 422 - business-rule / validation failure; carries every problem found. */
    public static class Invalid extends PlatformException {
        public Invalid(List<String> e) { super(422, e); }
        public Invalid(String e) { super(422, e); }
    }
}
