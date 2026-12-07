package com.alphaxine.alphavyne.platform.storage.api;

import java.util.regex.Pattern;

/** Key rules shared by every backend: a relative path of safe segments (no "..", no empty segments, no leading slash), at most 512 characters. */
public final class ObjectKeys {
    private ObjectKeys() {}

    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._=-]*(/[A-Za-z0-9][A-Za-z0-9._=-]*)*");

    public static String check(String key) {
        if (key == null || key.length() > 512 || !KEY.matcher(key).matches() || key.contains("..")) throw new IllegalArgumentException("Invalid object key");
        return key;
    }

    /** Prefix: like a key but may be empty or end with '/'. */
    public static String checkPrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return "";
        String p = prefix.endsWith("/") ? prefix.substring(0, prefix.length() - 1) : prefix;
        if (p.isEmpty()) return "";
        check(p);
        return prefix;
    }
}
