package org.springframework.http;

public enum HttpStatus implements HttpStatusCode {
    OK(200), CREATED(201), NO_CONTENT(204), BAD_REQUEST(400), UNAUTHORIZED(401), FORBIDDEN(403), NOT_FOUND(404),
    METHOD_NOT_ALLOWED(405), NOT_ACCEPTABLE(406), CONFLICT(409), UNSUPPORTED_MEDIA_TYPE(415), UNPROCESSABLE_ENTITY(422), INTERNAL_SERVER_ERROR(500);
    private final int v;
    HttpStatus(int v) { this.v = v; }
    @Override public int value() { return v; }
}
