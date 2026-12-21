package com.alphaxine.alphavyne.platform.records.internal;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.RecordRules;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.springframework.stereotype.Component;

/**
 * The configuration-driven {@link RecordRules}. Each rule is one line of a configuration list, {@code module.KIND|field|...}; an empty list (the default) means no rule.
 * See {@link RecordsConfigKeys} for the line formats. A malformed line is ignored and never blocks work (it is reported by {@link #problems()}).
 */
@Component
public class ConfiguredRecordRules implements RecordRules {
    private final ConfigApi config;
    private final RecordStores stores;

    public ConfiguredRecordRules(ConfigApi config, RecordStores stores) { this.config = config; this.stores = stores; }

    private static String key(String module, String kind) { return module + "." + kind; }

    /** Lines of one rule list that belong to the kind, split on '|' (first part is the kind). */
    private List<String[]> lines(String configKey, String module, String kind) {
        List<String[]> out = new ArrayList<>();
        String k = key(module, kind);
        for (String l : config.stringList(configKey, "*")) {
            String[] p = l.split("\\|", -1);
            if (p.length >= 2 && p[0].trim().equals(k)) out.add(p);
        }
        return out;
    }

    @Override
    public Set<String> maskedFields(String module, String kind, Principal by) {
        Set<String> out = new LinkedHashSet<>();
        for (String[] p : lines(RecordsConfigKeys.MASKED, module, kind)) {
            String perm = p.length > 2 ? p[2].trim() : "";
            if (by == null || perm.isEmpty() || !by.has(perm)) out.add(p[1].trim());
        }
        return out;
    }

    @Override
    public boolean rowVisible(String module, String kind, Doc d, Principal by) {
        if (by == null) return false;
        for (String[] p : lines(RecordsConfigKeys.OWN_ROWS, module, kind)) {
            String perm = p.length > 2 ? p[2].trim() : "";
            if (!perm.isEmpty() && by.has(perm)) continue;                  // may see all rows
            String f = p[1].trim();
            String v = f.equals("@createdBy") ? d.createdBy() : Data.str(d.data(), f);
            if (v == null || !v.equalsIgnoreCase(by.username())) return false;
        }
        return true;
    }

    @Override
    public List<String> validate(String module, String kind, Map<String, Object> data, Doc existing, Principal by) {
        List<String> errors = new ArrayList<>();
        for (String[] p : lines(RecordsConfigKeys.PATTERNS, module, kind)) {            // module.KIND|field|regex|message|whenField=value
            if (p.length < 3) continue;
            String v = Data.str(data, p[1].trim());
            if (v == null || v.isBlank()) continue;
            if (p.length > 4 && !p[4].isBlank()) {
                String[] w = p[4].split("=", 2);
                if (w.length == 2 && !w[1].trim().equalsIgnoreCase(String.valueOf(Data.str(data, w[0].trim())))) continue;
            }
            try {
                if (!Pattern.matches(p[2], v)) errors.add(p.length > 3 && !p[3].isBlank() ? p[3] : p[1].trim() + " has the wrong format.");
            } catch (PatternSyntaxException e) { /* a bad pattern never blocks work */ }
        }
        if (by != null) for (String[] p : lines(RecordsConfigKeys.SCOPE_FIELDS, module, kind)) {          // module.KIND|field|SCOPETYPE
            if (p.length < 3) continue;
            String v = Data.str(data, p[1].trim());
            if (v != null && !v.isBlank() && !by.canAccess(p[2].trim(), v)) errors.add("You have no access to " + p[2].trim().toLowerCase(Locale.ROOT).replace('_', ' ') + " " + v + " (field " + p[1].trim() + ").");
        }
        if ("block".equalsIgnoreCase(config.string(RecordsConfigKeys.DUPLICATE_MODE, "*"))) errors.addAll(duplicates(module, kind, data, existing));
        return errors;
    }

    private List<String> duplicates(String module, String kind, Map<String, Object> data, Doc existing) {
        List<String> out = new ArrayList<>();
        for (String[] p : lines(RecordsConfigKeys.DUPLICATES, module, kind)) {          // module.KIND|field1,field2
            String[] fields = p[1].split(",");
            String first = fields[0].trim();
            String v = Data.str(data, first);
            if (v == null || v.isBlank()) continue;
            for (Doc o : stores.of(module).list(RecordStore.Query.of(kind).data(first, v).limit(50))) {
                if (existing != null && o.number().equals(existing.number())) continue;
                if ("CANCELLED".equals(o.status()) || "REJECTED".equals(o.status())) continue;
                boolean same = true;
                for (int i = 1; i < fields.length; i++) same &= String.valueOf(Data.str(o.data(), fields[i].trim())).equalsIgnoreCase(String.valueOf(Data.str(data, fields[i].trim())));
                if (same) { out.add("Possible duplicate of " + o.number() + " (same " + String.join(" and ", fields).replace(",", "") + ")."); break; }
            }
        }
        return out;
    }

    @Override
    public String externalNumber(String module, String kind, Map<String, Object> data) {
        for (String[] p : lines(RecordsConfigKeys.EXTERNAL_NUMBERS, module, kind)) {
            String v = Data.str(data, p[1].trim());
            if (v != null && !v.isBlank()) return v.trim();
        }
        return null;
    }

    @Override
    public boolean moduleActive(String module, String companyCode) {
        return !config.stringList(RecordsConfigKeys.DISABLED_MODULES, companyCode == null ? "*" : companyCode).contains(module);
    }

    /** Lines that cannot be read (wrong number of parts), for the administrator. */
    public List<String> problems() {
        List<String> out = new ArrayList<>();
        for (String k : List.of(RecordsConfigKeys.MASKED, RecordsConfigKeys.OWN_ROWS, RecordsConfigKeys.PATTERNS, RecordsConfigKeys.SCOPE_FIELDS, RecordsConfigKeys.EXTERNAL_NUMBERS, RecordsConfigKeys.DUPLICATES))
            for (String l : config.stringList(k, "*")) { String[] p = l.split("\\|", -1); if (p.length < 2 || !p[0].contains(".")) out.add(k + ": " + l); }
        return out;
    }
}
