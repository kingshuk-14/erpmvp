package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * FI-146: the master data change request. A request names one record of a sensitive reference kind and the new values; a SECOND person applies it. Applying changes the record through the reference service with the
 * source CHANGE_REQUEST:&lt;number&gt;, which is what lets the change through when fi.masterdata.change_control is on (and what the audit trail shows). The person who raised the request cannot apply it
 * (four eyes), and the approver needs the update permission of the kind as well: the change is made as the approver, with every check of the Admin Console.
 */
@Component
public class MasterChangeHook implements DocHook {
    private final ReferenceApi refs;

    public MasterChangeHook(@Lazy ReferenceApi refs) { this.refs = refs; }

    @Override public String module() { return "fi"; }

    @Override public String kind() { return FiA1.MASTER_CHANGE; }

    /** The module that owns the kind: Controlling for the cost rates (CO-075), Finance for everything else. */
    private static String module(String kind) { return FiW1.CO_COST_RATE.equals(kind) ? "co" : "fi"; }

    /** field=value lines to typed values by the kind's field types. */
    private Map<String, Object> parse(RefKind def, String text, List<String> errors) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            if (line.isBlank()) continue;
            int i = line.indexOf('=');
            if (i <= 0) { errors.add("The line '" + line.trim() + "' is not field=value."); continue; }
            String name = line.substring(0, i).trim(), v = line.substring(i + 1).trim();
            DocType.Field f = def.fields().stream().filter(x -> x.name().equals(name)).findFirst().orElse(null);
            if (f == null) { errors.add("The kind " + def.kind() + " has no field " + name + "."); continue; }
            if (v.isEmpty()) { out.put(name, null); continue; }
            switch (f.type()) {
                case NUMBER, MONEY -> { try { out.put(name, new BigDecimal(v).longValueExact()); } catch (RuntimeException e) { errors.add(name + " must be a whole number."); } }
                case BOOL -> { if (v.equalsIgnoreCase("true") || v.equalsIgnoreCase("false")) out.put(name, Boolean.parseBoolean(v.toLowerCase(java.util.Locale.ROOT))); else errors.add(name + " must be true or false."); }
                default -> out.put(name, v);
            }
        }
        return out;
    }

    private Map<String, Object> merged(RefKind def, Doc current, Map<String, Object> change) {
        Map<String, Object> m = new LinkedHashMap<>(current == null ? Map.of() : current.data());
        change.forEach((k, v) -> { if (v == null) m.remove(k); else m.put(k, v); });
        return m;
    }

    private Boolean active(Doc d) {
        String a = Data.str(d.data(), "active");
        if (a == null) return null;
        if (!a.equalsIgnoreCase("true") && !a.equalsIgnoreCase("false")) throw new PlatformException.Invalid("Active must be true or false.");
        return Boolean.parseBoolean(a.toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public Doc beforeSave(Doc d, Principal by, boolean creating) {
        String kind = Data.str(d.data(), "kind"), code = Data.str(d.data(), "code").trim().toUpperCase();
        RefKind def = refs.kind(module(kind), kind);
        List<String> errors = new ArrayList<>();
        Map<String, Object> change = parse(def, Data.str(d.data(), "fieldsText"), errors);
        if (change.isEmpty() && active(d) == null) errors.add("Nothing to change: give at least one field or the active flag.");
        if (Data.str(d.data(), "reason").isBlank()) errors.add("The reason is required.");
        if (errors.isEmpty()) {
            Doc cur = refs.find(module(kind), kind, code).orElse(null);
            Map<String, Object> f = merged(def, cur, change);
            Boolean act = active(d);
            errors.addAll(refs.check(module(kind), kind, code, f, cur == null, by, "CHANGE_REQUEST:" + (d.number() == null ? "DRAFT" : d.number())));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("code", code);
    }

    @Override
    public Doc onTransition(Doc d, String action, Map<String, Object> params, Principal by) {
        if (!"apply".equals(action)) return d;
        if (by.username().equals(d.createdBy())) throw new PlatformException.Forbidden("The person who raised a master data change request cannot apply it: a second person must (four eyes).");
        String kind = Data.str(d.data(), "kind"), code = Data.str(d.data(), "code");
        RefKind def = refs.kind(module(kind), kind);
        List<String> errors = new ArrayList<>();
        Map<String, Object> change = parse(def, Data.str(d.data(), "fieldsText"), errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc cur = refs.find(module(kind), kind, code).orElse(null);
        Map<String, Object> f = merged(def, cur, change);
        String source = "CHANGE_REQUEST:" + d.number();
        Boolean act = active(d);
        Doc result = cur == null ? refs.create(module(kind), kind, code, f, act == null || act, by, source) : refs.update(module(kind), kind, code, f, act, by, source);
        return d.put("appliedBy", by.username()).put("appliedTo", result.number());
    }
}
