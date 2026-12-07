package com.alphaxine.alphavyne.platform.ai.internal;

import java.util.Map;

/** POST with timeout and bounded retry. Implementations must retry only transport failures, 429 and 5xx. */
public interface HttpTransport {
    record Response(int status, String body) {}

    Response post(String url, Map<String, String> headers, String body, int timeoutSeconds, int maxRetries) throws ProviderException;

    class ProviderException extends RuntimeException {
        private final int status;
        public ProviderException(String message, int status) { super(message); this.status = status; }
        public int status() { return status; }
    }
}
