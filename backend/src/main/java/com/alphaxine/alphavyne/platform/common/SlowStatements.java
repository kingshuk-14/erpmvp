package com.alphaxine.alphavyne.platform.common;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Where a slow database read is reported (PLATFORM-069). A static hand-off, not a bean reference, because the record stores sit under every module and must not depend on one
 * (a bean cycle with the operations log). The operations module registers itself at start-up; with none registered nothing happens.
 */
public final class SlowStatements {
    private static final AtomicReference<ErrorSink> SINK = new AtomicReference<>();

    private SlowStatements() {}

    public static void register(ErrorSink sink) { SINK.set(sink); }

    public static void report(String statement, long millis) {
        ErrorSink s = SINK.get();
        if (s == null) return;
        try { s.slow(statement, millis); } catch (RuntimeException ignored) { /* a log must not fail a read */ }
    }
}
