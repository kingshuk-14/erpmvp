package com.alphaxine.alphavyne.platform.common.http;

import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.MDC;

/**
 * The correlation (request) id of the request being served (PLATFORM-066). {@link CorrelationIdFilter} sets it first thing in every request, returns it in the
 * {@code X-Request-Id} response header, error bodies carry it as {@code requestId}, and every log line prints it (logging.pattern.level). Support asks for it.
 */
public final class CorrelationId {
    public static final String HEADER = "X-Request-Id", MDC_KEY = "requestId";
    /** A caller-supplied id is accepted only in this shape (no whitespace, no control characters: it ends up in logs). */
    private static final Pattern ACCEPTED = Pattern.compile("[A-Za-z0-9._\\-]{8,64}");

    private CorrelationId() {}

    /** The caller's id if it has an acceptable shape, else a new random one. */
    public static String accept(String supplied) { return supplied != null && ACCEPTED.matcher(supplied).matches() ? supplied : UUID.randomUUID().toString(); }

    /** The id of the current request, or null outside a request (jobs, tests). */
    public static String current() { return MDC.get(MDC_KEY); }

    static void bind(String id) { MDC.put(MDC_KEY, id); }

    static void unbind() { MDC.remove(MDC_KEY); }
}
