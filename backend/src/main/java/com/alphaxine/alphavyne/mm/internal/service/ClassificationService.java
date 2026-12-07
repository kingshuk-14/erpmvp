package com.alphaxine.alphavyne.mm.internal.service;

import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmMaterialsConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Material classification (MM-001): a material is placed in one class per scheme and carries the characteristics its class (and the classes above it) define. Classes and characteristics
 * are configuration (reference data), so any scheme (raw material, component, MRO, service, or an external scheme) is set up without code. Values are validated against the data type,
 * the allowed list and the required flag; materials are found by characteristic with comparison operators, including everything in subclasses.
 */
@Service
public class ClassificationService {
    private static final String CLS = "ref." + MmMaterialsDocTypes.MATCLASS, CHR = "ref." + MmMaterialsDocTypes.MATCHAR;
    private final RecordStores stores;
    private final ConfigApi config;

    public ClassificationService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("mm"); }

    private Doc cls(String code) {
        return store().find(CLS, code).filter(c -> !"INACTIVE".equals(c.status())).orElseThrow(() -> new PlatformException.Invalid("Class " + code + " does not exist or is switched off."));
    }

    /** The class and its ancestors, nearest first; refuses a loop in the parent chain. */
    List<Doc> chain(String code) {
        List<Doc> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        String cur = code;
        while (cur != null) {
            if (!seen.add(cur)) throw new PlatformException.Invalid("The class hierarchy of " + code + " loops at " + cur + ".");
            Doc c = cls(cur);
            out.add(c);
            cur = Data.str(c.data(), "parent");
        }
        return out;
    }

    /** Characteristics that apply to a class: its own and those of the classes above it, active ones only. */
    public List<Map<String, Object>> characteristics(String classCode) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc c : chain(classCode)) {
            for (Doc ch : store().list(RecordStore.Query.of(CHR).data("class", c.number()).limit(1000))) {
                if ("INACTIVE".equals(ch.status())) continue;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("code", ch.number()); m.put("name", Data.str(ch.data(), "name")); m.put("dataType", Data.str(ch.data(), "dataType")); m.put("unit", Data.str(ch.data(), "unit"));
                m.put("allowedValues", allowed(ch)); m.put("required", Data.bool(ch.data(), "required")); m.put("definedIn", c.number());
                out.add(m);
            }
        }
        out.sort(java.util.Comparator.comparing(m -> String.valueOf(m.get("code"))));
        return out;
    }

    private static List<String> allowed(Doc ch) {
        String a = Data.str(ch.data(), "allowedValues");
        return a == null ? List.of() : Arrays.stream(a.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    /** Validates and normalises a classification before it is saved (DocEngine hook). */
    public Doc beforeSave(Doc d) {
        String material = Data.str(d.data(), "material"), code = Data.str(d.data(), "class");
        List<Doc> chain = chain(code);
        Doc c = chain.get(0);
        for (Doc other : store().list(RecordStore.Query.of(MmMaterialsDocTypes.MATCLASSIFY).data("material", material).limit(1000))) {
            if (other.number().equals(d.number())) continue;
            if (code.equals(Data.str(other.data(), "class"))) throw new PlatformException.Conflict("Material " + material + " is already classified in " + code + " (" + other.number() + ").");
            Doc oc = store().find(CLS, Data.str(other.data(), "class")).orElse(null);
            if (oc != null && Data.str(oc.data(), "scheme").equals(Data.str(c.data(), "scheme"))) throw new PlatformException.Conflict("Material " + material + " already has a class in scheme " + Data.str(c.data(), "scheme") + " (" + other.number() + "); a scheme gives a material one class.");
        }
        Map<String, Map<String, Object>> defs = new LinkedHashMap<>();
        for (Map<String, Object> ch : characteristics(code)) defs.put(String.valueOf(ch.get("code")), ch);
        List<String> errors = new ArrayList<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        Set<String> given = new HashSet<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            String ch = Data.str(l, "characteristic") == null ? "" : Data.str(l, "characteristic").toUpperCase(Locale.ROOT);
            Map<String, Object> def = defs.get(ch);
            if (def == null) { errors.add("Characteristic " + ch + " does not belong to class " + code + " or the classes above it."); continue; }
            if (!given.add(ch)) { errors.add("Characteristic " + ch + " is listed twice."); continue; }
            String v = Data.str(l, "value").trim();
            String type = String.valueOf(def.get("dataType"));
            @SuppressWarnings("unchecked") List<String> list = (List<String>) def.get("allowedValues");
            if ("NUMBER".equals(type)) {
                try { v = new BigDecimal(v).stripTrailingZeros().toPlainString(); } catch (NumberFormatException e) { errors.add(def.get("name") + ": '" + v + "' is not a number."); continue; }
            } else if ("LIST".equals(type) && list.stream().noneMatch(a -> a.equalsIgnoreCase(Data.str(l, "value").trim()))) {
                errors.add(def.get("name") + ": '" + v + "' is not one of " + list + "."); continue;
            } else if ("LIST".equals(type)) {
                final String vv = v;
                v = list.stream().filter(a -> a.equalsIgnoreCase(vv)).findFirst().orElse(v);
            }
            Map<String, Object> n = new LinkedHashMap<>(l);
            n.put("characteristic", ch); n.put("value", v); n.put("dataType", type); n.put("unit", def.get("unit"));
            lines.add(n);
        }
        for (var e : defs.entrySet()) if (Boolean.TRUE.equals(e.getValue().get("required")) && !given.contains(e.getKey())) errors.add("Characteristic " + e.getKey() + " (" + e.getValue().get("name") + ") is required for class " + code + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("scheme", Data.str(c.data(), "scheme")); m.put("className", Data.str(c.data(), "name")); m.put("kindOfItem", Data.str(c.data(), "kindOfItem"));
        return d.withData(m);
    }

    public record Search(String scheme, String classCode, String characteristic, String op, String value, String text) {}

    /** Materials by class (with subclasses) and by one characteristic condition. Operators: EQ, NE, GT, GE, LT, LE (numbers compare as numbers), CONTAINS, IN (comma-separated values). */
    public List<Map<String, Object>> search(Search q) {
        long limit = Math.max(1, config.number(MmMaterialsConfigKeys.CLASS_SEARCH_LIMIT, null));
        String op = q.op() == null || q.op().isBlank() ? "EQ" : q.op().toUpperCase(Locale.ROOT);
        if (!List.of("EQ", "NE", "GT", "GE", "LT", "LE", "CONTAINS", "IN").contains(op)) throw new PlatformException.Invalid("Operator must be EQ, NE, GT, GE, LT, LE, CONTAINS or IN.");
        String ch = q.characteristic() == null || q.characteristic().isBlank() ? null : q.characteristic().trim().toUpperCase(Locale.ROOT);
        if (ch != null && (q.value() == null || q.value().isBlank())) throw new PlatformException.Invalid("Give the value to compare " + ch + " with.");
        String type = null;
        if (ch != null) type = store().find(CHR, ch).map(c -> Data.str(c.data(), "dataType")).orElseThrow(() -> new PlatformException.Invalid("Characteristic " + ch + " is not defined."));
        BigDecimal num = null;
        if ("NUMBER".equals(type) && !op.equals("CONTAINS") && !op.equals("IN")) {
            try { num = new BigDecimal(q.value().trim()); } catch (NumberFormatException e) { throw new PlatformException.Invalid(ch + " is a number; '" + q.value() + "' is not."); }
        }
        Map<String, String> parent = new LinkedHashMap<>();
        for (Doc c : store().list(RecordStore.Query.of(CLS).limit(100000))) parent.put(c.number(), Data.str(c.data(), "parent"));
        List<String> in = q.value() == null ? List.of() : Arrays.stream(q.value().split(",")).map(s -> s.trim().toLowerCase(Locale.ROOT)).toList();
        List<Map<String, Object>> out = new ArrayList<>();
        List<Doc> docs = new ArrayList<>(store().list(RecordStore.Query.of(MmMaterialsDocTypes.MATCLASSIFY).limit(100000)));
        docs.sort(java.util.Comparator.comparing(Doc::number));
        for (Doc d : docs) {
            String code = Data.str(d.data(), "class");
            if (q.scheme() != null && !q.scheme().isBlank() && !q.scheme().equals(Data.str(d.data(), "scheme"))) continue;
            if (q.classCode() != null && !q.classCode().isBlank() && !under(parent, code, q.classCode().trim().toUpperCase(Locale.ROOT))) continue;
            Map<String, String> values = new LinkedHashMap<>();
            for (Map<String, Object> l : Data.lines(d.data())) values.put(Data.str(l, "characteristic"), Data.str(l, "value"));
            if (q.text() != null && !q.text().isBlank()) {
                String t = q.text().trim().toLowerCase(Locale.ROOT);
                if (!(String.valueOf(d.data().get("material")).toLowerCase(Locale.ROOT).contains(t) || String.valueOf(d.data().get("className")).toLowerCase(Locale.ROOT).contains(t) || values.values().stream().anyMatch(v -> v.toLowerCase(Locale.ROOT).contains(t)))) continue;
            }
            if (ch != null) {
                String v = values.get(ch);
                if (v == null || !matches(type, op, v, q.value().trim(), num, in)) continue;
            }
            out.add(Data.mapOf("material", Data.str(d.data(), "material"), "classification", d.number(), "class", code, "className", Data.str(d.data(), "className"), "scheme", Data.str(d.data(), "scheme"), "kindOfItem", Data.str(d.data(), "kindOfItem"), "values", values));
            if (out.size() >= limit) break;
        }
        return out;
    }

    private static boolean under(Map<String, String> parent, String code, String ancestor) {
        Set<String> seen = new HashSet<>();
        for (String c = code; c != null && seen.add(c); c = parent.get(c)) if (c.equals(ancestor)) return true;
        return false;
    }

    private static boolean matches(String type, String op, String v, String want, BigDecimal num, List<String> in) {
        switch (op) {
            case "CONTAINS": return v.toLowerCase(Locale.ROOT).contains(want.toLowerCase(Locale.ROOT));
            case "IN": return in.contains(v.toLowerCase(Locale.ROOT));
            default:
        }
        if (num != null) {
            int c = new BigDecimal(v).compareTo(num);
            return switch (op) { case "EQ" -> c == 0; case "NE" -> c != 0; case "GT" -> c > 0; case "GE" -> c >= 0; case "LT" -> c < 0; default -> c <= 0; };
        }
        int c = v.compareToIgnoreCase(want);
        return switch (op) { case "EQ" -> c == 0; case "NE" -> c != 0; case "GT" -> c > 0; case "GE" -> c >= 0; case "LT" -> c < 0; default -> c <= 0; };
    }
}
