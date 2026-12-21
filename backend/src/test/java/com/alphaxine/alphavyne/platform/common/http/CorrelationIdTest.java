package com.alphaxine.alphavyne.platform.common.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.ApiExceptionHandler;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** PLATFORM-066: a correlation id per request, in the response header, in the logging context while the request runs, and in error bodies. */
class CorrelationIdTest {
    private static HttpServletRequest request(String header) {
        return (HttpServletRequest) Proxy.newProxyInstance(CorrelationIdTest.class.getClassLoader(), new Class<?>[] {HttpServletRequest.class},
                (p, m, a) -> "getHeader".equals(m.getName()) && CorrelationId.HEADER.equals(a[0]) ? header : null);
    }

    private static HttpServletResponse response(Map<String, String> headers) {
        return (HttpServletResponse) Proxy.newProxyInstance(CorrelationIdTest.class.getClassLoader(), new Class<?>[] {HttpServletResponse.class},
                (p, m, a) -> { if ("setHeader".equals(m.getName())) headers.put((String) a[0], (String) a[1]); return null; });
    }

    private static String run(String incoming, Map<String, String> headers, AtomicReference<String> seenInside) throws Exception {
        FilterChain chain = (rq, rs) -> seenInside.set(CorrelationId.current());
        new CorrelationIdFilter().doFilter(request(incoming), response(headers), chain);
        return headers.get(CorrelationId.HEADER);
    }

    @Test void everyRequestGetsAnIdInTheHeaderAndTheLoggingContextAndItIsCleared() throws Exception {
        Map<String, String> h = new HashMap<>();
        AtomicReference<String> inside = new AtomicReference<>();
        String id = run(null, h, inside);
        assertNotNull(id);
        assertEquals(id, inside.get(), "the id the handlers and log lines see is the one returned in the header");
        assertNull(CorrelationId.current(), "nothing leaks to the next request on the same thread");
        Map<String, String> h2 = new HashMap<>();
        assertNotEquals(id, run(null, h2, new AtomicReference<>()), "a new id per request");
    }

    @Test void aWellFormedIncomingIdIsKeptAndAMalformedOneIsReplaced() throws Exception {
        assertEquals("trace-abc_123.xyz", run("trace-abc_123.xyz", new HashMap<>(), new AtomicReference<>()));
        for (String bad : List.of("short", "has space in it 123", "line\nbreak123456", "x".repeat(65), "semi;colon;1234")) {
            String id = run(bad, new HashMap<>(), new AtomicReference<>());
            assertNotEquals(bad, id, "rejected: " + bad);
            assertTrue(id.matches("[0-9a-f\\-]{36}"), "replaced by a generated UUID");
        }
    }

    @Test void errorBodiesCarryTheRequestIdOnlyInsideARequest() throws Exception {
        ApiExceptionHandler handler = new ApiExceptionHandler();
        assertNull(handler.platform(new PlatformException.Invalid("bad")).getBody().get("requestId"), "outside a request there is no id");
        AtomicReference<Map<String, Object>> body = new AtomicReference<>();
        FilterChain chain = (rq, rs) -> body.set(handler.unexpected(new IllegalStateException("boom")).getBody());
        Map<String, String> h = new HashMap<>();
        new CorrelationIdFilter().doFilter(request(null), response(h), chain);
        assertEquals(h.get(CorrelationId.HEADER), body.get().get("requestId"));
        assertEquals(List.of("Unexpected server error."), body.get().get("errors"), "the message stays opaque");
    }
}
