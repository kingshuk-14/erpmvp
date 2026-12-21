package com.alphaxine.alphavyne.mm.internal.service;

import static com.alphaxine.alphavyne.mm.api.MmB2.*;

import com.alphaxine.alphavyne.mm.api.MmAwardTypes;
import com.alphaxine.alphavyne.mm.api.MmB2Types;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Wave B2 purchasing controls on requisitions and orders, each behind its own switch (all off): purchasing group (MM-021), vendor purchasing block and minimum order value (MM-018, MM-015),
 * source list (MM-017), price-condition minimum quantity (MM-016), release rules (MM-027, MM-032), authorisation limits (MM-094) and standard texts (MM-035). With every switch off nothing is read and
 * nothing changes. A rule that cannot be evaluated refuses (fail closed).
 */
@Service
public class MmB2Rules {
    private final RecordStores stores;
    private final ConfigApi config;

    public MmB2Rules(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    RecordStore store() { return stores.of("mm"); }

    private boolean on(String key, String company) { return config.bool(key, company); }

    List<Doc> refs(String kind) { return store().list(RecordStore.Query.of("ref." + kind).status("ACTIVE").limit(2000)); }

    Optional<Doc> ref(String kind, String code) { return code == null ? Optional.empty() : store().find("ref." + kind, code).filter(d -> "ACTIVE".equals(d.status())); }

    static boolean blank(String s) { return s == null || s.isBlank(); }

    static boolean valid(Map<String, Object> d, LocalDate on) {
        String f = Data.str(d, "validFrom"), t = Data.str(d, "validTo");
        return (f == null || !on.isBefore(LocalDate.parse(f))) && (t == null || !on.isAfter(LocalDate.parse(t)));
    }

    // ---- save-time checks --------------------------------------------------------------------------------------------------------------------

    /** Extra errors for a purchase requisition about to be saved. */
    public List<String> checkPr(Doc d) {
        List<String> e = new ArrayList<>();
        if (on(CFG_PURCH_GROUP_REQUIRED, d.companyCode()) && blank(Data.str(d.data(), "purchasingGroup"))) e.add("Name the purchasing group (configuration " + CFG_PURCH_GROUP_REQUIRED + ").");
        return e;
    }

    /** Extra errors for a purchase order about to be saved (lines already priced). */
    public List<String> checkPo(Doc d) {
        List<String> e = new ArrayList<>();
        String c = d.companyCode(), vendor = Data.str(d.data(), "vendor"), plant = Data.str(d.data(), "plant");
        LocalDate date = LocalDate.parse(Data.str(d.data(), "docDate"));
        if (on(CFG_PURCH_GROUP_REQUIRED, c) && blank(Data.str(d.data(), "purchasingGroup"))) e.add("Name the purchasing group (configuration " + CFG_PURCH_GROUP_REQUIRED + ").");
        String pg = Data.str(d.data(), "purchasingGroup");
        if (pg != null && on(CFG_PURCH_GROUP_REQUIRED, c)) {
            String plants = ref(MmB2Types.PURCH_GROUP, pg).map(x -> Data.str(x.data(), "plants")).orElse(null);
            if (plants != null && plant != null && Arrays.stream(plants.split(",")).map(String::trim).noneMatch(plant::equals)) e.add("Purchasing group " + pg + " does not buy for plant " + plant + ".");
        }
        if (on(CFG_VENDOR_DATA, c)) {
            Doc vp = store().list(RecordStore.Query.of(MmAwardTypes.VENDORPURCH).partner(vendor).limit(50)).stream().filter(x -> c.equals(x.companyCode())).findFirst().orElse(null);
            if (vp != null && Data.bool(vp.data(), "purchasingBlock")) e.add("Vendor " + vendor + " has a purchasing block" + (Data.str(vp.data(), "blockReason") == null ? "" : ": " + Data.str(vp.data(), "blockReason")) + ".");
            if (vp != null && Data.lng(vp.data(), "minOrderValue") > d.amount()) e.add("The order value " + d.amount() + " is below the vendor's minimum order value " + Data.lng(vp.data(), "minOrderValue") + ".");
        }
        for (Map<String, Object> l : Data.lines(d.data())) {
            String m = Data.str(l, "material");
            long no = Data.lng(l, "lineNo");
            if (on(CFG_SOURCE_LIST, c)) e.addAll(sourceErrors(no, m, plant, vendor, date));
            if (on(CFG_MIN_QTY, c) && m != null) {
                Doc pc = priceCondition(vendor, m, plant, date);
                long min = pc == null ? 0 : Qty.milli(pc.data(), "minQty");
                if (min > 0 && Qty.milli(l, "qty") < min) e.add("Line " + no + ": the vendor's minimum order quantity for " + m + " is " + Qty.text(min) + ".");
            }
        }
        return e;
    }

    Doc priceCondition(String vendor, String material, String plant, LocalDate date) {
        return store().list(RecordStore.Query.of(MmAwardTypes.PRICECOND).partner(vendor).status("ACTIVE").limit(500)).stream()
                .filter(x -> material.equals(Data.str(x.data(), "material")) && (Data.str(x.data(), "plant") == null || Data.str(x.data(), "plant").equals(plant)) && valid(x.data(), date)).findFirst().orElse(null);
    }

    List<String> sourceErrors(long line, String material, String plant, String vendor, LocalDate date) {
        List<Doc> rows = refs(MmB2Types.SOURCE_LIST).stream().filter(r -> material.equals(Data.str(r.data(), "material")) && (Data.str(r.data(), "plant") == null || Data.str(r.data(), "plant").equals(plant)) && valid(r.data(), date)).toList();
        boolean required = ref(MmB2Types.MATPURCH, material).map(x -> Data.bool(x.data(), "sourceListRequired")).orElse(false);
        if (rows.isEmpty()) return required ? List.of("Line " + line + ": " + material + " needs a source list entry and has none.") : List.of();
        if (rows.stream().anyMatch(r -> vendor.equals(Data.str(r.data(), "vendor")) && "BLOCKED".equals(Data.str(r.data(), "usage")))) return List.of("Line " + line + ": vendor " + vendor + " is blocked for " + material + " in the source list.");
        boolean fixed = rows.stream().anyMatch(r -> "FIXED".equals(Data.str(r.data(), "usage")));
        boolean listed = rows.stream().anyMatch(r -> vendor.equals(Data.str(r.data(), "vendor")) && (fixed ? "FIXED".equals(Data.str(r.data(), "usage")) : !"BLOCKED".equals(Data.str(r.data(), "usage"))));
        if (listed) return List.of();
        return List.of("Line " + line + ": vendor " + vendor + " is not " + (fixed ? "the fixed source" : "an allowed source") + " of " + material + " in the source list.");
    }

    /** Standard terms text per vendor (MM-035) when the switch is on and the order has none. */
    public Doc withTexts(Doc d) {
        if (!on(CFG_TEXTS, d.companyCode()) || Data.str(d.data(), "termsText") != null) return d;
        String vendor = Data.str(d.data(), "vendor");
        String text = refs(MmB2Types.VENDOR_TERMS).stream().filter(r -> vendor.equals(Data.str(r.data(), "vendor"))).map(r -> Data.str(r.data(), "text")).findFirst()
                .or(() -> refs(MmB2Types.VENDOR_TERMS).stream().filter(r -> Data.str(r.data(), "vendor") == null).map(r -> Data.str(r.data(), "text")).findFirst()).orElse(null);
        return text == null ? d : d.put("termsText", text);
    }

    /** MM-040: the price an order line is expected to carry: the condition price less its discount plus surcharge and freight per unit, while mm.b2.price_adjustments is on. */
    public long expectedPrice(String company, String vendor, String material, String plant, LocalDate date, long condPrice) {
        if (condPrice <= 0 || !on(CFG_PRICE_ADJ, company)) return condPrice;
        Doc pc = priceCondition(vendor, material, plant, date);
        if (pc == null) return condPrice;
        long disc = Data.lng(pc.data(), "discountBp"), sur = Data.lng(pc.data(), "surchargeBp"), freight = Data.lng(pc.data(), "freightPerUnit");
        return condPrice - condPrice * disc / 10_000 + condPrice * sur / 10_000 + freight;
    }

    // ---- release authority -------------------------------------------------------------------------------------------------------------------

    /** Refuses when {@code by} may not release the order or approve the requisition: no release rule names them, or their authorisation limit is too low. */
    public void checkAuthority(Doc d, String docKind, Principal by) {
        String c = d.companyCode();
        List<String> errors = new ArrayList<>();
        if (on(CFG_RELEASE_RULES, c)) {
            List<Map<String, Object>> lines = Data.lines(d.data());
            for (Doc r : refs(MmB2Types.RELEASE_RULE)) {
                Map<String, Object> x = r.data();
                if (!docKind.equals(Data.str(x, "docKind"))) continue;
                if (Data.str(x, "companyCode") != null && !Data.str(x, "companyCode").equals(c)) continue;
                if (Data.str(x, "plant") != null && !Data.str(x, "plant").equals(Data.str(d.data(), "plant"))) continue;
                if (Data.str(x, "purchasingGroup") != null && !Data.str(x, "purchasingGroup").equals(Data.str(d.data(), "purchasingGroup"))) continue;
                if (x.get("minAmount") != null && d.amount() < Data.lng(x, "minAmount")) continue;
                if (x.get("maxAmount") != null && d.amount() > Data.lng(x, "maxAmount")) continue;
                if (Data.str(x, "lineKind") != null && lines.stream().noneMatch(l -> Data.str(x, "lineKind").equals(Data.str(l, "lineKind") == null ? "GOODS" : Data.str(l, "lineKind")))) continue;
                if (Data.str(x, "materialGroup") != null && lines.stream().noneMatch(l -> ref(MmB2Types.MATPURCH, Data.str(l, "material")).map(m -> Data.str(x, "materialGroup").equals(Data.str(m.data(), "materialGroup"))).orElse(false))) continue;
                boolean named = Arrays.stream(Data.str(x, "approvers").split(",")).map(String::trim).anyMatch(by.username()::equals);
                if (!named) errors.add("Release rule " + r.number() + " applies to " + d.number() + " and names other people as approvers; " + by.username() + " may not release or approve it.");
            }
        }
        if (on(CFG_AUTH_LIMITS, c)) {
            String pg = Data.str(d.data(), "purchasingGroup");
            long best = -1;
            for (Doc r : refs(MmB2Types.AUTH_LIMIT)) {
                Map<String, Object> x = r.data();
                if (!by.username().equals(Data.str(x, "user")) || !docKind.equals(Data.str(x, "docKind"))) continue;
                if (Data.str(x, "purchasingGroup") != null && !Data.str(x, "purchasingGroup").equals(pg)) continue;
                best = Math.max(best, Data.lng(x, "maxAmount"));
            }
            if (best < d.amount()) errors.add(best < 0 ? by.username() + " has no authorisation limit for " + docKind + " (configuration " + CFG_AUTH_LIMITS + ")." : "The value " + d.amount() + " of " + d.number() + " is above the authorisation limit " + best + " of " + by.username() + ".");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
    }

    // ---- source determination ----------------------------------------------------------------------------------------------------------------

    public record Source(String vendor, String how, long unitPrice) {}

    /** Picks the vendor for a material: the fixed source, else the allowed source with the largest quota deficit (then priority), else the cheapest valid price condition. Empty when nothing decides. */
    public Optional<Source> determine(String company, String material, String plant, LocalDate date, Map<String, Long> orderedSoFar) {
        List<Doc> rows = refs(MmB2Types.SOURCE_LIST).stream().filter(r -> material.equals(Data.str(r.data(), "material")) && (Data.str(r.data(), "plant") == null || Data.str(r.data(), "plant").equals(plant)) && valid(r.data(), date) && !"BLOCKED".equals(Data.str(r.data(), "usage"))).toList();
        List<Doc> fixed = rows.stream().filter(r -> "FIXED".equals(Data.str(r.data(), "usage"))).toList();
        if (fixed.size() == 1) return Optional.of(new Source(Data.str(fixed.get(0).data(), "vendor"), "FIXED", price(Data.str(fixed.get(0).data(), "vendor"), material, plant, date)));
        if (!rows.isEmpty()) {
            long total = orderedSoFar.values().stream().mapToLong(Long::longValue).sum();
            Doc pick = rows.stream().min(java.util.Comparator.comparingLong((Doc r) -> -(Data.lng(r.data(), "quotaBp") * Math.max(total, 1) / 10_000 - orderedSoFar.getOrDefault(Data.str(r.data(), "vendor"), 0L))).thenComparingLong(r -> r.data().get("priority") == null ? 99 : Data.lng(r.data(), "priority"))).orElseThrow();
            String v = Data.str(pick.data(), "vendor");
            return Optional.of(new Source(v, Data.lng(pick.data(), "quotaBp") > 0 ? "QUOTA" : "ALLOWED", price(v, material, plant, date)));
        }
        return store().list(RecordStore.Query.of(MmAwardTypes.PRICECOND).status("ACTIVE").limit(1000)).stream().filter(x -> material.equals(Data.str(x.data(), "material")) && company.equals(x.companyCode()) && (Data.str(x.data(), "plant") == null || Data.str(x.data(), "plant").equals(plant)) && valid(x.data(), date))
                .min(java.util.Comparator.comparingLong(x -> Data.lng(x.data(), "unitPrice"))).map(x -> new Source(x.partnerId(), "PRICE_CONDITION", Data.lng(x.data(), "unitPrice")));
    }

    long price(String vendor, String material, String plant, LocalDate date) {
        Doc pc = priceCondition(vendor, material, plant, date);
        return pc == null ? 0 : Data.lng(pc.data(), "unitPrice");
    }

    static Map<String, Object> copy(Map<String, Object> m) { return new LinkedHashMap<>(m); }
}
