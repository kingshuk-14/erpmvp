package com.alphaxine.alphavyne.platform.common;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;

/** Wave 6: Spring MVC's own status-carrying exceptions (404 unknown path, 405, 415...) must keep their status instead of becoming the catch-all 500. */
class ApiExceptionHandlerTest {
    /** Same shape as Spring's HttpRequestMethodNotSupportedException, NoResourceFoundException, HttpMediaTypeNotSupportedException: an exception that is an ErrorResponse. */
    static final class MvcStatus extends RuntimeException implements ErrorResponse {
        private final HttpStatus status;
        MvcStatus(HttpStatus status) { super(status.name()); this.status = status; }
        @Override public HttpStatusCode getStatusCode() { return status; }
        @Override public ProblemDetail getBody() { return ProblemDetail.forStatus(status); }
    }

    private final ApiExceptionHandler handler = new ApiExceptionHandler();

    private static int status(ResponseEntity<Map<String, List<String>>> r) { return r.getStatusCode().value(); }

    @Test void springMvcClientErrorsKeepTheirStatusAndTheErrorsShape() {
        var nf = handler.unexpected(new MvcStatus(HttpStatus.NOT_FOUND));
        assertEquals(404, status(nf));
        assertEquals(List.of("Resource not found."), nf.getBody().get("errors"));
        assertEquals(405, status(handler.unexpected(new MvcStatus(HttpStatus.METHOD_NOT_ALLOWED))));
        assertEquals(415, status(handler.unexpected(new MvcStatus(HttpStatus.UNSUPPORTED_MEDIA_TYPE))));
        assertEquals(400, status(handler.unexpected(new MvcStatus(HttpStatus.BAD_REQUEST))));
    }

    @Test void anythingElseIsStillAnOpaque500() {
        var r = handler.unexpected(new IllegalStateException("secret internals"));
        assertEquals(500, status(r));
        assertEquals(List.of("Unexpected server error."), r.getBody().get("errors"));
        assertEquals(500, status(handler.unexpected(new MvcStatus(HttpStatus.INTERNAL_SERVER_ERROR))));   // an ErrorResponse with a 5xx is not echoed
    }
}
