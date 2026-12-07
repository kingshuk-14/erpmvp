package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.TaxApi;
import com.alphaxine.alphavyne.fi.api.TaxLines;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Jurisdiction-neutral tax engine skeleton. It knows nothing about any tax law: a tax code and its rules (rate in basis points, validity, company, component, account-determination key) are
 * reference data entered by the customer, empty by default. The calculation multiplies a base by the configured rates of the rules that are valid on the date and refuses when none is.
 * Which rate, place-of-supply or product mapping applies is statutory content that this product does not ship (approvals A-03, A-04, A-17, A-700).
 */
@Service
public class TaxService implements TaxApi {
    static final Pattern DETERMINATION_KEY = Pattern.compile("[A-Za-z0-9_.\\-]{1,20}");
    private final RecordStores stores;
    private final ConfigApi config;

    public TaxService(RecordStores stores, ConfigApi config) {
        this.stores = stores;
        this.config = config;
    }

    RecordStore store() { return stores.of("fi"); }

    @Override
    public boolean enabled(String companyCode) { return companyCode != null && config.bool(FiTax.CFG_ENGINE, companyCode); }

    RoundingMode rounding() {
        String s = config.string(FiTax.CFG_ROUNDING, null);
        String v = s == null || s.isBlank() ? "HALF_UP" : s.trim().toUpperCase(java.util.Locale.ROOT);
        return switch (v) {
            case "HALF_UP" -> RoundingMode.HALF_UP;
            case "HALF_EVEN" -> RoundingMode.HALF_EVEN;
            case "UP" -> RoundingMode.UP;
            case "DOWN" -> RoundingMode.DOWN;
            default -> throw new PlatformException.Invalid("Setting " + FiTax.CFG_ROUNDING + " must be HALF_UP, HALF_EVEN, UP or DOWN (it is '" + s + "').");
        };
    }

    private static String key(Doc rule) {
        String k = Data.str(rule.data(), "determinationKey");
        return k == null ? Data.str(rule.data(), "taxCode") : k;
    }

    private static LocalDate date(Doc rule, String field) {
        String s = Data.str(rule.data(), field);
        return s == null ? null : LocalDate.parse(s);
    }

    private static boolean valid(Doc rule, LocalDate on) {
        LocalDate from = date(rule, "validFrom"), to = date(rule, "validTo");
        return (from == null || !on.isBefore(from)) && (to == null || !on.isAfter(to));
    }

    private static boolean companyOk(Doc rule, String company) {
        String c = Data.str(rule.data(), "companyCode");
        return c == null || c.equals(company);
    }

    @Override
    public Calculation calculate(String companyCode, String taxCode, LocalDate date, long baseMinor, String direction) {
        if (taxCode == null || taxCode.isBlank()) throw new PlatformException.Invalid("A tax code is required.");
        if (date == null) throw new PlatformException.Invalid("A date is required to select the tax rules.");
        if (baseMinor < 0) throw new PlatformException.Invalid("The taxable base must not be negative.");
        String code = taxCode.trim().toUpperCase(java.util.Locale.ROOT);
        Doc tc = store().find("ref." + FiTax.TAX_CODE, code).orElseThrow(() -> new PlatformException.Invalid("Tax code " + code + " is not configured (Admin Console, Reference data, Tax codes). No tax code ships with the product."));
        if (!"ACTIVE".equals(tc.status())) throw new PlatformException.Invalid("Tax code " + code + " is inactive.");
        String dir = Data.str(tc.data(), "direction");
        if (direction != null && !FiTax.BOTH.equals(dir) && !direction.equals(dir)) {
            throw new PlatformException.Invalid("Tax code " + code + " is for " + dir + " tax and cannot be used here (" + direction + ").");
        }
        List<Doc> rules = new ArrayList<>(store().list(RecordStore.Query.of("ref." + FiTax.TAX_RULE).status("ACTIVE").data("taxCode", code).limit(1000)).stream()
                .filter(r -> companyOk(r, companyCode) && valid(r, date)).sorted(Comparator.comparing(Doc::number)).toList());
        if (rules.isEmpty()) {
            throw new PlatformException.Invalid("No tax rule is configured for tax code " + code + " on " + date + (companyCode == null ? "" : " for company " + companyCode)
                    + ". Rates are configuration data and none ships with the product: add a rule under Admin Console, Reference data, Tax rules (approvals A-03, A-04, A-17).");
        }
        Map<String, String> seen = new LinkedHashMap<>();
        for (Doc r : rules) {
            String k = Data.str(r.data(), "component") + "|" + String.valueOf(Data.str(r.data(), "jurisdiction"));
            String prev = seen.put(k, r.number());
            if (prev != null) throw new PlatformException.Invalid("Tax rules " + prev + " and " + r.number() + " both cover component " + Data.str(r.data(), "component") + " of tax code " + code + " on " + date + "; end one of them so exactly one applies.");
        }
        RoundingMode mode = rounding();
        List<Component> comps = new ArrayList<>();
        long total = 0;
        for (Doc r : rules) {
            long bp = Data.lng(r.data(), "rateBp");
            if (bp < 0) throw new PlatformException.Invalid("Tax rule " + r.number() + " has a negative rate.");
            String dk = key(r);
            if (!DETERMINATION_KEY.matcher(dk).matches()) throw new PlatformException.Invalid("Tax rule " + r.number() + ": the account-determination value '" + dk + "' must be 1-20 characters of letters, digits, _ . -.");
            long tax = BigDecimal.valueOf(baseMinor).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000), 0, mode).longValueExact();
            comps.add(new Component(r.number(), Data.str(r.data(), "component"), Data.str(r.data(), "jurisdiction"), bp, tax, dk));
            total += tax;
        }
        return new Calculation(code, baseMinor, total, comps);
    }

    @Override
    public long applyToLines(String companyCode, LocalDate date, String direction, List<Map<String, Object>> lines, String baseKey) {
        List<String> errors = new ArrayList<>();
        long total = 0;
        boolean on = enabled(companyCode);
        int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            String code = Data.str(l, "taxCode");
            if (code == null) { l.remove(TaxLines.COMPONENTS); continue; }
            if (!on) { errors.add("Line " + n + ": tax code " + code + " was given but the tax engine is switched off for company " + companyCode + " (setting " + FiTax.CFG_ENGINE + "); clear the tax code and type the tax amount, or switch the engine on."); continue; }
            try {
                Calculation c = calculate(companyCode, code, date, Data.lng(l, baseKey), direction);
                List<Object> comps = new ArrayList<>();
                for (Component x : c.components()) comps.add(Data.mapOf("rule", x.rule(), "component", x.component(), "jurisdiction", x.jurisdiction() == null ? "" : x.jurisdiction(), "rateBp", x.rateBp(), "taxMinor", x.taxMinor(), "determinationKey", x.determinationKey()));
                l.put("taxCode", c.taxCode());
                l.put("taxAmount", c.taxMinor());
                l.put(TaxLines.COMPONENTS, comps);
                total += c.taxMinor();
            } catch (PlatformException.Invalid e) {
                for (String m : e.errors()) errors.add("Line " + n + ": " + m);
            }
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return total;
    }

    // ---- configuration diagnostics -----------------------------------------------------------------------------------------------

    public record Finding(String severity, String subject, String message) {}

    /** Reads the configured tax codes and rules and lists what would make a calculation refuse or be ambiguous. Writes nothing. */
    public List<Finding> check() {
        List<Finding> out = new ArrayList<>();
        List<Doc> codes = store().list(RecordStore.Query.of("ref." + FiTax.TAX_CODE).limit(10_000));
        List<Doc> rules = store().list(RecordStore.Query.of("ref." + FiTax.TAX_RULE).limit(10_000)).stream().sorted(Comparator.comparing(Doc::number)).toList();
        if (codes.isEmpty() && rules.isEmpty()) out.add(new Finding("INFO", "-", "No tax codes or tax rules are configured. The product ships none (approvals A-03, A-04, A-17); documents carry typed tax amounts until you configure and enable the engine."));
        for (Doc c : codes) {
            if ("ACTIVE".equals(c.status()) && rules.stream().noneMatch(r -> "ACTIVE".equals(r.status()) && c.number().equals(Data.str(r.data(), "taxCode")))) {
                out.add(new Finding("WARNING", c.number(), "Tax code " + c.number() + " has no active rule: any document that uses it will be refused."));
            }
        }
        for (Doc r : rules) {
            Doc tc = codes.stream().filter(c -> c.number().equals(Data.str(r.data(), "taxCode"))).findFirst().orElse(null);
            if (tc == null || !"ACTIVE".equals(tc.status())) out.add(new Finding("ERROR", r.number(), "Tax rule " + r.number() + " belongs to tax code " + Data.str(r.data(), "taxCode") + ", which is missing or inactive."));
            LocalDate from = date(r, "validFrom"), to = date(r, "validTo");
            if (from != null && to != null && to.isBefore(from)) out.add(new Finding("ERROR", r.number(), "Tax rule " + r.number() + " ends before it starts."));
            if (Data.lng(r.data(), "rateBp") < 0) out.add(new Finding("ERROR", r.number(), "Tax rule " + r.number() + " has a negative rate."));
            if (!DETERMINATION_KEY.matcher(key(r)).matches()) out.add(new Finding("ERROR", r.number(), "Tax rule " + r.number() + ": the account-determination value '" + key(r) + "' is not a valid Tax code dimension (1-20 characters of letters, digits, _ . -)."));
        }
        for (int i = 0; i < rules.size(); i++) {
            for (int j = i + 1; j < rules.size(); j++) {
                Doc a = rules.get(i), b = rules.get(j);
                if (!"ACTIVE".equals(a.status()) || !"ACTIVE".equals(b.status())) continue;
                if (!java.util.Objects.equals(Data.str(a.data(), "taxCode"), Data.str(b.data(), "taxCode"))) continue;
                if (!java.util.Objects.equals(Data.str(a.data(), "component"), Data.str(b.data(), "component")) || !java.util.Objects.equals(Data.str(a.data(), "jurisdiction"), Data.str(b.data(), "jurisdiction"))) continue;
                String ca = Data.str(a.data(), "companyCode"), cb = Data.str(b.data(), "companyCode");
                if (ca != null && cb != null && !ca.equals(cb)) continue;
                LocalDate af = date(a, "validFrom"), at = date(a, "validTo"), bf = date(b, "validFrom"), bt = date(b, "validTo");
                boolean overlap = (at == null || bf == null || !bf.isAfter(at)) && (bt == null || af == null || !af.isAfter(bt));
                if (overlap) out.add(new Finding("ERROR", a.number() + "/" + b.number(), "Tax rules " + a.number() + " and " + b.number() + " overlap for the same tax code, component and jurisdiction: a calculation in the overlap is refused."));
            }
        }
        return out;
    }

    /** What the tax screens show first. */
    public Map<String, Object> status(String company, List<String> providers) {
        List<Doc> codes = store().list(RecordStore.Query.of("ref." + FiTax.TAX_CODE).limit(10_000)), rules = store().list(RecordStore.Query.of("ref." + FiTax.TAX_RULE).limit(10_000));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("company", company);
        m.put("engineEnabled", enabled(company));
        m.put("taxCodes", codes.size());
        m.put("taxRules", rules.size());
        m.put("rounding", config.string(FiTax.CFG_ROUNDING, null));
        m.put("transmissionEnabled", config.bool(FiTax.CFG_TRANSMISSION, null));
        m.put("providers", providers);
        m.put("note", "Structure only. No rate, slab, code list or statutory format ships; every value is entered by you and signed off by your tax reviewer (approvals A-03, A-04, A-17, A-700).");
        return m;
    }
}
