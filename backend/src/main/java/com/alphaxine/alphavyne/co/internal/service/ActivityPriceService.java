package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.ActivityPriceApi;
import com.alphaxine.alphavyne.co.api.CoB1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * Activity types and prices (CO-015) and the consumption record (CO-019). A price row (reference kind ACTIVITY_TYPE) names the service cost centre and a validity period, so a price change is a new row and history
 * is never rewritten. MANUAL rows carry the price per hour. PLAN rows compute it: the planned cost of the cost centre (approved plan of the year, optionally one version and a cost element range) divided by the planned
 * hours, rounded half up to a minor unit; without an approved plan or planned hours the price is refused. Two rows valid on the same day for the same type, cost centre and company are ambiguous and refused.
 * {@link #analysis} compares the planned price with the actual price (actual primary cost of the cost centre over the hours consumed) and reports the under- or over-absorption; {@link #propose} lists the PLAN prices
 * a plan would give, changing nothing.
 */
@Service
public class ActivityPriceService implements ActivityPriceApi {
    public static final String ALLOCATION_ELEMENT = "ACTIVITY_ALLOCATION";
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final OrgDirectory org;

    public ActivityPriceService(RecordStores stores, NumberingApi numbering, OrgDirectory org) { this.stores = stores; this.numbering = numbering; this.org = org; }

    private RecordStore store() { return stores.of("co"); }

    private static LocalDate d(Doc r, String f) { String s = Data.str(r.data(), f); return s == null ? null : LocalDate.parse(s); }

    private List<Doc> rows(String company, String costCentre, String type, LocalDate on) {
        List<Doc> hits = new ArrayList<>();
        for (Doc x : store().list(RecordStore.Query.of("ref." + CoB1.ACTIVITY_TYPE).status("ACTIVE").limit(10000))) {
            if (!type.equalsIgnoreCase(Data.str(x.data(), "activityType"))) continue;
            if (!costCentre.equals(Data.str(x.data(), "costCentre"))) continue;
            String c = Data.str(x.data(), "companyCode");
            if (c != null && !c.equals(company)) continue;
            LocalDate from = d(x, "validFrom"), to = d(x, "validTo");
            if ((from != null && on.isBefore(from)) || (to != null && on.isAfter(to))) continue;
            hits.add(x);
        }
        return hits;
    }

    @Override
    public Price price(String companyCode, String costCentre, String activityType, LocalDate on) {
        if (activityType == null || activityType.isBlank()) throw new PlatformException.Invalid("Name the activity type.");
        List<Doc> hits = rows(companyCode, costCentre, activityType, on);
        if (hits.isEmpty()) throw new PlatformException.Invalid("Activity type " + activityType + " has no price for cost centre " + costCentre + " on " + on + " (Admin Console, Controlling, Activity types).");
        if (hits.size() > 1) { hits.sort(java.util.Comparator.comparing(Doc::number)); throw new PlatformException.Invalid("Activity prices " + hits.get(0).number() + " and " + hits.get(1).number() + " both cover " + activityType + " on " + on + "."); }
        Doc r = hits.get(0);
        String currency = org.companyCurrency(companyCode).orElse("INR");
        if ("PLAN".equals(Data.str(r.data(), "method"))) {
            Long p = planPrice(companyCode, r);
            return new Price(activityType, costCentre, p, currency, "PLAN", r.number());
        }
        long p = Data.lng(r.data(), "pricePerHour");
        if (p <= 0) throw new PlatformException.Invalid("Activity price " + r.number() + " has no price per hour.");
        return new Price(activityType, costCentre, p, currency, "MANUAL", r.number());
    }

    private long plannedCost(String company, Doc r) {
        String year = Data.str(r.data(), "planYear"), version = Data.str(r.data(), "planVersion"), from = Data.str(r.data(), "elementFrom"), to = Data.str(r.data(), "elementTo"), cc = Data.str(r.data(), "costCentre");
        if (year == null) throw new PlatformException.Invalid("Activity price " + r.number() + " (PLAN) needs the plan year.");
        List<Doc> plans = new ArrayList<>();
        for (Doc p : store().list(RecordStore.Query.of(CoDocTypes.PLAN).status("APPROVED").company(company).limit(1000))) {
            if (!year.equals(Data.str(p.data(), "year")) && !year.equals(String.valueOf(Data.lng(p.data(), "year")))) continue;
            if (version != null && !version.equals(Data.str(p.data(), "version"))) continue;
            if ("FORECAST".equalsIgnoreCase(Data.str(p.data(), "planKind"))) continue;
            plans.add(p);
        }
        if (plans.isEmpty()) throw new PlatformException.Invalid("Activity price " + r.number() + " (PLAN): no approved plan for " + year + (version == null ? "" : " version " + version) + ".");
        if (plans.size() > 1 && version == null) throw new PlatformException.Invalid("Activity price " + r.number() + " (PLAN): several approved plans for " + year + "; name the plan version.");
        long sum = 0;
        for (Map<String, Object> l : Data.lines(plans.get(0).data())) {
            if (!cc.equals(Data.str(l, "costCentre"))) continue;
            String ce = Data.str(l, "costElement");
            if (from != null && ce.compareTo(from) < 0) continue;
            if (to != null && ce.compareTo(to) > 0) continue;
            sum += Data.lng(l, "total");
        }
        return sum;
    }

    private Long planPrice(String company, Doc r) {
        long hours = Data.lng(r.data(), "planHours");
        if (hours <= 0) throw new PlatformException.Invalid("Activity price " + r.number() + " (PLAN) needs the planned hours.");
        long cost = plannedCost(company, r);
        if (cost <= 0) throw new PlatformException.Invalid("Activity price " + r.number() + " (PLAN): the approved plan has no cost for cost centre " + Data.str(r.data(), "costCentre") + ".");
        return BigDecimal.valueOf(cost).divide(BigDecimal.valueOf(hours), 0, RoundingMode.HALF_UP).longValueExact();
    }

    @Override
    public void recordConsumption(Consumption c, String actor) {
        if (c.amount() == 0 && c.qtyMilli() == 0) return;
        Instant at = Instant.now();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("companyCode", c.companyCode()); m.put("costCentre", c.costCentre()); m.put("activityType", c.activityType()); m.put("usageDate", c.date().toString()); m.put("qtyMilli", c.qtyMilli()); m.put("amount", c.amount());
        m.put("currency", c.currency()); m.put("source", c.source()); if (c.receiver() != null) m.put("receiver", c.receiver());
        store().insert(new Doc(0, CoB1.ACT_USAGE, numbering.next("CO_" + CoB1.ACT_USAGE, "*", 0), c.companyCode(), "POSTED", null, c.date(), c.currency(), c.amount(), m, actor, at, actor, at, 0));
    }

    @Override
    public void reverseConsumption(String source, String actor) {
        for (Doc u : store().list(RecordStore.Query.of(CoB1.ACT_USAGE).data("source", source).status("POSTED").limit(100000))) store().update(u.withStatus("REVERSED").put("reversedBy", actor));
    }

    /** Planned against actual price per activity row for a year (the rows valid on 1 July of the year are listed; a year with a price change shows both rows). */
    public Map<String, Object> analysis(String company, int year) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of("ref." + CoB1.ACTIVITY_TYPE).status("ACTIVE").limit(10000))) {
            String c = Data.str(r.data(), "companyCode");
            if (c != null && !c.equals(company)) continue;
            LocalDate from = d(r, "validFrom"), to = d(r, "validTo");
            if ((from != null && from.getYear() > year) || (to != null && to.getYear() < year)) continue;
            String cc = Data.str(r.data(), "costCentre"), type = Data.str(r.data(), "activityType");
            Long planned = null; String problem = null;
            try { planned = "PLAN".equals(Data.str(r.data(), "method")) ? planPrice(company, r) : Data.lng(r.data(), "pricePerHour"); } catch (PlatformException.Invalid e) { problem = e.getMessage(); }
            long qty = 0, allocated = 0;
            for (Doc u : store().list(RecordStore.Query.of(CoB1.ACT_USAGE).company(company).status("POSTED").data("activityType", type).limit(200000)))
                if (cc.equals(Data.str(u.data(), "costCentre")) && u.docDate().getYear() == year) { qty += Data.lng(u.data(), "qtyMilli"); allocated += u.amount(); }
            long actualCost = 0;
            for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").data("costCentre", cc).limit(500000)))
                if (a.docDate().getYear() == year && a.amount() > 0 && !ALLOCATION_ELEMENT.equals(Data.str(a.data(), "costElement"))) actualCost += a.amount();
            Long actualPrice = qty == 0 ? null : BigDecimal.valueOf(actualCost).multiply(BigDecimal.valueOf(1000)).divide(BigDecimal.valueOf(qty), 0, RoundingMode.HALF_UP).longValueExact();
            out.add(Data.mapOf("activityType", type, "row", r.number(), "costCentre", cc, "method", Data.str(r.data(), "method"), "plannedPrice", planned, "problem", problem, "consumedMilli", qty, "allocated", allocated, "actualCost", actualCost,
                    "actualPrice", actualPrice, "absorptionDifference", allocated - actualCost));
        }
        return Data.mapOf("company", company, "year", year, "rows", out,
                "note", "Actual price = positive actual cost of the cost centre in the year (allocations out excluded) per hour consumed; absorption difference = allocated at the planned price less actual cost (positive: over-absorbed). Nothing is posted.");
    }

    /** PLAN prices that the approved plans give today, to be copied into price rows by hand; changes nothing. */
    public List<Map<String, Object>> propose(String company) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of("ref." + CoB1.ACTIVITY_TYPE).status("ACTIVE").limit(10000))) {
            if (!"PLAN".equals(Data.str(r.data(), "method"))) continue;
            String c = Data.str(r.data(), "companyCode");
            if (c != null && !c.equals(company)) continue;
            try { out.add(Data.mapOf("row", r.number(), "costCentre", Data.str(r.data(), "costCentre"), "plannedCost", plannedCost(company, r), "planHours", Data.lng(r.data(), "planHours"), "pricePerHour", planPrice(company, r))); }
            catch (PlatformException.Invalid e) { out.add(Data.mapOf("row", r.number(), "costCentre", Data.str(r.data(), "costCentre"), "problem", e.getMessage())); }
        }
        return out;
    }
}
