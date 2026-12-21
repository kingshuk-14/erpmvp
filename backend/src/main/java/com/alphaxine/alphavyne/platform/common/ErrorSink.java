package com.alphaxine.alphavyne.platform.common;

/**
 * Told about failures and refusals while a request is answered (PLATFORM-065, 068, 011): the operations module keeps them so that an administrator can read them in the Admin Console without
 * access to the log aggregation. Implementations must never throw and must not write anything that could fail the request.
 */
public interface ErrorSink {
    /** An unexpected server error (HTTP 500). {@code requestId} may be null outside a request. */
    void unexpected(String requestId, String message, Throwable cause);

    /** A request refused for missing permission or scope (HTTP 403); {@code message} names what was missing. */
    void denied(String requestId, String message);

    /** A database read of at least 50 ms (PLATFORM-069): the statement text without its parameters. The sink applies its own threshold. */
    default void slow(String statement, long millis) {}
}
