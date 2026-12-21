package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Country-specific employee data (HCM-001): the organisation defines, per country of work, which extra fields an employee record carries (reference kind COUNTRY_FIELD:
 * key, label, required, format, confidential). The employee keeps them as KEY=value lines in {@code countryData}. NOTHING is built in: no national identifier, tax or
 * social-security field of any country ships with AlphaVyne (statutory personal data needs sign-off, A-23).
 */
final class CountryData {
    private CountryData() {}

    static final Pattern KEY = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,39}");

    static Map<String, String> parse(String text, List<String> errors) {
        Map<String, String> out = new LinkedHashMap<>();
        if (text == null) return out;
        int n = 0;
        for (String line : text.split("\\R")) {
            n++;
            if (line.isBlank()) continue;
            int eq = line.indexOf('=');
            if (eq < 1) { errors.add("Country data line " + n + " must look like KEY=value."); continue; }
            String k = line.substring(0, eq).trim(), v = line.substring(eq + 1).trim();
            if (!KEY.matcher(k).matches()) errors.add("Country data line " + n + ": '" + k + "' is not a valid key (letters, digits, underscore).");
            else if (out.put(k, v) != null) errors.add("Country data key " + k + " appears twice.");
        }
        return out;
    }

    private static List<Doc> definitions(HcmCore core, String country) {
        List<Doc> out = new ArrayList<>();
        for (Doc r : core.refs(HcmDocTypes.R_COUNTRY_FIELD)) if (country != null && country.equalsIgnoreCase(Data.str(r.data(), "country"))) out.add(r);
        return out;
    }

    /** Problems found in the employee's stored country data against the current rules of the country (HCM-011): the same checks as validate(), returned instead of thrown. */
    static List<String> problems(HcmCore core, Doc d) {
        try { validate(core, d); return List.of(); } catch (PlatformException.Invalid e) { return e.errors(); }
    }

    /** Checks the employee's country data against the definitions of the country of work and stores the parsed values as {@code countryAttributes}. */
    static Doc validate(HcmCore core, Doc d) {
        List<String> errors = new ArrayList<>();
        Map<String, String> values = parse(Data.str(d.data(), "countryData"), errors);
        String country = Data.str(d.data(), "workCountry");
        List<Doc> defs = definitions(core, country);
        if (!values.isEmpty() && country == null) errors.add("Give the country of work before entering country-specific data.");
        Map<String, Doc> byKey = new LinkedHashMap<>();
        for (Doc r : defs) byKey.put(Data.str(r.data(), "key"), r);
        for (String k : values.keySet()) if (!byKey.containsKey(k)) errors.add("'" + k + "' is not a data field defined for country " + country + ".");
        for (Doc r : defs) {
            String k = Data.str(r.data(), "key"), v = values.get(k), label = Data.str(r.data(), "label");
            if (v == null || v.isEmpty()) { if (Data.bool(r.data(), "required")) errors.add(label + " (" + k + ") is required for country " + country + "."); continue; }
            long max = r.data().get("maxLength") == null ? 100 : Data.lng(r.data(), "maxLength");
            if (v.length() > max) errors.add(label + " (" + k + ") is longer than " + max + " characters.");
            long min = r.data().get("minLength") == null ? 0 : Data.lng(r.data(), "minLength");
            if (v.length() < min) errors.add(label + " (" + k + ") is shorter than " + min + " characters.");
            String allowed = Data.str(r.data(), "allowedValues");
            if (allowed != null && !allowed.isBlank() && java.util.Arrays.stream(allowed.split(",")).map(String::trim).noneMatch(v::equals)) errors.add(label + " (" + k + ") must be one of: " + allowed.trim() + ".");
            String pat = Data.str(r.data(), "pattern");
            if (pat != null) {
                try { if (!Pattern.compile(pat).matcher(v).matches()) errors.add(label + " (" + k + ") does not match the required format."); }
                catch (PatternSyntaxException e) { errors.add("The format of data field " + k + " for " + country + " is not a valid pattern; ask the administrator to correct it."); }
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (values.isEmpty() && !d.data().containsKey("countryAttributes")) return d;
        return d.put("countryAttributes", new LinkedHashMap<String, Object>(values));
    }

    /** The employee as a viewer who is neither HR nor the person may see it: confidential country fields are removed. */
    static Doc redact(HcmCore core, Doc d) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (Data.str(d.data(), "countryData") == null && !d.data().containsKey("countryAttributes")) return d;
        List<String> hide = new ArrayList<>();
        for (Doc r : definitions(core, Data.str(d.data(), "workCountry"))) if (Data.bool(r.data(), "confidential")) hide.add(Data.str(r.data(), "key"));
        if (hide.isEmpty()) return d;
        List<String> keep = new ArrayList<>();
        if (Data.str(d.data(), "countryData") != null) for (String line : Data.str(d.data(), "countryData").split("\\R")) { int eq = line.indexOf('='); if (eq < 1 || !hide.contains(line.substring(0, eq).trim())) keep.add(line); }
        m.put("countryData", String.join("\n", keep));
        if (m.get("countryAttributes") instanceof Map<?, ?> a) { Map<Object, Object> c = new LinkedHashMap<>(a); hide.forEach(c::remove); m.put("countryAttributes", c); }
        return d.withData(m);
    }
}
