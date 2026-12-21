package org.springframework.http;

public class ResponseEntity<T> {
    private final int status; private final T body;
    private ResponseEntity(int s, T b) { status = s; body = b; }
    public static Builder status(int s) { return new Builder(s); }
    public static Builder status(HttpStatus s) { return new Builder(s.value()); }
    public int statusValue() { return status; }   // harness only; the real class has getStatusCode().value()
    public HttpStatusCode getStatusCode() { return () -> status; }
    public T getBody() { return body; }
    public static class Builder {
        private final int s; Builder(int s) { this.s = s; }
        public <T> ResponseEntity<T> body(T b) { return new ResponseEntity<>(s, b); }
    }
}
