package com.alphaxine.alphavyne.platform.common;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/** Every error response has the shape {"errors": ["..."], "requestId": "..."} so the UI can list all problems at once and support can find the request in the logs. */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);
    private List<ErrorSink> sinks = List.of();

    /** Optional (setter injection keeps the constructor): the operations module's error and denial log. A sink never fails a response. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setSinks(List<ErrorSink> sinks) { this.sinks = sinks == null ? List.of() : sinks; }

    /** {"errors":[...], "requestId":"..."}: the request id (PLATFORM-066) is the one in the X-Request-Id response header and in the log lines of the request; absent outside a request. */
    static ResponseEntity<Map<String, Object>> body(int status, List<String> errors) {
        String id = com.alphaxine.alphavyne.platform.common.http.CorrelationId.current();
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("errors", errors);
        if (id != null) m.put("requestId", id);
        return ResponseEntity.status(status).body(m);
    }

    @ExceptionHandler(PlatformException.class)
    public ResponseEntity<Map<String, Object>> platform(PlatformException ex) {
        if (ex.status() == 403) {
            for (ErrorSink k : sinks) {
                try { k.denied(com.alphaxine.alphavyne.platform.common.http.CorrelationId.current(), String.join(" ", ex.errors())); } catch (RuntimeException ignored) { /* a log must not fail the answer */ }
            }
        }
        return body(ex.status(), ex.errors());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException ex) {
        return body(400, List.of("Malformed request body. Dates must be YYYY-MM-DD, amounts whole numbers "
                + "of minor units, and enum values exactly as documented."));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<Map<String, Object>> badParam(Exception ex) {
        return body(400, List.of("Invalid or missing request parameter."));
    }

    /** Raised when a database trigger/constraint rejects the change (the last line of defence). */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, Object>> database(DataAccessException ex) {
        log.warn("Database rejected a change: {}", ex.getMostSpecificCause().getMessage());
        String msg = String.valueOf(ex.getMostSpecificCause().getMessage()).lines().findFirst().orElse("");
        msg = msg.replaceFirst("^ERROR:\\s*", "");
        return body(HttpStatus.CONFLICT.value(), List.of("The database rejected the change: " + msg));
    }

    /**
     * Last resort. Spring MVC's own exceptions that carry an HTTP status (404 for an unknown path, 405, 406, 415, 400 for a missing header...) implement
     * {@link ErrorResponse}; without this branch the catch-all below would turn them all into 500. They keep their status and the {"errors":[...]} shape.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> unexpected(Exception ex) {
        if (ex instanceof ErrorResponse er) {
            int status = er.getStatusCode().value();
            if (status >= 400 && status < 500) return body(status, List.of(clientMessage(status)));
        }
        log.error("Unexpected error", ex);
        for (ErrorSink k : sinks) {
            try { k.unexpected(com.alphaxine.alphavyne.platform.common.http.CorrelationId.current(), String.valueOf(ex.getMessage()), ex); } catch (RuntimeException ignored) { /* a log must not fail the answer */ }
        }
        return body(500, List.of("Unexpected server error."));
    }

    static String clientMessage(int status) {
        return switch (status) {
            case 404 -> "Resource not found.";
            case 405 -> "Method not allowed.";
            case 406 -> "Not acceptable.";
            case 415 -> "Unsupported media type.";
            default -> "The request was rejected.";
        };
    }
}
