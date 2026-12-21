package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.api.SdW3;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdConfigKeys;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Pricing engine (SD-001). Per line: the most specific active PRICE condition (customer and material beat material only beat customer only beat general; ties go to the
 * highest quantity scale, then the latest start date), then per condition type the most specific discount or surcharge, applied in the fixed order price, percentage discount,
 * amount discount, percentage surcharge, amount surcharge (for example freight per unit). A manual price (when allowed) replaces the whole result. Conditions are data (documents of type CONDITION), not code.
 */
@Service
public class PricingService {
    private final RecordStores stores;
    private final ConfigApi config;

    public PricingService(RecordStores stores, ConfigApi config) {
        this.stores = stores;
        this.config = config;
    }

    RecordStore store() { return stores.of("sd"); }

    public record Priced(long listUnitPrice, long netUnitPrice, List<Map<String, Object>> steps) {
        public long lineValue(long qtyMilli) { return Qty.value(qtyMilli, netUnitPrice); }
    }

    private static boolean valid(Doc c, LocalDate date) {
        if (date.isBefore(LocalDate.parse(Data.str(c.data(), "validFrom")))) return false;
        String to = Data.str(c.data(), "validTo");
        return to == null || !date.isAfter(LocalDate.parse(to));
    }

    private static long specificity(Doc c, String material, String customer) {
        String m = Data.str(c.data(), "material"), cu = Data.str(c.data(), "customer");
        if (m != null && !m.equals(material)) return -1;
        if (cu != null && !cu.equals(customer)) return -1;
        return (cu != null ? 2 : 0) + (m != null ? 1 : 0);
    }

    /** Wave B2 context of one pricing call: the customer's price group (null = none or switched off), whether value scales apply and the list value of the line. */
    private record B2(String group, boolean valueScales, long listValue, String priceList, boolean listsOn, String matGroup, boolean groupsOn, boolean unitsOn, boolean gradOn) {
        static final B2 OFF = new B2(null, false, 0, null, false, null, false, false, false);
        B2 withList(long v) { return new B2(group, valueScales, v, priceList, listsOn, matGroup, groupsOn, unitsOn, gradOn); }
    }

    private static int groupRank(Doc c) { return Data.str(c.data(), "customerGroup") == null ? 0 : 1; }

    private static long minValue(Doc c) { return c.data().get("minValue") == null ? 0 : Data.lng(c.data(), "minValue"); }

    /** A condition that names a customer group applies only while customer groups are on and the customer is in it; one with a value scale applies only from that line value (while value scales are on, and never to a price). */
    private static boolean b2Applies(Doc c, String type, B2 x) {
        String g = Data.str(c.data(), "customerGroup");
        if (g != null && (x.group() == null || !g.equalsIgnoreCase(x.group()))) return false;
        // wave W1 (SD-034, 035, 039): a condition naming a price list or material pricing group applies only while that switch is on and the customer or material is in it; a price per N units or a graduated scale only while its switch is on
        String pl = Data.str(c.data(), "priceList"), mg = Data.str(c.data(), "materialGroup");
        if (pl != null && (!x.listsOn() || x.priceList() == null || !pl.equalsIgnoreCase(x.priceList()))) return false;
        if (mg != null && (!x.groupsOn() || x.matGroup() == null || !mg.equalsIgnoreCase(x.matGroup()))) return false;
        if (c.data().get("priceUnit") != null && Data.lng(c.data(), "priceUnit") > 1 && !x.unitsOn()) return false;
        if ("GRADUATED".equals(Data.str(c.data(), "scaleType")) && !x.gradOn()) return false;
        return !x.valueScales() || "PRICE".equals(type) || minValue(c) <= x.listValue();
    }

    private static int w1Rank(Doc c) { return (Data.str(c.data(), "priceList") == null ? 0 : 1) + (Data.str(c.data(), "materialGroup") == null ? 0 : 1); }

    private static long priceUnit(Doc c) { long u = c.data().get("priceUnit") == null ? 1 : Data.lng(c.data(), "priceUnit"); return u < 1 ? 1 : u; }

    /** A price per N units as a price per unit, rounded to the minor unit (the order and the billing carry unit prices). */
    private static long perUnit(Doc c) { long u = priceUnit(c), v = Data.lng(c.data(), "value"); return u == 1 ? v : BigDecimal.valueOf(v).divide(BigDecimal.valueOf(u), 0, RoundingMode.HALF_UP).longValueExact(); }

    private static java.util.Set<String> excludes(Doc c) {
        java.util.Set<String> out = new java.util.HashSet<>();
        String e = Data.str(c.data(), "excludes");
        if (e != null) for (String t : e.split(",")) if (!t.isBlank()) out.add(t.trim().toUpperCase(java.util.Locale.ROOT));
        return out;
    }

    private Doc best(List<Doc> all, String type, String material, String customer, long qtyMilli, LocalDate date, String currency, boolean foreign) { return best(all, type, material, customer, qtyMilli, date, currency, foreign, B2.OFF); }

    private Doc best(List<Doc> all, String type, String material, String customer, long qtyMilli, LocalDate date, String currency, boolean foreign, B2 x) {
        Doc best = null;
        for (Doc c : all) {
            if (!type.equals(Data.str(c.data(), "conditionType")) || !valid(c, date) || specificity(c, material, customer) < 0 || !b2Applies(c, type, x)) continue;
            long min = c.data().get("minQty") == null ? 0 : Qty.milli(c.data(), "minQty");
            if (qtyMilli < min) continue;
            String cc = Data.str(c.data(), "currency");
            if (cc != null && currency != null && !cc.equals(currency)) continue;
            // an amount condition without a currency is in the company currency: it never prices a foreign-currency order (percentages carry no currency)
            if (foreign && cc == null && !type.endsWith("_PCT")) continue;
            if (best == null) { best = c; continue; }
            Comparator<Doc> cmp = Comparator.<Doc>comparingLong(d -> specificity(d, material, customer)).thenComparingInt(PricingService::groupRank).thenComparingInt(PricingService::w1Rank)
                    .thenComparingLong(d -> d.data().get("minQty") == null ? 0 : Qty.milli(d.data(), "minQty")).thenComparingLong(PricingService::minValue).thenComparing(d -> Data.str(d.data(), "validFrom"));
            if (cmp.compare(c, best) > 0) best = c;
        }
        return best;
    }

    private static long pct(long base, long bp) { return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact(); }

    /** @param manualUnitPrice null or the unit price typed by the user. */
    public Priced price(String material, String customer, long qtyMilli, LocalDate date, Long manualUnitPrice, String currency, String where) { return price(material, customer, qtyMilli, date, manualUnitPrice, currency, false, where); }

    /** @param foreign the order is in a foreign currency: only price conditions that name that currency apply (WP-06). */
    public Priced price(String material, String customer, long qtyMilli, LocalDate date, Long manualUnitPrice, String currency, boolean foreign, String where) {
        List<Doc> all = store().list(RecordStore.Query.of(SdDocTypes.CONDITION).status("ACTIVE").limit(10_000));
        List<Map<String, Object>> steps = new ArrayList<>();
        Doc p = best(all, "PRICE", material, customer, qtyMilli, date, currency, foreign, b2Context(customer, material, 0));
        long list = p == null ? 0 : perUnit(p);
        if (manualUnitPrice != null) {
            if (!config.bool(SdConfigKeys.ALLOW_MANUAL, null)) throw new PlatformException.Invalid(where + "typing a price is not allowed (configuration " + SdConfigKeys.ALLOW_MANUAL + ").");
            steps.add(Data.mapOf("step", "MANUAL_PRICE", "unitPrice", manualUnitPrice));
            return new Priced(list > 0 ? list : manualUnitPrice, manualUnitPrice, steps);
        }
        if (p == null) {
            if (config.bool(SdConfigKeys.REQUIRE_PRICE, null)) throw new PlatformException.Invalid(where + "no price condition applies to material " + material + " for customer " + customer + " on " + date + " at this quantity; add a condition or type a price.");
            steps.add(Data.mapOf("step", "NO_PRICE", "unitPrice", 0L));
            return new Priced(0, 0, steps);
        }
        B2 x = b2Context(customer, material, Qty.value(qtyMilli, list));
        boolean graduated = "GRADUATED".equals(Data.str(p.data(), "scaleType")) && x.gradOn();
        if (graduated) list = graduatedUnit(all, p, qtyMilli, date, currency, foreign, x, steps);
        else {
            steps.add(Data.mapOf("step", "PRICE", "condition", p.number(), "unitPrice", list));
            if (priceUnit(p) > 1) steps.add(Data.mapOf("step", "PRICE_UNIT", "condition", p.number(), "perUnits", priceUnit(p), "pricePerUnits", Data.lng(p.data(), "value"), "unitPrice", list));
        }
        long net = list;
        java.util.Set<String> excluded = config.bool(SdW1.CFG_EXCLUSION, null) ? new java.util.HashSet<>(excludes(p)) : new java.util.HashSet<>();
        Doc d = excluded.contains("DISCOUNT_PCT") ? null : best(all, "DISCOUNT_PCT", material, customer, qtyMilli, date, currency, foreign, x);
        if (d != null) { if (config.bool(SdW1.CFG_EXCLUSION, null)) excluded.addAll(excludes(d)); long off = pct(net, Data.lng(d.data(), "value")); net -= off; steps.add(Data.mapOf("step", "DISCOUNT_PCT", "condition", d.number(), "basisPoints", Data.lng(d.data(), "value"), "unitAmount", -off)); }
        d = excluded.contains("DISCOUNT_AMT") ? null : best(all, "DISCOUNT_AMT", material, customer, qtyMilli, date, currency, foreign, x);
        if (d != null) { if (config.bool(SdW1.CFG_EXCLUSION, null)) excluded.addAll(excludes(d)); long off = Math.min(net, Data.lng(d.data(), "value")); net -= off; steps.add(Data.mapOf("step", "DISCOUNT_AMT", "condition", d.number(), "unitAmount", -off)); }
        d = excluded.contains("SURCHARGE_PCT") ? null : best(all, "SURCHARGE_PCT", material, customer, qtyMilli, date, currency, foreign, x);
        if (d != null) { if (config.bool(SdW1.CFG_EXCLUSION, null)) excluded.addAll(excludes(d)); long add = pct(net, Data.lng(d.data(), "value")); net += add; steps.add(Data.mapOf("step", "SURCHARGE_PCT", "condition", d.number(), "basisPoints", Data.lng(d.data(), "value"), "unitAmount", add)); }
        d = excluded.contains("SURCHARGE_AMT") ? null : best(all, "SURCHARGE_AMT", material, customer, qtyMilli, date, currency, foreign, x);
        if (d != null) { long add = Data.lng(d.data(), "value"); net += add; steps.add(Data.mapOf("step", "SURCHARGE_AMT", "condition", d.number(), "unitAmount", add)); }
        if (config.bool(SdB2.CFG_ROUNDING, null)) {   // SD-039: round the net unit price to a multiple, then hold it at the minimum price
            long to = p.data().get("roundTo") == null ? 0 : Data.lng(p.data(), "roundTo");
            if (to > 1) { long r = BigDecimal.valueOf(net).divide(BigDecimal.valueOf(to), 0, RoundingMode.HALF_UP).longValueExact() * to; if (r != net) { steps.add(Data.mapOf("step", "ROUNDING", "condition", p.number(), "roundTo", to, "unitAmount", r - net)); net = r; } }
            d = best(all, "MIN_PRICE", material, customer, qtyMilli, date, currency, foreign, x);
            if (d != null && net < Data.lng(d.data(), "value")) { long up = Data.lng(d.data(), "value") - net; net += up; steps.add(Data.mapOf("step", "MIN_PRICE", "condition", d.number(), "unitAmount", up)); }
        }
        return new Priced(list, net, steps);
    }

    /** The customer's price group (when groups are on) and the value-scale switch; the list value is set once the price is known. */
    private B2 b2Context(String customer, String material, long listValue) {
        String group = null;
        if (config.bool(SdB2.CFG_PRICE_GROUPS, null) && customer != null) group = store().find("ref." + SdB2.CUSTOMER_GROUP, customer).filter(r -> "ACTIVE".equals(r.status())).map(r -> Data.str(r.data(), "group")).orElse(null);
        boolean lists = config.bool(SdW1.CFG_PRICE_LISTS, null), groups = config.bool(SdW1.CFG_MAT_GROUPS, null);
        String list = null, mg = null;
        if (lists && customer != null) list = store().find("ref." + SdW1.CUSTOMER_SALES, customer).filter(r -> "ACTIVE".equals(r.status())).map(r -> Data.str(r.data(), "priceList")).orElse(null);
        if (groups && material != null) mg = store().find("ref." + SdW1.MATSALES, material).filter(r -> "ACTIVE".equals(r.status())).map(r -> Data.str(r.data(), "pricingGroup")).orElse(null);
        return new B2(group, config.bool(SdB2.CFG_VALUE_SCALES, null), listValue, list, lists, mg, groups, config.bool(SdW1.CFG_PRICE_UNITS, null), config.bool(SdW1.CFG_GRADUATED, null));
    }

    /**
     * SD-034: a graduated scale prices each quantity interval at its own price. The intervals are the active graduated PRICE conditions that share the chosen condition's material, customer, price list, group and currency;
     * an interval ends at its "to quantity" or where the next one starts. The line carries the exact value divided by the quantity, rounded to the minor unit.
     */
    private long graduatedUnit(List<Doc> all, Doc p, long qtyMilli, LocalDate date, String currency, boolean foreign, B2 x, List<Map<String, Object>> steps) {
        List<Doc> set = new ArrayList<>();
        for (Doc c : all) {
            if (!"PRICE".equals(Data.str(c.data(), "conditionType")) || !"GRADUATED".equals(Data.str(c.data(), "scaleType")) || !valid(c, date) || !b2Applies(c, "PRICE", x)) continue;
            if (!java.util.Objects.equals(Data.str(c.data(), "material"), Data.str(p.data(), "material")) || !java.util.Objects.equals(Data.str(c.data(), "customer"), Data.str(p.data(), "customer"))
                    || !java.util.Objects.equals(Data.str(c.data(), "priceList"), Data.str(p.data(), "priceList")) || !java.util.Objects.equals(Data.str(c.data(), "materialGroup"), Data.str(p.data(), "materialGroup"))
                    || !java.util.Objects.equals(Data.str(c.data(), "customerGroup"), Data.str(p.data(), "customerGroup")) || !java.util.Objects.equals(Data.str(c.data(), "currency"), Data.str(p.data(), "currency"))) continue;
            set.add(c);
        }
        set.sort(Comparator.<Doc>comparingLong(c -> c.data().get("minQty") == null ? 0 : Qty.milli(c.data(), "minQty")).thenComparing(c -> Data.str(c.data(), "validFrom")));
        long total = 0;
        List<Object> parts = new ArrayList<>();
        for (int i = 0; i < set.size(); i++) {
            Doc c = set.get(i);
            long from = c.data().get("minQty") == null ? 0 : Qty.milli(c.data(), "minQty");
            long to = c.data().get("toQty") != null ? Qty.milli(c.data(), "toQty") : i + 1 < set.size() ? (set.get(i + 1).data().get("minQty") == null ? 0 : Qty.milli(set.get(i + 1).data(), "minQty")) : Long.MAX_VALUE;
            long slice = Math.min(qtyMilli, to) - from;
            if (slice <= 0) continue;
            long v = Qty.value(slice, perUnit(c));
            total += v;
            parts.add(Data.mapOf("condition", c.number(), "fromMilli", from, "sliceMilli", slice, "unitPrice", perUnit(c), "value", v));
        }
        long unit = BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(qtyMilli), 0, RoundingMode.HALF_UP).longValueExact();
        steps.add(Data.mapOf("step", "GRADUATED_PRICE", "condition", p.number(), "unitPrice", unit, "exactValue", total, "intervals", parts));
        return unit;
    }

    /** SD-037: a header discount in basis points, applied to every line after the line's own conditions. Refused while sd.pricing.header_discount_enabled is off. */
    private Priced headerDiscount(Priced pr, Map<String, Object> l, String where) {
        long bp = l.get("headerDiscountBp") == null ? 0 : Data.lng(l, "headerDiscountBp");
        if (bp == 0) return pr;
        if (!config.bool(SdW1.CFG_HEADER_DISCOUNT, null)) throw new PlatformException.Invalid(where + "a header discount is not switched on (" + SdW1.CFG_HEADER_DISCOUNT + ").");
        List<Map<String, Object>> steps = new ArrayList<>(pr.steps());
        long off = pct(pr.netUnitPrice(), bp);
        steps.add(Data.mapOf("step", "HEADER_DISCOUNT_PCT", "basisPoints", bp, "unitAmount", -off));
        return new Priced(pr.listUnitPrice(), pr.netUnitPrice() - off, steps);
    }

    /** Why each related condition was or was not used for this price (for the simulator and the copilot): APPLIED, SUPERSEDED, NOT_VALID_ON_DATE, BELOW_SCALE or OTHER_CURRENCY. */
    public List<Map<String, Object>> explain(String material, String customer, long qtyMilli, LocalDate date, String currency, List<Map<String, Object>> steps) {
        List<String> used = steps.stream().map(s -> s.get("condition") == null ? null : String.valueOf(s.get("condition"))).toList();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc c : store().list(RecordStore.Query.of(SdDocTypes.CONDITION).status("ACTIVE").limit(10_000))) {
            if (specificity(c, material, customer) < 0) continue;
            String why;
            long min = c.data().get("minQty") == null ? 0 : Qty.milli(c.data(), "minQty");
            String cc = Data.str(c.data(), "currency");
            if (!valid(c, date)) why = "NOT_VALID_ON_DATE";
            else if (qtyMilli < min) why = "BELOW_SCALE";
            else if (cc != null && currency != null && !cc.equals(currency)) why = "OTHER_CURRENCY";
            else why = used.contains(c.number()) ? "APPLIED" : "SUPERSEDED";
            out.add(Data.mapOf("condition", c.number(), "type", Data.str(c.data(), "conditionType"), "value", Data.lng(c.data(), "value"), "specificity", specificity(c, material, customer), "result", why));
        }
        return out;
    }

    /** Pricing of a document's lines in place: sets unitPrice (net), listUnitPrice, netAmount and the pricing steps; returns the document total. */
    long priceLines(List<Map<String, Object>> lines, String customer, LocalDate date, String currency, List<String> errors) { return priceLines(lines, customer, date, currency, errors, false); }

    long priceLines(List<Map<String, Object>> lines, String customer, LocalDate date, String currency, List<String> errors, boolean foreign) { return priceLines(lines, customer, date, currency, errors, foreign, null, null); }

    /**
     * SD-036: with {@code fromLocal} (a foreign-currency document while sd.pricing.convert_base_price is on) a line that no condition in the document currency prices is priced from the company-currency conditions
     * (price, discounts, surcharges) and every unit amount is converted at the document rate and rounded half up to the minor unit. A condition in the document currency always wins.
     */
    long priceLines(List<Map<String, Object>> lines, String customer, LocalDate date, String currency, List<String> errors, boolean foreign, java.util.function.LongUnaryOperator fromLocal, String localCurrency) {
        long total = 0;
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo"), qty = Qty.milli(l, "qty");
            if (qty <= 0) { errors.add("Line " + no + ": quantity must be greater than zero."); continue; }
            try {
                Priced pr = priceOrConverted(Data.str(l, "material"), customer, qty, date, l.get("unitPrice") == null ? null : Data.lng(l, "unitPrice"), currency, foreign, "Line " + no + ": ", fromLocal, localCurrency);
                if (l.get("manualDiscountBp") != null || l.get("manualSurcharge") != null) pr = manual(pr, l, "Line " + no + ": ");
                if (l.get("headerDiscountBp") != null) pr = headerDiscount(pr, l, "Line " + no + ": ");
                l.put("unitPrice", pr.netUnitPrice()); l.put("listUnitPrice", pr.listUnitPrice()); l.put("pricing", new ArrayList<Object>(pr.steps()));
                long v = pr.lineValue(qty);
                l.remove("lineValueExact"); l.remove("exactBasisMilli");
                if (config.bool(SdW3.CFG_EXACT_VALUE, null)) {   // SD-034, SD-039: a price per N units or a graduated scale is not rounded to a unit price first
                    Long exact = SdExactPrice.lineValue(pr.steps(), qty);
                    if (exact != null && exact != v) { l.put("lineValueExact", exact); l.put("exactBasisMilli", qty); v = exact; }
                }
                l.put("netAmount", v); l.put("qtyMilli", qty);
                total += v;
            } catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
        }
        return total;
    }

    private static boolean unpriced(Priced p) { return p.steps().stream().anyMatch(x -> "NO_PRICE".equals(x.get("step"))); }

    private Priced priceOrConverted(String material, String customer, long qty, LocalDate date, Long manual, String currency, boolean foreign, String where, java.util.function.LongUnaryOperator fromLocal, String localCurrency) {
        if (fromLocal == null || !foreign || manual != null) return price(material, customer, qty, date, manual, currency, foreign, where);
        Priced direct = null;
        PlatformException.Invalid first = null;
        try { direct = price(material, customer, qty, date, null, currency, true, where); } catch (PlatformException.Invalid e) { first = e; }
        if (direct != null && !unpriced(direct)) return direct;
        Priced base;
        try { base = price(material, customer, qty, date, null, localCurrency, false, where); } catch (PlatformException.Invalid e) { throw first != null ? first : e; }
        if (unpriced(base)) { if (first != null) throw first; return direct; }
        List<Map<String, Object>> steps = new ArrayList<>();
        for (Map<String, Object> st : base.steps()) {
            Map<String, Object> c = new LinkedHashMap<>(st);
            for (String k : List.of("unitPrice", "unitAmount")) if (c.get(k) instanceof Number n) c.put(k, fromLocal.applyAsLong(n.longValue()));
            steps.add(c);
        }
        steps.add(Data.mapOf("step", "FX_CONVERTED", "from", localCurrency, "to", currency));
        return new Priced(fromLocal.applyAsLong(base.listUnitPrice()), fromLocal.applyAsLong(base.netUnitPrice()), steps);
    }

    /** SD-037: the manual discount (basis points of the net price) and surcharge (per unit) of a line, after the conditions. Refused while sd.pricing.manual_conditions_enabled is off or above the limit. */
    private Priced manual(Priced pr, Map<String, Object> l, String where) {
        long bp = l.get("manualDiscountBp") == null ? 0 : Data.lng(l, "manualDiscountBp"), add = l.get("manualSurcharge") == null ? 0 : Data.lng(l, "manualSurcharge");
        if (bp == 0 && add == 0) return pr;
        if (!config.bool(SdB2.CFG_MANUAL, null)) throw new PlatformException.Invalid(where + "manual discounts and surcharges are not switched on (" + SdB2.CFG_MANUAL + ").");
        long max = config.number(SdB2.CFG_MANUAL_MAX_DISCOUNT_BP, null);
        if (bp < 0 || bp > 10_000 || add < 0) throw new PlatformException.Invalid(where + "the manual discount is 0 to 10000 basis points and the surcharge is not negative.");
        if (max > 0 && bp > max) throw new PlatformException.Invalid(where + "a manual discount of " + bp + " basis points exceeds the limit of " + max + " (" + SdB2.CFG_MANUAL_MAX_DISCOUNT_BP + ").");
        List<Map<String, Object>> steps = new ArrayList<>(pr.steps());
        long net = pr.netUnitPrice();
        if (bp > 0) { long off = pct(net, bp); net -= off; steps.add(Data.mapOf("step", "MANUAL_DISCOUNT_PCT", "basisPoints", bp, "unitAmount", -off)); }
        if (add > 0) { net += add; steps.add(Data.mapOf("step", "MANUAL_SURCHARGE_AMT", "unitAmount", add)); }
        return new Priced(pr.listUnitPrice(), net, steps);
    }

    /** For the price simulation screen and the copilot. */
    public Map<String, Object> simulate(String material, String customer, Object qty, LocalDate date, String currency) {
        long q = Qty.milli(qty);
        Priced p = price(material, customer, q, date, null, currency, "");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("material", material); out.put("customer", customer); out.put("qtyMilli", q); out.put("listUnitPrice", p.listUnitPrice()); out.put("netUnitPrice", p.netUnitPrice()); out.put("lineValue", p.lineValue(q)); out.put("steps", p.steps());
        out.put("considered", explain(material, customer, q, date, currency, p.steps()));
        return out;
    }
}
