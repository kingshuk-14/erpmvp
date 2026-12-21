package com.alphaxine.alphavyne.platform.notify.internal;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** {{name}} and {{data.field}} substitution. An unknown placeholder becomes empty (a notification is not blocked by a missing value). Values are inserted as plain text; nothing is evaluated. */
public final class Placeholders {
    private static final Pattern P = Pattern.compile("\\{\\{\\s*([A-Za-z0-9_.]{1,60})\\s*}}");
    private Placeholders() {}

    public static String render(String text, Map<String, Object> vars) {
        if (text == null) return "";
        Map<String, String> flat = flatten(vars);
        Matcher m = P.matcher(text);
        StringBuilder sb = new StringBuilder();
        while (m.find()) m.appendReplacement(sb, Matcher.quoteReplacement(flat.getOrDefault(m.group(1), "")));
        m.appendTail(sb);
        return sb.toString();
    }

    public static Map<String, String> flatten(Map<String, Object> vars) {
        Map<String, String> out = new LinkedHashMap<>();
        if (vars != null) put(out, "", vars, 0);
        return out;
    }

    private static void put(Map<String, String> out, String prefix, Map<?, ?> m, int depth) {
        for (Map.Entry<?, ?> e : m.entrySet()) {
            String k = prefix + e.getKey();
            if (e.getValue() instanceof Map<?, ?> sub) { if (depth < 3) put(out, k + ".", sub, depth + 1); }
            else if (e.getValue() instanceof Iterable<?>) continue;   // lines and lists are not placeholders
            else if (e.getValue() != null) out.put(k, String.valueOf(e.getValue()));
        }
    }

    /** The placeholders a text uses (for the preview and the template check). */
    public static java.util.Set<String> used(String text) {
        java.util.Set<String> s = new java.util.TreeSet<>();
        if (text != null) { Matcher m = P.matcher(text); while (m.find()) s.add(m.group(1)); }
        return s;
    }
}
