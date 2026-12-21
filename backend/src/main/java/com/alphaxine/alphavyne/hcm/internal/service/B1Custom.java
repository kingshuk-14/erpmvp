package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.R_CUSTOM_FIELD;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Custom employee fields (HCM-023, A-1202): the company declares typed fields (reference kind CUSTOM_FIELD) with a read level; the employee keeps the values as KEY=value lines in {@code customData}.
 * Nothing ships: with no definitions, or with hcm.custom_fields.enabled off, no custom value can be stored. A value is validated against its definition (type, choices, format, required) and
 * shown only to the people its read level names.
 */
final class B1Custom {
    private B1Custom() {}

    static Doc validate(HcmCore core, Doc d) {
        String raw = Data.str(d.data(), "customData");
        boolean on = core.config().bool(HcmB1Config.CUSTOM_FIELDS, null);
        if (!on) {
            if (raw != null) throw new PlatformException.Invalid("Custom fields are not switched on (hcm.custom_fields.enabled).");
            return d;
        }
        List<String> errors = new ArrayList<>();
        Map<String, String> values = CountryData.parse(raw, errors);
        Map<String, Doc> defs = new LinkedHashMap<>();
        for (Doc r : core.refs(R_CUSTOM_FIELD)) defs.put(Data.str(r.data(), "key"), r);
        for (String k : values.keySet()) if (!defs.containsKey(k)) errors.add("'" + k + "' is not a defined custom field.");
        for (Doc r : defs.values()) {
            String k = Data.str(r.data(), "key"), label = Data.str(r.data(), "label"), v = values.get(k);
            if (v == null || v.isEmpty()) { if (Data.bool(r.data(), "required")) errors.add(label + " (" + k + ") is required."); continue; }
            if (v.length() > 500) { errors.add(label + " (" + k + ") is longer than 500 characters."); continue; }
            switch (String.valueOf(Data.str(r.data(), "fieldType"))) {
                case "NUMBER": try { new BigDecimal(v); } catch (NumberFormatException e) { errors.add(label + " (" + k + ") must be a number."); } break;
                case "DATE": try { LocalDate.parse(v); } catch (DateTimeParseException e) { errors.add(label + " (" + k + ") must be a date like 2026-11-30."); } break;
                case "YES_NO": if (!List.of("YES", "NO").contains(v.toUpperCase(java.util.Locale.ROOT))) errors.add(label + " (" + k + ") must be YES or NO."); break;
                case "CHOICE": if (!HcmCore.csv(Data.str(r.data(), "options")).contains(v)) errors.add(label + " (" + k + ") must be one of: " + Data.str(r.data(), "options") + "."); break;
                default:
                    String pat = Data.str(r.data(), "pattern");
                    if (pat != null) try { if (!Pattern.compile(pat).matcher(v).matches()) errors.add(label + " (" + k + ") does not match the required format."); } catch (PatternSyntaxException e) { errors.add("The format of custom field " + k + " is not a valid pattern; ask the administrator to correct it."); }
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (values.isEmpty() && !d.data().containsKey("customAttributes")) return d;
        return d.put("customAttributes", new LinkedHashMap<String, Object>(values));
    }

    /** The employee as a viewer who is not the person may see it: date of birth is for HR and the person only; each custom value follows its read level. */
    static Doc redact(HcmCore core, Doc d, Principal by, boolean manager) {
        boolean hr = core.isAll(by);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        boolean changed = false;
        if (!hr && m.remove("dateOfBirth") != null) changed = true;
        if (Data.str(d.data(), "customData") != null || d.data().containsKey("customAttributes")) {
            List<String> hide = new ArrayList<>();
            for (Doc r : core.refs(R_CUSTOM_FIELD)) {
                String level = Data.str(r.data(), "readLevel");
                if (!(hr || ("MANAGER_AND_HR".equals(level) && manager))) hide.add(Data.str(r.data(), "key"));
            }
            if (!hide.isEmpty()) {
                List<String> keep = new ArrayList<>();
                String raw = Data.str(d.data(), "customData");
                if (raw != null) for (String line : raw.split("\\R")) { int eq = line.indexOf('='); if (eq < 1 || !hide.contains(line.substring(0, eq).trim())) keep.add(line); }
                m.put("customData", String.join("\n", keep));
                if (m.get("customAttributes") instanceof Map<?, ?> a) { Map<Object, Object> c = new LinkedHashMap<>(a); hide.forEach(c::remove); m.put("customAttributes", c); }
                changed = true;
            }
        }
        return changed ? d.withData(m) : d;
    }
}
