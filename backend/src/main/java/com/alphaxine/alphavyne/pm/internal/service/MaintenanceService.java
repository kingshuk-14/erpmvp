package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingApi;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.mm.api.ReservationApi;
import com.alphaxine.alphavyne.mm.api.StockApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Maintenance. Costs are booked when they occur and on the cost centre of the equipment: spare parts leave stock through MM and post to the ledger (goods issue to a cost
 * object, accounts from the determination rules) and to Controlling; labour is valued at the cost centre's activity price and goes to Controlling only (the payroll cost
 * is the ledger's business). Settlement closes the order once nothing is open.
 */
@Service
public class MaintenanceService {
    static final String SOURCE = "PM_ORDER";
    private final RecordStores stores;
    private final StockApi stock;
    private final PostingApi posting;
    private final CostingApi costing;
    private final OrgDirectory org;
    private final Clock clock;
    private final ConfigApi config;
    private final PmPlanning planning;
    private final ReservationApi reservations;

    public MaintenanceService(RecordStores stores, StockApi stock, PostingApi posting, CostingApi costing, OrgDirectory org, Clock clock, ConfigApi config, ReservationApi reservations) {
        this.reservations = reservations;
        this.stores = stores; this.stock = stock; this.posting = posting; this.costing = costing; this.org = org; this.clock = clock; this.config = config;
        this.planning = new PmPlanning(stores, config, clock);
    }

    public PmPlanning planning() { return planning; }

    /** Wave W4 (PM-R17): the shared holiday calendar for the planning rules; optional. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setHolidays(com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar h) { planning.setHolidays(h); }

    StockApi stockApi() { return stock; }

    CostingApi costingApi() { return costing; }

    private static final int METER_HISTORY_MAX = 400;

    /** Adds a dated reading to the equipment's meter history (kept for the usage rate); one entry per day, the highest reading of the day. */
    static void rememberReading(Map<String, Object> em, LocalDate day, long readingMilli) {
        List<Object> h = new ArrayList<>(em.get("meterHistory") instanceof List<?> l ? l : List.of());
        if (!h.isEmpty() && h.get(h.size() - 1) instanceof Map<?, ?> last && day.toString().equals(String.valueOf(last.get("date")))) h.remove(h.size() - 1);
        h.add(Data.mapOf("date", day.toString(), "readingMilli", readingMilli));
        while (h.size() > METER_HISTORY_MAX) h.remove(0);
        em.put("meterHistory", h);
    }

    RecordStore store() { return stores.of("pm"); }

    private Doc equipment(String number) { return store().find(PmDocTypes.EQUIPMENT, number).orElseThrow(() -> new PlatformException.Invalid("Equipment " + number + " does not exist.")); }

    // ---- equipment -------------------------------------------------------------------------------------------------------------------------

    public Doc equipmentBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        String parent = Data.str(d.data(), "parent");
        if (parent != null) {
            Set<String> seen = new HashSet<>();
            String cur = parent;
            while (cur != null) {
                if (cur.equals(d.number()) || !seen.add(cur)) { errors.add("The equipment hierarchy would contain a cycle."); break; }
                Optional<Doc> p = store().find(PmDocTypes.EQUIPMENT, cur);
                if (p.isEmpty()) { errors.add("Higher-level equipment " + cur + " does not exist."); break; }
                cur = Data.str(p.get().data(), "parent");
            }
        }
        String loc = Data.str(d.data(), "functionalLocation");
        if (loc != null) {
            Optional<Doc> fl = store().find(PmDocTypes.FUNCLOC, loc);
            if (fl.isEmpty()) errors.add("Functional location " + loc + " does not exist.");
            else {
                if (!"ACTIVE".equals(fl.get().status())) errors.add("Functional location " + loc + " is " + fl.get().status() + ".");
                if (!java.util.Objects.equals(Data.str(fl.get().data(), "plant"), Data.str(d.data(), "plant"))) errors.add("Functional location " + loc + " is in plant " + Data.str(fl.get().data(), "plant") + ", the equipment in " + Data.str(d.data(), "plant") + ".");
            }
        }
        if (Data.bool(d.data(), "calibrationRequired") && Data.lng(d.data(), "calibrationIntervalDays") <= 0) errors.add("An instrument that needs calibration needs a calibration interval in days.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (m.get("meterMilli") == null) m.put("meterMilli", 0L);
        return d.withData(m);
    }

    public Doc equipmentTransition(Doc d, String action, Map<String, Object> p) {
        if (!"record_meter".equals(action)) return d;
        long r = Qty.milli(p.get("reading"));
        if (r < Data.lng(d.data(), "meterMilli")) throw new PlatformException.Invalid("The reading " + Qty.text(r) + " is below the last reading " + Qty.text(Data.lng(d.data(), "meterMilli")) + ".");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        LocalDate day = Data.str(p, "date") == null ? LocalDate.now(clock) : LocalDate.parse(Data.str(p, "date"));
        if (day.isAfter(LocalDate.now(clock))) throw new PlatformException.Invalid("A meter reading cannot be dated in the future.");
        m.put("meterMilli", r); m.put("meterDate", day.toString()); rememberReading(m, day, r);
        return d.withData(m);
    }

    // ---- plan ------------------------------------------------------------------------------------------------------------------------------

    public Doc planBeforeSave(Doc d0) {
        Doc d = planning.applyStrategy(d0);
        List<String> errors = new ArrayList<>();
        equipment(Data.str(d.data(), "equipment"));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if ("CALENDAR".equals(Data.str(d.data(), "kind"))) {
            if (Data.lng(d.data(), "intervalDays") <= 0) errors.add("Give the interval in days.");
            if (Data.str(d.data(), "lastDoneDate") == null) errors.add("Give the date the task was last done (or the commissioning date).");
            if (errors.isEmpty()) m.put("nextDueDate", LocalDate.parse(Data.str(d.data(), "lastDoneDate")).plusDays(Data.lng(d.data(), "intervalDays")).toString());
        } else {
            long iv = d.data().get("intervalMeter") == null ? 0 : Qty.milli(d.data().get("intervalMeter"));
            if (iv <= 0) errors.add("Give the interval in meter units.");
            else m.put("nextDueMeterMilli", (d.data().get("lastDoneMeter") == null ? 0 : Qty.milli(d.data().get("lastDoneMeter"))) + iv);
        }
        for (Map<String, Object> l : Data.lines(d.data())) { if (Qty.milli(l.get("qty")) <= 0) errors.add("Spare part " + Data.str(l, "material") + ": quantity must be positive."); l.put("qtyMilli", Qty.milli(l.get("qty"))); }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        m.put("lines", Data.lines(d.data()));
        return d.withData(m);
    }

    boolean due(Doc plan, LocalDate asOf) {
        Doc eq = equipment(Data.str(plan.data(), "equipment"));
        if (!"ACTIVE".equals(eq.status())) return false;
        if ("CALENDAR".equals(Data.str(plan.data(), "kind"))) return !LocalDate.parse(Data.str(plan.data(), "nextDueDate")).isAfter(asOf);
        return Data.lng(eq.data(), "meterMilli") >= Data.lng(plan.data(), "nextDueMeterMilli");
    }

    /** Active plans that fall due on or before the date plus the horizon and have no maintenance order still open (the horizon takes meter plans by usage forecast). */
    public List<Doc> duePlans(LocalDate asOf, long horizonDays) {
        List<Doc> out = new ArrayList<>();
        for (Doc p : store().list(RecordStore.Query.of(PmDocTypes.PLAN).status("ACTIVE").limit(5000))) {
            if (planning.dueWithin(p, asOf, horizonDays).isEmpty()) continue;
            boolean open = store().list(RecordStore.Query.of(PmDocTypes.ORDER).data("plan", p.number()).limit(50)).stream().anyMatch(o -> List.of("CREATED", "RELEASED", "COMPLETED").contains(o.status()));
            if (!open) out.add(p);
        }
        return out;
    }

    /** Active plans that are due and have no maintenance order still open. */
    public List<Doc> duePlans(LocalDate asOf) {
        List<Doc> out = new ArrayList<>();
        for (Doc p : store().list(RecordStore.Query.of(PmDocTypes.PLAN).status("ACTIVE").limit(5000))) {
            if (!due(p, asOf)) continue;
            boolean open = store().list(RecordStore.Query.of(PmDocTypes.ORDER).data("plan", p.number()).limit(50)).stream().anyMatch(o -> List.of("CREATED", "RELEASED", "COMPLETED").contains(o.status()));
            if (!open) out.add(p);
        }
        return out;
    }

    // ---- notification ----------------------------------------------------------------------------------------------------------------------

    public Doc notificationBeforeSave(Doc d) { equipment(Data.str(d.data(), "equipment")); return d; }

    // ---- order -----------------------------------------------------------------------------------------------------------------------------

    public Doc orderBeforeSave(Doc d, boolean creating) {
        Doc eq = equipment(Data.str(d.data(), "equipment"));
        List<String> errors = new ArrayList<>();
        if (!"ACTIVE".equals(eq.status())) errors.add("Equipment " + eq.number() + " is out of service.");
        if (!Data.str(eq.data(), "companyCode").equals(Data.str(d.data(), "companyCode"))) errors.add("The equipment belongs to company code " + Data.str(eq.data(), "companyCode") + ".");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (!lines.isEmpty() && Data.str(d.data(), "storageLocation") == null) errors.add("Give the storage location the spares come from.");
        for (Map<String, Object> l : lines) {
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) errors.add("Spare part " + Data.str(l, "material") + ": quantity must be positive.");
            l.put("qtyMilli", q); if (l.get("issuedMilli") == null) l.put("issuedMilli", 0L);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("costCentre", Data.str(eq.data(), "costCentre"));
        List<Map<String, Object>> done = Data.lines(Data.mapOf("lines", m.get("checklistItems")));
        if (done.stream().noneMatch(i -> Data.bool(i, "done"))) {   // the checklist can be rewritten until a step is ticked
            List<Map<String, Object>> items = new ArrayList<>();
            String text = Data.str(d.data(), "checklist");
            if (text != null) for (String line : text.split("\\R")) if (!line.isBlank()) items.add(new LinkedHashMap<>(Data.mapOf("no", (long) items.size() + 1, "text", line.trim(), "done", false)));
            m.put("checklistItems", items);
        }
        if (creating) { m.put("partsValue", 0L); m.put("labourValue", 0L); m.put("labourMinutesMilli", 0L); m.put("postSeq", 0L); }
        return d.withData(m);
    }

    /** A phone that replays an entry made offline sends the same client reference; an entry already applied is not applied twice. */
    private static boolean replay(Doc d, Map<String, Object> p) {
        String ref = Data.str(p, "clientRef");
        return ref != null && d.data().get("clientRefs") instanceof List<?> l && l.contains(ref);
    }

    private static Doc remember(Doc d, Map<String, Object> p) {
        String ref = Data.str(p, "clientRef");
        if (ref == null) return d;
        List<Object> l = new ArrayList<>(d.data().get("clientRefs") instanceof List<?> x ? x : List.of());
        l.add(ref);
        return d.put("clientRefs", l);
    }

    private Doc tick(Doc d, Map<String, Object> p, String actor) {
        long no = Data.lng(p, "item");
        List<Map<String, Object>> items = Data.lines(Data.mapOf("lines", d.data().get("checklistItems")));
        Map<String, Object> it = items.stream().filter(i -> Data.lng(i, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("The order has no checklist step " + no + "."));
        boolean done = "YES".equals(Data.str(p, "done"));
        it.put("done", done); it.put("doneBy", done ? actor : null); it.put("doneAt", done ? java.time.Instant.now(clock).toString() : null); if (Data.str(p, "note") != null) it.put("note", Data.str(p, "note"));
        return d.put("checklistItems", items);
    }

    private Doc signOff(Doc d, Map<String, Object> p, String actor) {
        return d.put("signOff", Data.mapOf("name", Data.str(p, "name"), "by", actor, "at", java.time.Instant.now(clock).toString()));
    }

    public Doc orderTransition(Doc d, String action, Map<String, Object> p, String actor) {
        if (List.of("confirm_labour", "tick", "sign_off", "complete").contains(action) && replay(d, p)) return d;
        switch (action) {
            case "release": return reserveSpares(d, actor);
            case "issue_parts": return issue(d, actor);
            case "confirm_labour": return remember(labour(d, p, actor), p);
            case "tick": return remember(tick(d, p, actor), p);
            case "sign_off": return remember(signOff(d, p, actor), p);
            case "complete": releaseReservation(d, "Order completed", actor); return remember(complete(d, p), p);
            case "settle": return d.put("totalCost", Data.lng(d.data(), "partsValue") + Data.lng(d.data(), "labourValue")).put("settledBy", actor);
            case "cancel":
                if (Data.lng(d.data(), "partsValue") != 0 || Data.lng(d.data(), "labourMinutesMilli") != 0) throw new PlatformException.Conflict("Parts or labour were already booked on " + d.number() + "; complete and settle it instead.");
                releaseReservation(d, "Order cancelled", actor);
                return d;
            default: return d;
        }
    }

    /** MM-014: with pm.reservation.auto on, releasing the order earmarks its spare parts in Materials; stock already reserved elsewhere is not taken and the shortfall is shown on the order. */
    private Doc reserveSpares(Doc d, String actor) {
        if (reservations == null || !config.bool(PmModuleConfig.Keys.AUTO_RESERVE, Data.str(d.data(), "companyCode"))) return d;
        List<ReservationApi.Line> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (open > 0) lines.add(new ReservationApi.Line(Data.str(l, "material"), open));
        }
        if (lines.isEmpty()) return d;
        String planned = Data.str(d.data(), "plannedDate");
        ReservationApi.Reserved r = reservations.reserve(new ReservationApi.Request("MAINTENANCE_ORDER", d.number(), Data.str(d.data(), "companyCode"), Data.str(d.data(), "plant"), Data.str(d.data(), "storageLocation"),
                planned == null ? LocalDate.now(clock) : LocalDate.parse(planned), lines, "Spare parts of maintenance order " + d.number() + " (reserved automatically on release)"), actor);
        List<Object> shortfall = new ArrayList<>();
        for (ReservationApi.Line s : r.shortfall()) shortfall.add(Data.mapOf("material", s.material(), "qtyMilli", s.qtyMilli()));
        return d.put("reservation", r.number()).put("reservationShortfall", shortfall);
    }

    private void releaseReservation(Doc d, String reason, String actor) {
        if (reservations != null && d.data().get("reservation") != null) reservations.release("MAINTENANCE_ORDER", d.number(), reason, actor);
    }

    private String currency(String company) { return org.companyCurrency(company).orElseThrow(() -> new PlatformException.Invalid("Company " + company + " has no currency.")); }

    private Doc issue(Doc d, String actor) {
        List<Map<String, Object>> lines = Data.lines(d.data());
        String company = Data.str(d.data(), "companyCode"), plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), cc = Data.str(d.data(), "costCentre");
        List<String> errors = new ArrayList<>();
        for (Map<String, Object> l : lines) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (open > 0 && stock.availableIn(Data.str(l, "material"), plant, sloc) < open) errors.add(Data.str(l, "material") + ": " + Qty.text(stock.availableIn(Data.str(l, "material"), plant, sloc)) + " in stock, " + Qty.text(open) + " needed.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Long> byClass = new LinkedHashMap<>();
        long total = 0;
        for (Map<String, Object> l : lines) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (open <= 0) continue;
            String resv = reservations == null ? null : reservations.openReservation("MAINTENANCE_ORDER", d.number()).orElse(null);
            StockApi.Moved mv = stock.issue(Data.str(l, "material"), plant, sloc, open, d.number(), actor, resv);
            if (resv != null) reservations.consume(resv, Data.str(l, "material"), open, SOURCE, d.number(), actor);
            l.put("issuedMilli", Data.lng(l, "issuedMilli") + open); l.put("issuedValue", Data.lng(l, "issuedValue") + mv.value());
            byClass.merge(mv.valuationClass(), mv.value(), Long::sum); total += mv.value();
        }
        if (byClass.isEmpty()) throw new PlatformException.Invalid("All planned spare parts are already issued.");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        long seq = Data.lng(m, "postSeq") + 1; m.put("postSeq", seq);
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Spares for " + d.number() + " (" + cls + ")")); });
        String cur = currency(company);
        if (!items.isEmpty()) posting.post(new PostingRequest(BusinessEvents.GI_COST_OBJECT, company, LocalDate.now(clock), cur, "pm", SOURCE, d.number() + "/GI" + seq, null, "Spares issued to " + d.number(), d.number(), Map.of("plant", plant), items, List.of(), actor));
        if (total > 0) costing.record(new CostingApi.Actual(cc, company, LocalDate.now(clock), "MAINTENANCE_SPARES", total, cur, d.number(), "Spares for maintenance order " + d.number()), actor);
        m.put("partsValue", Data.lng(d.data(), "partsValue") + total); m.put("lines", lines);
        return d.withData(m);
    }

    private Doc labour(Doc d, Map<String, Object> p, String actor) {
        long minutes = Qty.milli(p.get("minutes"));
        if (minutes <= 0) throw new PlatformException.Invalid("Minutes worked must be positive.");
        String company = Data.str(d.data(), "companyCode"), cc = Data.str(d.data(), "costCentre");
        long value = BigDecimal.valueOf(costing.activityRatePerHour(cc)).multiply(BigDecimal.valueOf(minutes)).divide(BigDecimal.valueOf(60_000), 0, RoundingMode.HALF_UP).longValue();
        if (value > 0) costing.record(new CostingApi.Actual(cc, company, LocalDate.now(clock), "MAINTENANCE_LABOUR", value, currency(company), d.number(), "Labour on " + d.number() + (Data.str(p, "technician") == null ? "" : " by " + Data.str(p, "technician"))), actor);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("labourMinutesMilli", Data.lng(d.data(), "labourMinutesMilli") + minutes); m.put("labourValue", Data.lng(d.data(), "labourValue") + value);
        return d.withData(m);
    }

    private Doc complete(Doc d, Map<String, Object> p) {
        if (config.bool(PmModuleConfig.Keys.REQUIRE_CHECKLIST, null)) {
            long open = Data.lines(Data.mapOf("lines", d.data().get("checklistItems"))).stream().filter(i -> !Data.bool(i, "done")).count();
            if (open > 0) throw new PlatformException.Invalid(open + " checklist step(s) are not ticked; finish the checklist before completing the order (config " + PmModuleConfig.Keys.REQUIRE_CHECKLIST + ").");
        }
        if (config.bool(PmModuleConfig.Keys.REQUIRE_SIGNOFF, null) && d.data().get("signOff") == null) throw new PlatformException.Invalid("The work must be signed off before the order can be completed (config " + PmModuleConfig.Keys.REQUIRE_SIGNOFF + ").");
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("findings", Data.str(p, "findings")); m.put("completedOn", LocalDate.now(clock).toString()); m.put("completedAt", java.time.Instant.now(clock).toString());
        Doc eq = equipment(Data.str(d.data(), "equipment"));
        if (p.get("meter") != null) {
            long r = Qty.milli(p.get("meter"));
            if (r < Data.lng(eq.data(), "meterMilli")) throw new PlatformException.Invalid("The reading " + Qty.text(r) + " is below the equipment's last reading.");
            Map<String, Object> em = new LinkedHashMap<>(eq.data()); em.put("meterMilli", r); em.put("meterDate", LocalDate.now(clock).toString()); rememberReading(em, LocalDate.now(clock), r);
            store().update(eq.withData(em));
            eq = equipment(eq.number());
        }
        String plan = Data.str(d.data(), "plan");
        if (plan != null) {
            Doc pl = store().find(PmDocTypes.PLAN, plan).orElse(null);
            if (pl != null) {
                Map<String, Object> pm = planning.afterCall(pl);
                LocalDate today = LocalDate.now(clock);
                if ("CALENDAR".equals(Data.str(pl.data(), "kind"))) { pm.put("lastDoneDate", today.toString()); pm.put("nextDueDate", today.plusDays(Data.lng(pl.data(), "intervalDays")).toString()); }
                else { long cur = Data.lng(eq.data(), "meterMilli"); pm.put("lastDoneMeter", Qty.of(cur)); pm.put("nextDueMeterMilli", cur + Qty.milli(pl.data().get("intervalMeter"))); }
                store().update(pl.withData(pm));
            }
        }
        return d.withData(m);
    }

    /** Maintenance cost and breakdown count per equipment (orders that booked something), with the roll-up per cost centre. */
    public Map<String, Object> costs(String company) {
        Map<String, long[]> byEq = new TreeMap<>(), byCc = new TreeMap<>();
        for (Doc o : store().list(RecordStore.Query.of(PmDocTypes.ORDER).limit(20000))) {
            if ("CANCELLED".equals(o.status()) || (company != null && !company.isBlank() && !company.equals(Data.str(o.data(), "companyCode")))) continue;
            long[] v = byEq.computeIfAbsent(Data.str(o.data(), "equipment"), k -> new long[4]);
            v[0] += Data.lng(o.data(), "partsValue"); v[1] += Data.lng(o.data(), "labourValue"); v[2] += 1;
            if ("BREAKDOWN".equals(Data.str(o.data(), "type"))) v[3] += 1;
            long[] c = byCc.computeIfAbsent(Data.str(o.data(), "costCentre"), k -> new long[1]);
            c[0] += Data.lng(o.data(), "partsValue") + Data.lng(o.data(), "labourValue");
        }
        List<Object> rows = new ArrayList<>(), cc = new ArrayList<>();
        byEq.forEach((k, v) -> rows.add(Data.mapOf("equipment", k, "parts", v[0], "labour", v[1], "total", v[0] + v[1], "orders", v[2], "breakdowns", v[3])));
        byCc.forEach((k, v) -> cc.add(Data.mapOf("costCentre", k, "total", v[0])));
        return Data.mapOf("rows", rows, "byCostCentre", cc, "total", byEq.values().stream().mapToLong(v -> v[0] + v[1]).sum());
    }
}
