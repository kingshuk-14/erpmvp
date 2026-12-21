package com.alphaxine.alphavyne.platform.testsupport;

import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Test configuration: a map; lists are lists, comma separated strings are split. Absent keys are false, 0, "" and []. */
public final class MapConfig implements ConfigApi {
    public final Map<String, Object> values = new LinkedHashMap<>();
    public MapConfig put(String k, Object v) { values.put(k, v); return this; }
    @Override public Optional<Object> value(String key, String scope) { return Optional.ofNullable(values.get(key)); }
    @Override public String string(String key, String scope) { return value(key, scope).map(String::valueOf).orElse(""); }
    @Override public long number(String key, String scope) { return value(key, scope).map(v -> ((Number) v).longValue()).orElse(0L); }
    @Override public boolean bool(String key, String scope) { return value(key, scope).map(Boolean.TRUE::equals).orElse(false); }
    @SuppressWarnings("unchecked")
    @Override public List<String> stringList(String key, String scope) {
        Object v = values.get(key);
        if (v instanceof List<?> l) return (List<String>) l;
        if (v instanceof String s && !s.isBlank()) return List.of(s.split("\\s*,\\s*"));
        return List.of();
    }
}
