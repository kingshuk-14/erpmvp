package org.slf4j;

public final class LoggerFactory {
    public static boolean quiet = true;
    public static Logger getLogger(Class<?> c) {
        return new Logger() {
            void p(String l, String m, Object[] a) { if (!quiet) System.err.println(l + " " + c.getSimpleName() + ": " + m + (a.length > 0 ? " " + java.util.Arrays.toString(a) : "")); }
            public void info(String m, Object... a) { p("INFO", m, a); }
            public void warn(String m, Object... a) { p("WARN", m, a); }
            public void error(String m, Object... a) { p("ERROR", m, a); }
            public void debug(String m, Object... a) { }
        };
    }
}
