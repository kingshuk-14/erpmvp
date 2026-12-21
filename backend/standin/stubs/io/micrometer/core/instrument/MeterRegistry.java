package io.micrometer.core.instrument;

/** Stand-in for Micrometer's registry (harness only). Records gauge names so tests can check what was registered. */
public abstract class MeterRegistry {
    public final java.util.Map<String, Gauge> gauges = new java.util.LinkedHashMap<>();
}
