package com.alphaxine.alphavyne.platform.config.api;

import java.util.regex.Pattern;

/** Declares a configuration key owned by a module: its type and meaning. Only declared keys can be set. */
public record ConfigKeySpec(String key, ValueType type, String description, Object defaultValue) {
    public static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+");

    public enum ValueType { STRING, NUMBER, BOOLEAN, STRING_LIST }

    public ConfigKeySpec {
        if (key == null || !KEY.matcher(key).matches()) throw new IllegalArgumentException("Bad config key: " + key);
    }
}
