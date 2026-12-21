package com.alphaxine.alphavyne.crm.internal.service;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.records.api.CustomFieldPolicy;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * CRM-009: validates the {@code custom} values of any document type for which an administrator defined custom fields (Admin Console, Module configuration, Custom fields). With no field defined for a type
 * the policy does not serve it and the engine ignores the key. Unknown keys, wrong types, values outside the picklist and missing required fields are errors (fail closed).
 */
@Service
public class CustomFieldService implements CustomFieldPolicy {
    private final RecordStores stores;

    public CustomFieldService(RecordStores stores) { this.stores = stores; }

    private List<Doc> defs(String module, String kind) {
        return stores.of("crm").list(RecordStore.Query.of("ref." + CrmA1Types.CUSTOM_FIELD).status("ACTIVE").limit(500)).stream()
                .filter(d -> module.equalsIgnoreCase(Data.str(d.data(), "module")) && kind.equalsIgnoreCase(Data.str(d.data(), "docKind"))).toList();
    }

    @Override
    public boolean serves(String module, String kind) { return !defs(module, kind).isEmpty(); }

    @Override
    public Map<String, Object> clean(String module, String kind, Map<String, Object> raw, List<String> errors) {
        Map<String, Object> in = raw == null ? Map.of() : raw, out = new LinkedHashMap<>();
        List<Doc> defs = defs(module, kind);
        for (String k : in.keySet()) if (defs.stream().noneMatch(d -> k.equals(d.number()))) errors.add("Custom field '" + k + "' is not defined for " + kind + ".");
        for (Doc d : defs) {
            String code = d.number(), label = Data.str(d.data(), "name"), type = Data.str(d.data(), "fieldType");
            Object v = in.get(code);
            boolean blank = v == null || v.toString().isBlank();
            if (blank) { if (Data.bool(d.data(), "required")) errors.add(label + " is required."); continue; }
            String s = v.toString().trim();
            switch (type == null ? "TEXT" : type) {
                case "NUMBER" -> { try { out.put(code, Long.parseLong(s)); } catch (NumberFormatException e) { errors.add(label + " must be a whole number."); } }
                case "DATE" -> { try { LocalDate.parse(s); out.put(code, s); } catch (DateTimeParseException e) { errors.add(label + " must be a date (YYYY-MM-DD)."); } }
                case "BOOL" -> { if (s.equals("true") || s.equals("false")) out.put(code, Boolean.parseBoolean(s)); else errors.add(label + " must be true or false."); }
                case "PICKLIST" -> {
                    String pl = Data.str(d.data(), "picklist");
                    var list = pl == null ? java.util.Optional.<Doc>empty() : stores.of("crm").find("ref." + CrmA1Types.PICKLIST, pl);
                    List<String> values = list.map(p -> Arrays.stream(String.valueOf(Data.str(p.data(), "values")).split("\\R")).map(String::trim).filter(x -> !x.isEmpty()).toList()).orElse(List.of());
                    if (values.contains(s)) out.put(code, s); else errors.add(label + " must be one of the values of its picklist.");
                }
                default -> out.put(code, s);
            }
        }
        return out;
    }
}
