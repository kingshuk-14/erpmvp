package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * $expand of the query protocol (PLATFORM-110): for each named document-link field of the listed kind, the linked documents of the page, read through the engine as the caller (read permission,
 * organisation scope, row rules and masking all apply). A target the caller may not read is listed under "denied", never silently included. At most {@value #MAX_FIELDS} fields and {@value #MAX_TARGETS}
 * distinct targets per request. Only fields of type DOC (link to a document of the same module) can be expanded.
 */
public final class QueryExpand {
    public static final int MAX_FIELDS = 3, MAX_TARGETS = 200;

    private QueryExpand() {}

    public static Map<String, Object> expand(DocEngine engine, String module, String kind, List<Doc> page, String expand, Principal by) {
        List<String> names = new ArrayList<>();
        if (expand != null) for (String n : expand.split(",")) if (!n.isBlank()) names.add(n.trim());
        if (names.isEmpty()) return Map.of();
        if (names.size() > MAX_FIELDS) throw new PlatformException.Invalid("$expand takes at most " + MAX_FIELDS + " fields.");
        DocType type = engine.type(module, kind);
        Map<String, Object> out = new LinkedHashMap<>();
        int targets = 0;
        for (String name : names) {
            DocType.Field f = type.fields().stream().filter(x -> x.name().equals(name)).findFirst().orElseThrow(() -> new PlatformException.Invalid("$expand: " + kind + " has no field " + name + "."));
            if (f.type() != DocType.Type.DOC || f.ref() == null) throw new PlatformException.Invalid("$expand: " + name + " is not a link to another document.");
            Set<String> wanted = new LinkedHashSet<>();
            for (Doc d : page) { String v = Data.str(d.data(), name); if (v != null && !v.isBlank()) wanted.add(v); }
            Map<String, Object> found = new LinkedHashMap<>();
            List<String> denied = new ArrayList<>();
            for (String number : wanted) {
                if (++targets > MAX_TARGETS) throw new PlatformException.Invalid("$expand reaches more than " + MAX_TARGETS + " documents; use $top to ask for fewer rows.");
                try { Doc t = engine.get(module, f.ref(), number, by); found.put(number, Data.mapOf("number", t.number(), "status", t.status(), "data", t.data())); }
                catch (PlatformException e) { denied.add(number); }
            }
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("kind", f.ref());
            one.put("documents", found);
            if (!denied.isEmpty()) one.put("denied", denied);
            out.put(name, one);
        }
        return out;
    }
}
