package io.micrometer.core.instrument;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Stand-in for io.micrometer.core.instrument.Gauge (only the builder calls the application uses). */
public final class Gauge {
    private final String name;
    private final Map<String, String> tags;
    private final Supplier<Number> value;

    private Gauge(String name, Map<String, String> tags, Supplier<Number> value) { this.name = name; this.tags = tags; this.value = value; }

    public static Builder builder(String name, Supplier<Number> f) { return new Builder(name, f); }

    public double value() { Number n = value.get(); return n == null ? Double.NaN : n.doubleValue(); }

    public String name() { return name; }

    public Map<String, String> tags() { return tags; }

    public static final class Builder {
        private final String name;
        private final Supplier<Number> f;
        private final Map<String, String> tags = new LinkedHashMap<>();

        Builder(String name, Supplier<Number> f) { this.name = name; this.f = f; }

        public Builder description(String d) { return this; }

        public Builder tag(String k, String v) { tags.put(k, v); return this; }

        public Builder strongReference(boolean b) { return this; }

        public Gauge register(MeterRegistry r) {
            Gauge g = new Gauge(name, tags, f);
            r.gauges.put(name + tags, g);
            return g;
        }
    }
}
