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

/** Every error response has the shape {"errors": ["..."]} so the UI can list all problems at once. */
@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private static ResponseEntity<Map<String, List<String>>> body(int status, List<String> errors) {
        return ResponseEntity.status(status).body(Map.of("errors", errors));
    }

    @ExceptionHandler(PlatformException.class)
    public ResponseEntity<Map<String, List<String>>> platform(PlatformException ex) {
        return body(ex.status(), ex.errors());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, List<String>>> unreadable(HttpMessageNotReadableException ex) {
        return body(400, List.of("Malformed request body. Dates must be YYYY-MM-DD, amounts whole numbers "
                + "of minor units, and enum values exactly as documented."));
    }

    @ExceptionHandler({MethodArgumentTypeMismatchException.class, MissingServletRequestParameterException.class})
    public ResponseEntity<Map<String, List<String>>> badParam(Exception ex) {
        return body(400, List.of("Invalid or missing request parameter."));
    }

    /** Raised when a database trigger/constraint rejects the change (the last line of defence). */
    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Map<String, List<String>>> database(DataAccessException ex) {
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
    public ResponseEntity<Map<String, List<String>>> unexpected(Exception ex) {
        if (ex instanceof ErrorResponse er) {
            int status = er.getStatusCode().value();
            if (status >= 400 && status < 500) return body(status, List.of(clientMessage(status)));
        }
        log.error("Unexpected error", ex);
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
