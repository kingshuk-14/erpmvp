package org.slf4j;

import java.util.HashMap;
import java.util.Map;

/** Stand-in for slf4j's MDC: a thread-local map (the real one feeds the logging pattern). */
public final class MDC {
    private static final ThreadLocal<Map<String, String>> M = ThreadLocal.withInitial(HashMap::new);
    private MDC() {}
    public static void put(String k, String v) { M.get().put(k, v); }
    public static String get(String k) { return M.get().get(k); }
    public static void remove(String k) { M.get().remove(k); }
    public static void clear() { M.get().clear(); }
}
