package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.FiGst;
import com.alphaxine.alphavyne.fi.api.FiTax;
import com.alphaxine.alphavyne.fi.api.GstApi;
import com.alphaxine.alphavyne.fi.api.TaxLines;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * GST determination (A-1303). Knows no rate, code, state or rule: every decision reads loaded reference records (GST_* kinds, TAX_CODE, TAX_RULE) valid on the document date and REFUSES
 * when something is missing or ambiguous. Off by default (tax.gst.enabled) and refused until the rules are signed (tax.rules_signed, _by, _on).
 */
@Service
public class GstService implements GstApi {
    private final RecordStores stores;
    private final ConfigApi config;
    private final TaxService tax;
    private final Clock clock;

    public GstService(RecordStores stores, ConfigApi config, TaxService tax, Clock clock) {
        this.stores = stores;
        this.config = config;
        this.tax = tax;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("fi"); }

    @Override
    public boolean enabled(String companyCode) { return companyCode != null && config.bool(FiGst.CFG_ENABLED, companyCode); }

    /** The sign-off state, for status screens and the fail-closed check. */
    public record Signoff(boolean signed, String by, String on, String problem) {}

    public Signoff signoff(String company) {
        boolean flag = config.bool(FiGst.CFG_SIGNED, company);
        String by = config.string(FiGst.CFG_SIGNED_BY, company), on = config.string(FiGst.CFG_SIGNED_ON, company);
        by = by == null ? "" : by.trim();
        on = on == null ? "" : on.trim();
        String problem = null;
        if (!flag) problem = FiGst.CFG_SIGNED + " is not set";
        else if (by.isEmpty()) problem = FiGst.CFG_SIGNED_BY + " (the tax adviser's name) is empty";
        else {
            try { if (LocalDate.parse(on).isAfter(LocalDate.now(clock))) problem = FiGst.CFG_SIGNED_ON + " is in the future"; }
            catch (RuntimeException e) { problem = FiGst.CFG_SIGNED_ON + " must be a date (YYYY-MM-DD)"; }
        }
        return new Signoff(problem == null, by, on, problem);
    }

    private void requireReady(String company) {
        if (!enabled(company)) throw new PlatformException.Invalid("GST determination is switched off for company " + company + " (setting " + FiGst.CFG_ENABLED + ").");
        Signoff s = signoff(company);
        if (!s.signed()) throw new PlatformException.Invalid("GST determination refuses to run: the GST rules are not signed off (" + s.problem() + "). The tax adviser's name and date must be set before the rules are used (A-1303).");
    }

    // ---- lookups ------------------------------------------------------------------------------------------------------------------------------

    private Doc ref(String kind, String code) { return code == null ? null : store().find("ref." + kind, code.trim().toUpperCase(Locale.ROOT)).filter(d -> "ACTIVE".equals(d.status())).orElse(null); }

    private List<Doc> refs(String kind) { return store().list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(10_000)).stream().sorted(Comparator.comparing(Doc::number)).toList(); }

    static boolean valid(Doc d, LocalDate on) {
        String f = Data.str(d.data(), "validFrom"), t = Data.str(d.data(), "validTo");
        return (f == null || !on.isBefore(LocalDate.parse(f))) && (t == null || !on.isAfter(LocalDate.parse(t)));
    }

    private static boolean blankOr(String ruleValue, String actual) { return ruleValue == null || ruleValue.equalsIgnoreCase(actual == null ? "" : actual); }

    private static String norm(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    private Doc registration(String company, LocalDate date, String code) {
        List<Doc> regs = refs(FiGst.GST_REGISTRATION).stream().filter(r -> company.equals(Data.str(r.data(), "companyCode")) && valid(r, date)).toList();
        if (code != null) return regs.stream().filter(r -> r.number().equalsIgnoreCase(code)).findFirst()
                .orElseThrow(() -> new PlatformException.Invalid("GST registration " + code + " is not an active registration of company " + company + " on " + date + "."));
        if (regs.isEmpty()) throw new PlatformException.Invalid("No GST registration (business place) is configured for company " + company + " on " + date + ". Load it under Admin Console, Reference data, GST registrations.");
        if (regs.size() == 1) return regs.get(0);
        List<Doc> def = regs.stream().filter(r -> Data.bool(r.data(), "isDefault")).toList();
        if (def.size() == 1) return def.get(0);
        throw new PlatformException.Invalid("Company " + company + " has " + regs.size() + " GST registrations on " + date + " and " + (def.isEmpty() ? "none" : "more than one") + " is marked as default; name the registration on the document or mark exactly one as default.");
    }

    // ---- determination ------------------------------------------------------------------------------------------------------------------------

    @Override
    public Result determine(Request r) {
        List<String> errors = new ArrayList<>();
        Result res = determine(r, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return res;
    }

    private record Resolved(LineIn in, String hsn, String supplyType, String taxCode, List<Doc> rules, String itcStatus, String itcReason) {}

    private Result determine(Request r, List<String> errors) {
        String co = r.companyCode();
        if (co == null || co.isBlank()) throw new PlatformException.Invalid("A company code is required.");
        if (r.date() == null) throw new PlatformException.Invalid("A date is required to select the rules.");
        if (!FiTax.OUTPUT.equals(r.direction()) && !FiTax.INPUT.equals(r.direction())) throw new PlatformException.Invalid("Direction must be OUTPUT or INPUT.");
        requireReady(co);
        boolean out = FiTax.OUTPUT.equals(r.direction());
        LocalDate date = r.date();
        Doc reg = registration(co, date, norm(r.registration()));
        Doc party = ref(FiGst.GST_PARTY, r.partner());
        if (party == null) throw new PlatformException.Invalid("No GST party data for " + (out ? "customer " : "vendor ") + r.partner() + ": load its GSTIN, state and registration type under Admin Console, Reference data, GST party data.");
        String regState = Data.str(reg.data(), "stateCode"), partyState = Data.str(party.data(), "stateCode");
        String supplierState = out ? regState : partyState, recipientState = out ? partyState : regState;
        String partyRegType = Data.str(party.data(), "registrationType");
        String supplyType = norm(r.supplyType());

        // place of supply: the first rule by priority that fits
        List<Doc> pos = refs(FiGst.GST_POS_RULE).stream().filter(x -> valid(x, date)).filter(x -> {
            String d = Data.str(x.data(), "direction");
            return FiTax.BOTH.equals(d) || r.direction().equals(d);
        }).filter(x -> blankOr(Data.str(x.data(), "supplyType"), supplyType) && blankOr(Data.str(x.data(), "partyRegType"), partyRegType))
                .sorted(Comparator.comparingLong((Doc x) -> Data.lng(x.data(), "priority")).thenComparing(Doc::number)).toList();
        if (pos.isEmpty()) throw new PlatformException.Invalid("No place-of-supply rule fits " + r.direction() + " supply type '" + (supplyType == null ? "" : supplyType) + "' to a party of registration type '" + partyRegType + "' on " + date + ". Load the rules under Admin Console, Reference data, Place-of-supply rules.");
        if (pos.size() > 1 && Data.lng(pos.get(0).data(), "priority") == Data.lng(pos.get(1).data(), "priority")) {
            throw new PlatformException.Invalid("Place-of-supply rules " + pos.get(0).number() + " and " + pos.get(1).number() + " have the same priority and both fit; give one a lower number.");
        }
        Doc rule = pos.get(0);
        String basis = Data.str(rule.data(), "placeBasis");
        String placeState = switch (basis) {
            case FiGst.B_SUPPLIER -> supplierState;
            case FiGst.B_RECIPIENT -> recipientState;
            case FiGst.B_SHIPTO -> norm(r.shipToState()) != null ? r.shipToState().trim() : recipientState;
            case FiGst.B_FIXED -> Data.str(rule.data(), "fixedState");
            case FiGst.B_TYPED -> norm(r.typedPlaceOfSupply());
            default -> null;
        };
        if (placeState == null) throw new PlatformException.Invalid("Place-of-supply rule " + rule.number() + " (" + basis + ") gives no state: " + (FiGst.B_TYPED.equals(basis) ? "type the place of supply on the document." : "the state is missing in the configuration."));
        if (ref(FiGst.GST_STATE, placeState) == null) throw new PlatformException.Invalid("State " + placeState + " (place of supply by rule " + rule.number() + ") is not a loaded GST state code.");
        if (norm(r.typedPlaceOfSupply()) != null && !r.typedPlaceOfSupply().trim().equals(placeState)) {
            throw new PlatformException.Invalid("The place of supply typed on the document (" + r.typedPlaceOfSupply().trim() + ") differs from the determination (" + placeState + ", rule " + rule.number() + "): clear it or correct the rules.");
        }
        String scope = norm(r.forceScope()) != null ? r.forceScope().trim() : Data.str(rule.data(), "scopeOverride") != null ? Data.str(rule.data(), "scopeOverride") : supplierState.equals(placeState) ? FiGst.INTRA : FiGst.INTER;

        // lines
        List<Resolved> lines = new ArrayList<>();
        boolean rcm = r.reverseCharge();
        String rcmReason = rcm ? "marked on the document" : null;
        for (LineIn in : r.lines()) {
            String pre = "Line " + in.lineNo() + ": ";
            Doc item = ref(FiGst.GST_ITEM, in.itemKey());
            String hsnCode = norm(in.hsn()) != null ? in.hsn().trim() : item == null ? null : Data.str(item.data(), "hsn");
            if (hsnCode == null) { errors.add(pre + "no HSN/SAC: type it on the line or load the item under GST item to HSN/SAC."); continue; }
            Doc hsn = ref(FiGst.GST_HSN, hsnCode);
            if (hsn == null) { errors.add(pre + "HSN/SAC " + hsnCode + " is not in the loaded HSN/SAC master."); continue; }
            String st = supplyType != null ? supplyType : item != null && Data.str(item.data(), "supplyType") != null ? Data.str(item.data(), "supplyType") : Data.str(hsn.data(), "supplyType");
            if (!out && !rcm) {
                for (Doc x : refs(FiGst.GST_RCM_RULE)) {
                    String pfx = Data.str(x.data(), "hsnPrefix");
                    if (valid(x, date) && blankOr(Data.str(x.data(), "supplyType"), st) && blankOr(Data.str(x.data(), "partyRegType"), partyRegType) && (pfx == null || hsn.number().startsWith(pfx.toUpperCase(Locale.ROOT)))) { rcm = true; rcmReason = "reverse-charge rule " + x.number() + ": " + Data.str(x.data(), "reason"); break; }
                }
            }
            lines.add(new Resolved(in, hsn.number(), st, null, null, null, null));
        }
        if (!errors.isEmpty()) return null;
        boolean doRcm = rcm;
        List<Resolved> full = new ArrayList<>();
        for (Resolved l : lines) {
            String pre = "Line " + l.in().lineNo() + ": ";
            if (out && doRcm) { full.add(new Resolved(l.in(), l.hsn(), l.supplyType(), null, List.of(), null, null)); continue; }
            String code = norm(l.in().taxCode());
            if (code == null) {
                List<Doc> rows = refs(FiGst.GST_HSN_TAX).stream().filter(x -> l.hsn().equals(Data.str(x.data(), "hsn")) && valid(x, date) && blankOr(Data.str(x.data(), "supplyType"), l.supplyType())).toList();
                if (rows.isEmpty()) { errors.add(pre + "no rate row maps HSN/SAC " + l.hsn() + " to a tax code on " + date + " (GST rate table)."); continue; }
                if (rows.size() > 1) { errors.add(pre + "rate rows " + rows.get(0).number() + " and " + rows.get(1).number() + " both map HSN/SAC " + l.hsn() + " on " + date + "; end one of them."); continue; }
                code = Data.str(rows.get(0).data(), "taxCode");
            }
            Doc tc = ref(FiTax.TAX_CODE, code);
            if (tc == null) { errors.add(pre + "tax code " + code + " is not an active tax code."); continue; }
            String dir = Data.str(tc.data(), "direction");
            if (!FiTax.BOTH.equals(dir) && !r.direction().equals(dir)) { errors.add(pre + "tax code " + code + " is for " + dir + " tax."); continue; }
            List<Doc> rules = store().list(RecordStore.Query.of("ref." + FiTax.TAX_RULE).status("ACTIVE").data("taxCode", tc.number()).limit(1000)).stream()
                    .filter(x -> (Data.str(x.data(), "companyCode") == null || co.equals(Data.str(x.data(), "companyCode"))) && valid(x, date) && blankOr(Data.str(x.data(), "appliesTo"), scope)
                            && (Data.str(x.data(), "appliesTo") == null || Data.str(x.data(), "appliesTo").equalsIgnoreCase(scope))).sorted(Comparator.comparing(Doc::number)).toList();
            if (rules.isEmpty()) { errors.add(pre + "tax code " + code + " has no rule valid on " + date + " for scope " + scope + " (load a rule, a zero rate is a rule)."); continue; }
            Map<String, String> seen = new LinkedHashMap<>();
            boolean dup = false;
            for (Doc x : rules) {
                String k = Data.str(x.data(), "component") + "|" + Data.str(x.data(), "jurisdiction");
                String prev = seen.put(k, x.number());
                if (prev != null) { errors.add(pre + "tax rules " + prev + " and " + x.number() + " both cover component " + Data.str(x.data(), "component") + " of " + code + " on " + date + "."); dup = true; }
            }
            if (dup) continue;
            String itc = null, itcReason = null;
            if (!out) {
                final String hs = l.hsn(), tcode = tc.number(), stt = l.supplyType();
                Doc m = refs(FiGst.GST_ITC_RULE).stream().filter(x -> valid(x, date) && blankOr(Data.str(x.data(), "taxCode"), tcode) && blankOr(Data.str(x.data(), "supplyType"), stt)
                        && (Data.str(x.data(), "hsnPrefix") == null || hs.startsWith(Data.str(x.data(), "hsnPrefix").toUpperCase(Locale.ROOT))))
                        .min(Comparator.comparingLong((Doc x) -> Data.lng(x.data(), "priority")).thenComparing(Doc::number)).orElse(null);
                if (m != null) { itc = Data.str(m.data(), "status"); itcReason = "rule " + m.number() + ": " + Data.str(m.data(), "reason"); }
                else {
                    String def = config.string(FiGst.CFG_ITC_DEFAULT, co);
                    def = def == null ? "" : def.trim().toUpperCase(Locale.ROOT);
                    if (def.equals(FiGst.ELIGIBLE) || def.equals(FiGst.INELIGIBLE) || def.equals(FiGst.BLOCKED)) { itc = def; itcReason = "default (" + FiGst.CFG_ITC_DEFAULT + ")"; }
                    else { errors.add(pre + "no input tax credit rule fits HSN/SAC " + hs + " with tax code " + tcode + " and " + FiGst.CFG_ITC_DEFAULT + " is not set; load a credit rule."); continue; }
                }
            }
            full.add(new Resolved(l.in(), l.hsn(), l.supplyType(), tc.number(), rules, itc, itcReason));
        }
        if (!errors.isEmpty()) return null;

        // amounts
        RoundingMode mode = tax.rounding();
        long unit = Math.max(1, config.number(FiGst.CFG_ROUND_UNIT, co));
        String rs = config.string(FiGst.CFG_ROUND_SCOPE, co);
        boolean docScope = rs == null || rs.isBlank() || rs.trim().equalsIgnoreCase(FiGst.DOCUMENT);
        if (!docScope && !rs.trim().equalsIgnoreCase(FiGst.LINE)) throw new PlatformException.Invalid("Setting " + FiGst.CFG_ROUND_SCOPE + " must be DOCUMENT or LINE (it is '" + rs + "').");
        BigDecimal div = BigDecimal.valueOf(10_000).multiply(BigDecimal.valueOf(unit));
        // exact units per (line, rule)
        Map<String, long[]> shares = new LinkedHashMap<>();   // rule number -> tax per line index (in minor units)
        Map<String, List<Integer>> byRule = new LinkedHashMap<>();
        for (int i = 0; i < full.size(); i++) for (Doc x : full.get(i).rules()) byRule.computeIfAbsent(x.number(), k -> new ArrayList<>()).add(i);
        for (Map.Entry<String, List<Integer>> e : byRule.entrySet()) {
            Doc x = full.get(e.getValue().get(0)).rules().stream().filter(y -> y.number().equals(e.getKey())).findFirst().orElseThrow();
            long bp = Data.lng(x.data(), "rateBp");
            if (bp < 0) throw new PlatformException.Invalid("Tax rule " + x.number() + " has a negative rate.");
            long[] per = new long[full.size()];
            BigDecimal[] exact = new BigDecimal[full.size()];
            BigDecimal sum = BigDecimal.ZERO;
            for (int i : e.getValue()) { exact[i] = BigDecimal.valueOf(full.get(i).in().baseMinor()).multiply(BigDecimal.valueOf(bp)).divide(div, 12, RoundingMode.HALF_EVEN); sum = sum.add(exact[i]); }
            if (!docScope) { for (int i : e.getValue()) per[i] = exact[i].setScale(0, mode).longValueExact() * unit; }
            else {
                long total = sum.setScale(0, mode).longValueExact();
                long[] units = new long[full.size()];
                long assigned = 0;
                BigDecimal[] frac = new BigDecimal[full.size()];
                for (int i : e.getValue()) { units[i] = exact[i].setScale(0, RoundingMode.FLOOR).longValueExact(); frac[i] = exact[i].subtract(BigDecimal.valueOf(units[i])); assigned += units[i]; }
                long left = total - assigned;
                List<Integer> order = new ArrayList<>(e.getValue());
                order.sort((a, b) -> frac[b].compareTo(frac[a]) != 0 ? frac[b].compareTo(frac[a]) : Integer.compare(a, b));
                for (int k = 0; left > 0 && !order.isEmpty(); k = (k + 1) % order.size(), left--) units[order.get(k)]++;
                for (int i : e.getValue()) per[i] = units[i] * unit;
            }
            shares.put(e.getKey(), per);
        }
        List<LineOut> outLines = new ArrayList<>();
        long base = 0, taxTotal = 0;
        for (int i = 0; i < full.size(); i++) {
            Resolved l = full.get(i);
            List<ComponentOut> comps = new ArrayList<>();
            long lt = 0;
            for (Doc x : l.rules()) {
                long t = shares.get(x.number())[i];
                String dk = Data.str(x.data(), "determinationKey") != null ? Data.str(x.data(), "determinationKey") : Data.str(x.data(), "taxCode");
                String key = dk, rcmKey = null;
                if (!out && FiGst.INELIGIBLE.equals(l.itcStatus())) key = Data.str(x.data(), "itcIneligibleKey");
                if (!out && FiGst.BLOCKED.equals(l.itcStatus())) key = Data.str(x.data(), "itcBlockedKey");
                if (!out && doRcm) rcmKey = Data.str(x.data(), "rcmLiabilityKey");
                String pre = "Line " + l.in().lineNo() + ": tax rule " + x.number() + ": ";
                if (key == null) errors.add(pre + "no account-determination value for " + l.itcStatus() + " credit (set itcIneligibleKey / itcBlockedKey on the rule).");
                else if (!TaxService.DETERMINATION_KEY.matcher(key).matches()) errors.add(pre + "the account-determination value '" + key + "' is not valid (1-20 characters of letters, digits, _ . -).");
                if (!out && doRcm && (rcmKey == null || !TaxService.DETERMINATION_KEY.matcher(rcmKey).matches())) errors.add(pre + "reverse charge needs a valid rcmLiabilityKey.");
                comps.add(new ComponentOut(x.number(), Data.str(x.data(), "component"), Data.lng(x.data(), "rateBp"), t, key, l.itcStatus(), rcmKey));
                lt += t;
            }
            outLines.add(new LineOut(l.in().lineNo(), l.hsn(), l.taxCode(), l.in().baseMinor(), lt, l.itcStatus(), l.itcReason(), comps));
            base += l.in().baseMinor();
            taxTotal += lt;
        }
        if (!errors.isEmpty()) return null;
        return new Result(r.direction(), reg.number(), out ? Data.str(reg.data(), "gstin") : Data.str(party.data(), "gstin"), supplierState, out ? Data.str(party.data(), "gstin") : Data.str(reg.data(), "gstin"),
                recipientState, placeState, scope, doRcm, rcmReason, base, taxTotal, outLines,
                out ? Data.str(reg.data(), "legalName") : Data.str(party.data(), "legalName"), out ? Data.str(reg.data(), "address") : null, out ? Data.str(party.data(), "legalName") : Data.str(reg.data(), "legalName"));
    }

    // ---- documents ----------------------------------------------------------------------------------------------------------------------------

    @Override
    public Map<String, Object> applyToDocument(Request h, List<Map<String, Object>> lines, String itemKey, String baseKey, String... hsnKeys) {
        List<LineIn> in = new ArrayList<>();
        int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            String hsn = null;
            for (String k : hsnKeys) if (hsn == null) hsn = Data.str(l, k);
            in.add(new LineIn(n, itemKey == null ? null : Data.str(l, itemKey), hsn, Data.str(l, "taxCode"), Data.lng(l, baseKey)));
        }
        Result res = determine(new Request(h.companyCode(), h.direction(), h.date(), h.partner(), h.supplyType(), h.reverseCharge(), h.typedPlaceOfSupply(), h.shipToState(), h.registration(), h.forceScope(), in));
        for (int i = 0; i < lines.size(); i++) {
            Map<String, Object> l = lines.get(i);
            LineOut o = res.lines().get(i);
            List<Object> comps = new ArrayList<>();
            for (ComponentOut c : o.components()) comps.add(Data.mapOf("rule", c.rule(), "component", c.component(), "jurisdiction", "", "rateBp", c.rateBp(), "taxMinor", c.taxMinor(), "determinationKey", c.determinationKey(),
                    "itcStatus", c.itcStatus() == null ? "" : c.itcStatus(), "rcmKey", c.rcmKey() == null ? "" : c.rcmKey()));
            l.put("hsn", o.hsn());
            if (o.taxCode() != null) l.put("taxCode", o.taxCode()); else l.remove("taxCode");
            l.put("taxAmount", o.taxMinor());
            l.put(TaxLines.COMPONENTS, comps);
            if (o.itcStatus() != null) { l.put("itcStatus", o.itcStatus()); l.put("itcReason", o.itcReason()); }
        }
        return header(res);
    }

    static Map<String, Object> header(Result r) {
        Map<String, Object> g = new LinkedHashMap<>();
        g.put("direction", r.direction()); g.put("registration", r.registration()); g.put("supplierGstin", r.supplierGstin() == null ? "" : r.supplierGstin()); g.put("supplierState", r.supplierState());
        g.put("recipientGstin", r.recipientGstin() == null ? "" : r.recipientGstin()); g.put("recipientState", r.recipientState()); g.put("placeOfSupply", r.placeOfSupply()); g.put("scope", r.scope());
        g.put("supplierName", r.supplierName() == null ? "" : r.supplierName()); g.put("supplierAddress", r.supplierAddress() == null ? "" : r.supplierAddress()); g.put("recipientName", r.recipientName() == null ? "" : r.recipientName());
        g.put("reverseCharge", r.reverseCharge()); g.put("reverseChargeReason", r.reverseChargeReason() == null ? "" : r.reverseChargeReason());
        return g;
    }

    // ---- register -----------------------------------------------------------------------------------------------------------------------------

    @Override
    @SuppressWarnings("unchecked")
    public void register(String company, String sourceKind, String sourceNumber, String fiNumber, LocalDate date, int sign, String partner, Map<String, Object> gst, List<Map<String, Object>> lines) {
        if (gst == null || gst.isEmpty()) return;
        if (!store().list(RecordStore.Query.of(FiGst.GSTREG).company(company).data("sourceNumber", sourceNumber).limit(1)).stream().filter(d -> sourceKind.equals(Data.str(d.data(), "sourceKind"))).toList().isEmpty()) return;
        Instant now = Instant.now(clock);
        int n = 0;
        for (Map<String, Object> l : lines) {
            n++;
            List<Object> comps = l.get(TaxLines.COMPONENTS) instanceof List<?> c ? (List<Object>) c : List.of();
            int k = 0;
            for (Object o : comps.isEmpty() ? java.util.Collections.singletonList((Object) null) : comps) {
                k++;
                Map<String, Object> m = o == null ? Map.of() : (Map<String, Object>) o;
                Map<String, Object> d = new LinkedHashMap<>();
                d.put("sourceKind", sourceKind); d.put("sourceNumber", sourceNumber); d.put("fiNumber", fiNumber == null ? "" : fiNumber); d.put("direction", Data.str(gst, "direction")); d.put("sign", (long) sign);
                d.put("period", date.toString().substring(0, 7)); d.put("partner", partner == null ? "" : partner); d.put("supplierGstin", Data.str(gst, "supplierGstin") == null ? "" : Data.str(gst, "supplierGstin"));
                d.put("recipientGstin", Data.str(gst, "recipientGstin") == null ? "" : Data.str(gst, "recipientGstin")); d.put("placeOfSupply", Data.str(gst, "placeOfSupply")); d.put("scope", Data.str(gst, "scope"));
                d.put("reverseCharge", Data.bool(gst, "reverseCharge")); d.put("lineNo", (long) n); d.put("hsn", l.get("hsn") == null ? "" : l.get("hsn")); d.put("taxCode", l.get("taxCode") == null ? "" : l.get("taxCode"));
                d.put("base", sign * Data.lng(l, "netAmount")); d.put("component", o == null ? "-" : Data.str(m, "component")); d.put("rule", o == null ? "" : Data.str(m, "rule")); d.put("rateBp", o == null ? 0L : Data.lng(m, "rateBp"));
                d.put("tax", o == null ? 0L : sign * Data.lng(m, "taxMinor")); d.put("taxKey", o == null ? "" : Data.str(m, "determinationKey"));
                d.put("itcStatus", l.get("itcStatus") == null ? "" : l.get("itcStatus")); d.put("itcReason", l.get("itcReason") == null ? "" : l.get("itcReason"));
                String number = sourceKind + ":" + sourceNumber + ":" + n + ":" + k;
                store().insert(new Doc(0, FiGst.GSTREG, number, company, "ACTIVE", partner, date, null, o == null ? 0 : sign * Data.lng(m, "taxMinor"), d, "system", now, "system", now, 0));
            }
        }
    }

    @Override
    public void voidRegister(String company, String sourceKind, String sourceNumber, LocalDate on, String reason) {
        for (Doc d : store().list(RecordStore.Query.of(FiGst.GSTREG).company(company).data("sourceNumber", sourceNumber).limit(10_000))) {
            if (!sourceKind.equals(Data.str(d.data(), "sourceKind")) || !"ACTIVE".equals(d.status())) continue;
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            m.put("voidedOn", on.toString()); m.put("voidedPeriod", on.toString().substring(0, 7)); m.put("voidReason", reason == null ? "" : reason);
            if (!store().update(new Doc(d.id(), d.kind(), d.number(), d.companyCode(), "VOIDED", d.partnerId(), d.docDate(), d.currency(), d.amount(), m, d.createdBy(), d.createdAt(), "system", Instant.now(clock), d.version()))) {
                throw new PlatformException.Conflict("Tax register " + d.number() + " was changed concurrently; retry.");
            }
        }
    }
}
