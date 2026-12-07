package com.alphaxine.alphavyne.sd.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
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

    private Doc best(List<Doc> all, String type, String material, String customer, long qtyMilli, LocalDate date, String currency) {
        Doc best = null;
        for (Doc c : all) {
            if (!type.equals(Data.str(c.data(), "conditionType")) || !valid(c, date) || specificity(c, material, customer) < 0) continue;
            long min = c.data().get("minQty") == null ? 0 : Qty.milli(c.data(), "minQty");
            if (qtyMilli < min) continue;
            String cc = Data.str(c.data(), "currency");
            if (cc != null && currency != null && !cc.equals(currency)) continue;
            if (best == null) { best = c; continue; }
            Comparator<Doc> cmp = Comparator.<Doc>comparingLong(d -> specificity(d, material, customer))
                    .thenComparingLong(d -> d.data().get("minQty") == null ? 0 : Qty.milli(d.data(), "minQty")).thenComparing(d -> Data.str(d.data(), "validFrom"));
            if (cmp.compare(c, best) > 0) best = c;
        }
        return best;
    }

    private static long pct(long base, long bp) { return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(bp)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact(); }

    /** @param manualUnitPrice null or the unit price typed by the user. */
    public Priced price(String material, String customer, long qtyMilli, LocalDate date, Long manualUnitPrice, String currency, String where) {
        List<Doc> all = store().list(RecordStore.Query.of(SdDocTypes.CONDITION).status("ACTIVE").limit(10_000));
        List<Map<String, Object>> steps = new ArrayList<>();
        Doc p = best(all, "PRICE", material, customer, qtyMilli, date, currency);
        long list = p == null ? 0 : Data.lng(p.data(), "value");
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
        steps.add(Data.mapOf("step", "PRICE", "condition", p.number(), "unitPrice", list));
        long net = list;
        Doc d = best(all, "DISCOUNT_PCT", material, customer, qtyMilli, date, currency);
        if (d != null) { long off = pct(net, Data.lng(d.data(), "value")); net -= off; steps.add(Data.mapOf("step", "DISCOUNT_PCT", "condition", d.number(), "basisPoints", Data.lng(d.data(), "value"), "unitAmount", -off)); }
        d = best(all, "DISCOUNT_AMT", material, customer, qtyMilli, date, currency);
        if (d != null) { long off = Math.min(net, Data.lng(d.data(), "value")); net -= off; steps.add(Data.mapOf("step", "DISCOUNT_AMT", "condition", d.number(), "unitAmount", -off)); }
        d = best(all, "SURCHARGE_PCT", material, customer, qtyMilli, date, currency);
        if (d != null) { long add = pct(net, Data.lng(d.data(), "value")); net += add; steps.add(Data.mapOf("step", "SURCHARGE_PCT", "condition", d.number(), "basisPoints", Data.lng(d.data(), "value"), "unitAmount", add)); }
        d = best(all, "SURCHARGE_AMT", material, customer, qtyMilli, date, currency);
        if (d != null) { long add = Data.lng(d.data(), "value"); net += add; steps.add(Data.mapOf("step", "SURCHARGE_AMT", "condition", d.number(), "unitAmount", add)); }
        return new Priced(list, net, steps);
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
    long priceLines(List<Map<String, Object>> lines, String customer, LocalDate date, String currency, List<String> errors) {
        long total = 0;
        for (Map<String, Object> l : lines) {
            long no = Data.lng(l, "lineNo"), qty = Qty.milli(l, "qty");
            if (qty <= 0) { errors.add("Line " + no + ": quantity must be greater than zero."); continue; }
            try {
                Priced pr = price(Data.str(l, "material"), customer, qty, date, l.get("unitPrice") == null ? null : Data.lng(l, "unitPrice"), currency, "Line " + no + ": ");
                l.put("unitPrice", pr.netUnitPrice()); l.put("listUnitPrice", pr.listUnitPrice()); l.put("pricing", new ArrayList<Object>(pr.steps()));
                long v = pr.lineValue(qty);
                l.put("netAmount", v); l.put("qtyMilli", qty);
                total += v;
            } catch (PlatformException.Invalid e) { errors.addAll(e.errors()); }
        }
        return total;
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
