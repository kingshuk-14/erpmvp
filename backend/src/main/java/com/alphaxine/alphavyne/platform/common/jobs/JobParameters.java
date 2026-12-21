package com.alphaxine.alphavyne.platform.common.jobs;

import java.util.Map;

/**
 * The parameters of the job run that is executing on this thread (PLATFORM-062/105): set while an administrator runs a job with a saved variant, empty otherwise
 * (timer runs and plain run-now keep the job's own defaults). A job reads a value with {@link #get(String, String)} and falls back to its default.
 */
public final class JobParameters {
    private static final ThreadLocal<Map<String, String>> CURRENT = new ThreadLocal<>();

    private JobParameters() {}

    public static String get(String key, String fallback) { Map<String, String> m = CURRENT.get(); return m == null || !m.containsKey(key) ? fallback : m.get(key); }

    /** A whole-number parameter between min and max; the fallback when it is absent, and an IllegalArgumentException when it is not a number in range (a variant with a bad value must fail, not run with something else). */
    public static int bounded(String key, int fallback, int min, int max) {
        String v = get(key, null);
        if (v == null || v.isBlank()) return fallback;
        try {
            int n = Integer.parseInt(v.trim());
            if (n < min || n > max) throw new NumberFormatException();
            return n;
        } catch (NumberFormatException e) { throw new IllegalArgumentException("Job parameter " + key + " must be a whole number from " + min + " to " + max + "."); }
    }

    public static Map<String, String> all() { Map<String, String> m = CURRENT.get(); return m == null ? Map.of() : m; }

    public static void set(Map<String, String> values) { CURRENT.set(Map.copyOf(values)); }

    public static void clear() { CURRENT.remove(); }
}
