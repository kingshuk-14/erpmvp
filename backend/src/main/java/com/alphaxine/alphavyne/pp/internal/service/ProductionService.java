package com.alphaxine.alphavyne.pp.internal.service;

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
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.plm.api.PlmApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import com.alphaxine.alphavyne.qm.api.InspectionApi;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Production orders. Component issue debits work in progress at the issue value, confirmations debit it with activity (minutes at the cost-centre rate, credited to
 * activity absorption), receipts credit it with the value of the finished goods, settlement clears what is left to the production variance account and records the
 * variance against the standard in Controlling. Posting always goes through the determination rules; no account is named here.
 */
@Service
public class ProductionService {
    static final String SOURCE = "PP_PRODORDER";
    private final RecordStores stores;
    private final StockApi stock;
    private final PostingApi posting;
    private final CostingApi costing;
    private final PlmApi plm;
    private final OrgDirectory org;
    private final InspectionApi inspection;
    private final ConfigApi config;
    private final Clock clock;
    private final ReservationApi reservations;

    public ProductionService(RecordStores stores, StockApi stock, PostingApi posting, CostingApi costing, PlmApi plm, OrgDirectory org, InspectionApi inspection, ConfigApi config, Clock clock, ReservationApi reservations) {
        this.reservations = reservations;
        this.stores = stores; this.stock = stock; this.posting = posting; this.costing = costing; this.plm = plm; this.org = org; this.inspection = inspection; this.config = config; this.clock = clock;
    }

    private static BigDecimal bd(long v) { return BigDecimal.valueOf(v); }

    /** Validates the order and, on creation, copies the components from the released BOM and the operations from the released routing valid on the order date. */
    public Doc beforeSave(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        String company = Data.str(d.data(), "companyCode"), plant = Data.str(d.data(), "plant"), material = Data.str(d.data(), "material");
        long qty = Qty.milli(d.data().get("qty"));
        if (qty <= 0) errors.add("The quantity to produce must be positive.");
        Optional<String> cur = org.companyCurrency(company);
        if (cur.isPresent() && !cur.get().equals(d.currency())) errors.add("Currency must be the company currency " + cur.get() + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        LocalDate on = d.docDate() == null ? LocalDate.now(clock) : d.docDate();
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> lines = Data.lines(d.data());
        String mode = Data.str(d.data(), "mode") == null ? "MTS" : Data.str(d.data(), "mode"), type = Data.str(d.data(), "orderType") == null ? "STANDARD" : Data.str(d.data(), "orderType");
        m.put("mode", mode); m.put("orderType", type);
        if (!"MTS".equals(mode) && Data.str(d.data(), "salesOrder") == null && config.bool(PpModuleConfig.Keys.REQUIRE_SO, null))
            throw new PlatformException.Invalid("A " + mode + " order is made for a sales order; name it (configuration " + PpModuleConfig.Keys.REQUIRE_SO + ").");
        Doc parent = null;
        if ("REWORK".equals(type)) {
            parent = store().find(PpDocTypes.PRODORDER, Data.str(d.data(), "parentOrder") == null ? "" : Data.str(d.data(), "parentOrder")).orElseThrow(() -> new PlatformException.Invalid("A rework order names the production order it reworks."));
            if (!material.equals(Data.str(parent.data(), "material"))) errors.add("A rework order makes the same product as its parent order " + parent.number() + ".");
            if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        }
        PlmApi.BomView bom = "REWORK".equals(type) ? null : plm.releasedBom(material, plant, on).orElse(null);
        if (creating) {
            if ("CTO".equals(mode) && bom != null && !lines.isEmpty()) {
                // configure to order: the released BOM is the base; the entered lines add options or replace a BOM component
                java.util.Set<String> replaced = new java.util.HashSet<>();
                for (Map<String, Object> l : lines) if (Data.str(l, "replaces") != null) replaced.add(Data.str(l, "replaces"));
                List<Map<String, Object>> merged = new ArrayList<>();
                for (PlmApi.Component c : bom.components()) {
                    if (replaced.contains(c.material())) continue;
                    BigDecimal planned = bd(c.qtyMilli()).multiply(bd(qty)).divide(bd(bom.baseQtyMilli()), 12, RoundingMode.HALF_UP).multiply(BigDecimal.ONE.add(bd(c.scrapBp()).divide(bd(10000), 12, RoundingMode.HALF_UP)));
                    Map<String, Object> l = new LinkedHashMap<>();
                    l.put("component", c.material()); l.put("uom", c.uom()); l.put("qty", Qty.of(planned.setScale(0, RoundingMode.HALF_UP).longValue()));
                    merged.add(l);
                }
                for (Map<String, Object> l : lines) { l.put("option", true); merged.add(l); }
                lines = merged;
            }
            if (lines.isEmpty() && "ETO".equals(mode) && bom == null) {
                // engineer to order: components are entered by engineering before the order is engineered and released
            } else if (lines.isEmpty() && "REWORK".equals(type)) {
                // rework consumes no components by default
            } else if (lines.isEmpty()) {
                if (bom == null) throw new PlatformException.Invalid("Product " + material + " has no released bill of material in plant " + plant + " on " + on + "; release one in Product Lifecycle or enter the components.");
                for (PlmApi.Component c : bom.components()) {
                    BigDecimal planned = bd(c.qtyMilli()).multiply(bd(qty)).divide(bd(bom.baseQtyMilli()), 12, RoundingMode.HALF_UP).multiply(BigDecimal.ONE.add(bd(c.scrapBp()).divide(bd(10000), 12, RoundingMode.HALF_UP)));
                    Map<String, Object> l = new LinkedHashMap<>();
                    l.put("component", c.material()); l.put("uom", c.uom()); l.put("qty", Qty.of(planned.setScale(0, RoundingMode.HALF_UP).longValue()));
                    lines.add(l);
                }
            }
            if (bom != null) m.put("bom", bom.number());
            PlmApi.RoutingView rt = plm.releasedRouting(material, plant, on).orElse(null);
            List<Map<String, Object>> ops = new ArrayList<>();
            if (rt != null) {
                m.put("routing", rt.number());
                for (PlmApi.Operation o : rt.operations()) {
                    if (parent != null && o.no() < Data.lng(d.data(), "reworkFromOp")) continue;
                    Map<String, Object> op = new LinkedHashMap<>();
                    op.put("runMinutesMilli", o.runMinutesMilli()); op.put("setupMinutesMilli", o.setupMinutesMilli());
                    op.put("no", o.no()); op.put("workCentre", o.workCentre()); op.put("costCentre", o.costCentre()); op.put("description", o.description());
                    op.put("plannedMinutesMilli", o.setupMinutesMilli() + bd(o.runMinutesMilli()).multiply(bd(qty)).divide(bd(1000), 0, RoundingMode.HALF_UP).longValue());
                    op.put("confirmedMinutesMilli", 0L); op.put("activityValue", 0L);
                    ops.add(op);
                }
            }
            m.put("operations", ops);
            m.put("issuedValue", 0L); m.put("activityValue", 0L); m.put("receivedMilli", 0L); m.put("receivedValue", 0L); m.put("postSeq", 0L);
            m.put("scrapMilli", 0L); m.put("reworkMilli", 0L); m.put("defects", new ArrayList<>()); m.put("stepLog", new ArrayList<>());
        }
        for (Map<String, Object> l : lines) {
            long q = Qty.milli(l.get("qty"));
            if (q <= 0) errors.add("Component " + Data.str(l, "component") + ": the planned quantity must be positive.");
            l.put("qtyMilli", q);
            if (l.get("issuedMilli") == null) l.put("issuedMilli", 0L);
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        m.put("lines", lines); m.put("qtyMilli", qty);
        return d.withData(m);
    }

    private com.alphaxine.alphavyne.platform.common.records.RecordStore store() { return stores.of("pp"); }

    /** Orders that rework {@code parent}, with their status and quantity. */
    List<Doc> reworkOf(String parent) {
        List<Doc> out = new ArrayList<>();
        for (Doc o : store().list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PpDocTypes.PRODORDER).data("parentOrder", parent).limit(5000))) if (!"CANCELLED".equals(o.status())) out.add(o);
        return out;
    }

    /** The released work instruction steps for the product that apply to the operation. */
    List<Map<String, Object>> steps(String material, String plant, long operation) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc w : store().list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PpDocTypes.WORKINSTR).status("RELEASED").limit(5000))) {
            if (!material.equals(Data.str(w.data(), "material")) || !plant.equals(Data.str(w.data(), "plant"))) continue;
            for (Map<String, Object> l : Data.lines(w.data())) if (Data.lng(l, "operation") == operation) out.add(l);
        }
        return out;
    }

    private Doc recordStep(Doc d, Map<String, Object> p, String actor) {
        long op = Data.lng(p, "operation"), step = Data.lng(p, "step");
        Map<String, Object> def = steps(Data.str(d.data(), "material"), Data.str(d.data(), "plant"), op).stream().filter(l -> Data.lng(l, "step") == step).findFirst()
                .orElseThrow(() -> new PlatformException.Invalid("There is no step " + step + " for operation " + op + " in a released work instruction of " + Data.str(d.data(), "material") + "."));
        String type = Data.str(def, "type"), value = Data.str(p, "value");
        boolean ok;
        if ("MEASURE".equals(type)) {
            if (value == null) throw new PlatformException.Invalid("Step " + step + " is a measurement; enter the measured value.");
            BigDecimal v;
            try { v = new BigDecimal(value.trim().replace(',', '.')); } catch (NumberFormatException e) { throw new PlatformException.Invalid("Step " + step + ": '" + value + "' is not a number."); }
            ok = (def.get("min") == null || v.compareTo(new BigDecimal(String.valueOf(def.get("min")))) >= 0) && (def.get("max") == null || v.compareTo(new BigDecimal(String.valueOf(def.get("max")))) <= 0);
        } else ok = Boolean.TRUE.equals(p.get("done")) || "true".equalsIgnoreCase(String.valueOf(p.get("done")));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Object> log = new ArrayList<>();
        if (d.data().get("stepLog") instanceof List<?> x) for (Object o : x) if (!(o instanceof Map<?, ?> mo && Data.lng(Data.mapOf("v", mo.get("operation")), "v") == op && Data.lng(Data.mapOf("v", mo.get("step")), "v") == step)) log.add(o);
        log.add(Data.mapOf("operation", op, "step", step, "value", value == null ? "" : value, "ok", ok, "by", actor, "at", Instant.now(clock).toString()));
        m.put("stepLog", log);
        return d.withData(m);
    }

    private void requireSteps(Doc d, long operation) {
        if (!config.bool(PpModuleConfig.Keys.REQUIRE_STEPS, null)) return;
        List<String> missing = new ArrayList<>();
        for (Map<String, Object> def : steps(Data.str(d.data(), "material"), Data.str(d.data(), "plant"), operation)) {
            if (!Boolean.TRUE.equals(def.get("required"))) continue;
            long step = Data.lng(def, "step");
            boolean done = d.data().get("stepLog") instanceof List<?> x && x.stream().anyMatch(o -> o instanceof Map<?, ?> mo && Data.lng(Data.mapOf("v", mo.get("operation")), "v") == operation && Data.lng(Data.mapOf("v", mo.get("step")), "v") == step && Boolean.TRUE.equals(mo.get("ok")));
            if (!done) missing.add(String.valueOf(step));
        }
        if (!missing.isEmpty()) throw new PlatformException.Invalid("Operation " + operation + " cannot be confirmed: required work-instruction step(s) " + String.join(", ", missing) + " are not recorded as done and within limits.");
    }

    public Doc transition(Doc d, String action, Map<String, Object> p, String actor) {
        switch (action) {
            case "eng_release": return d.put("engineeredBy", actor);
            case "record_step": return recordStep(d, p, actor);
            case "release": if ("ETO".equals(Data.str(d.data(), "mode")) && Data.str(d.data(), "engineeredBy") == null) throw new PlatformException.Invalid("An engineer-to-order order needs its engineering released first.");
                if (Data.lines(d.data()).isEmpty() && Data.lng(d.data(), "qtyMilli") > 0 && ((List<?>) d.data().getOrDefault("operations", List.of())).isEmpty()) throw new PlatformException.Invalid("An order with neither components nor operations cannot be released."); return reserveComponents(d, actor);
            case "issue": return issue(d, p, actor);
            case "confirm": return confirm(d, p, actor);
            case "receive": return receive(d, p, actor);
            case "complete":
                releaseReservation(d, "Order completed technically", actor);
                for (Doc r : reworkOf(d.number())) if (!List.of("TECO", "SETTLED").contains(r.status())) throw new PlatformException.Conflict("Rework order " + r.number() + " of " + d.number() + " is still " + r.status() + "; finish it first.");
                if (Data.lng(d.data(), "receivedMilli") <= 0) throw new PlatformException.Invalid("Nothing has been received from this order; cancel it instead if it will not be produced.");
                return d.put("completedBy", actor);
            case "settle": return settle(d, actor);
            case "cancel":
                if ("REWORK".equals(Data.str(d.data(), "orderType"))) throw new PlatformException.Conflict("Rework order " + d.number() + " cannot be cancelled; the defective quantity is waiting on it.");
                if (Data.lng(d.data(), "issuedValue") != 0 || Data.lng(d.data(), "activityValue") != 0 || Data.lng(d.data(), "receivedMilli") != 0 || Data.lines(d.data()).stream().anyMatch(l -> Data.lng(l, "issuedMilli") != 0))
                    throw new PlatformException.Conflict("Goods or activity were already booked on " + d.number() + "; complete and settle it instead of cancelling.");
                releaseReservation(d, "Order cancelled", actor);
                return d;
            default: return d;
        }
    }

    /** MM-014: with pp.reservation.auto on, releasing the order earmarks its open component quantities in Materials (stock not already reserved elsewhere; the rest is shown as shortfall). */
    private Doc reserveComponents(Doc d, String actor) {
        if (reservations == null || !config.bool(PpModuleConfig.Keys.AUTO_RESERVE, d.companyCode())) return d;
        List<ReservationApi.Line> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (open > 0) lines.add(new ReservationApi.Line(Data.str(l, "component"), open));
        }
        if (lines.isEmpty()) return d;
        String due = Data.str(d.data(), "dueDate") != null ? Data.str(d.data(), "dueDate") : Data.str(d.data(), "docDate");
        LocalDate required = due == null ? LocalDate.now(clock) : LocalDate.parse(due);
        ReservationApi.Reserved r = reservations.reserve(new ReservationApi.Request("PRODUCTION_ORDER", d.number(), d.companyCode(), Data.str(d.data(), "plant"), Data.str(d.data(), "storageLocation"), required, lines,
                "Components of production order " + d.number() + " (reserved automatically on release)"), actor);
        Doc out = d.put("reservation", r.number());
        List<Object> shortfall = new ArrayList<>();
        for (ReservationApi.Line s : r.shortfall()) shortfall.add(Data.mapOf("component", s.material(), "qtyMilli", s.qtyMilli()));
        return out.put("reservationShortfall", shortfall);
    }

    private void releaseReservation(Doc d, String reason, String actor) {
        if (reservations != null && d.data().get("reservation") != null) reservations.release("PRODUCTION_ORDER", d.number(), reason, actor);
    }

    private String nextSource(Map<String, Object> m, Doc d, String tag) {
        long n = Data.lng(m, "postSeq") + 1; m.put("postSeq", n);
        return d.number() + "/" + tag + n;
    }

    private Doc issue(Doc d, Map<String, Object> p, String actor) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> lines = Data.lines(d.data());
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation"), only = Data.str(p, "component");
        List<String> errors = new ArrayList<>();
        if (only != null && lines.stream().noneMatch(l -> only.equals(Data.str(l, "component")))) {
            if (config.bool(PpModuleConfig.Keys.BLOCK_UNPLANNED, null)) throw new PlatformException.Invalid("Component " + only + " is not on this production order (configuration " + PpModuleConfig.Keys.BLOCK_UNPLANNED + ").");
            Map<String, Object> l = new LinkedHashMap<>(); l.put("component", only); l.put("qty", Qty.of(0)); l.put("qtyMilli", 0L); l.put("issuedMilli", 0L); l.put("unplanned", true); lines.add(l);
        }
        Map<String, Long> byClass = new LinkedHashMap<>();
        long total = 0;
        for (Map<String, Object> l : lines) {
            String c = Data.str(l, "component");
            if (only != null && !only.equals(c)) continue;
            long q = only != null && p.get("qty") != null ? Qty.milli(p.get("qty")) : Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (q <= 0) { if (only != null) errors.add("Nothing is left to issue for " + c + "; enter a quantity to issue more."); continue; }
            long avail = stock.availableIn(c, plant, sloc);
            if (avail < q) { errors.add(c + ": " + Qty.text(avail) + " in stock at " + plant + "/" + sloc + ", " + Qty.text(q) + " needed."); continue; }
            String resv = reservations == null ? null : reservations.openReservation("PRODUCTION_ORDER", d.number()).orElse(null);
            StockApi.Moved mv = stock.issue(c, plant, sloc, q, d.number(), actor, resv);
            if (resv != null) reservations.consume(resv, c, q, SOURCE, d.number(), actor);
            l.put("issuedMilli", Data.lng(l, "issuedMilli") + q); l.put("issuedValue", Data.lng(l, "issuedValue") + mv.value());
            byClass.merge(mv.valuationClass(), mv.value(), Long::sum); total += mv.value();
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (byClass.isEmpty()) throw new PlatformException.Invalid("There is nothing to issue.");
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Components to " + d.number() + " (" + cls + ")")); });
        String src = nextSource(m, d, "GI");
        if (!items.isEmpty()) posting.post(new PostingRequest(BusinessEvents.GI_PRODUCTION, d.companyCode(), LocalDate.now(clock), d.currency(), "pp", SOURCE, src, null, "Component issue " + d.number(), d.number(), Map.of("plant", plant), items, List.of(), actor));
        m.put("issuedValue", Data.lng(d.data(), "issuedValue") + total); m.put("lines", lines);
        return d.withData(m);
    }

    private Doc confirm(Doc d, Map<String, Object> p, String actor) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> ops = new ArrayList<>();
        if (m.get("operations") instanceof List<?> src) for (Object o : src) { @SuppressWarnings("unchecked") Map<String, Object> mo = (Map<String, Object>) o; ops.add(new LinkedHashMap<>(mo)); }
        long no = Data.lng(p, "operation");
        Map<String, Object> op = ops.stream().filter(o -> Data.lng(o, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("Operation " + no + " is not on this order's routing."));
        long minutes = Qty.milli(p.get("minutes"));
        if (minutes <= 0) throw new PlatformException.Invalid("Minutes worked must be positive.");
        requireSteps(d, no);
        if (inspection != null) { List<String> holds = inspection.visionHolds(d.number(), String.valueOf(no)); if (!holds.isEmpty()) throw new PlatformException.Invalid(holds); }
        long produced = p.get("qty") == null ? 0 : Qty.milli(p.get("qty"));
        long scrap = p.get("scrap") == null ? 0 : Qty.milli(p.get("scrap"));
        if (scrap < 0) throw new PlatformException.Invalid("Scrap cannot be negative.");
        if (scrap > produced) throw new PlatformException.Invalid("Scrap " + Qty.text(scrap) + " is more than the quantity produced " + Qty.text(produced) + " (give the quantity produced including scrap).");
        List<Object> clog = new ArrayList<>(op.get("log") instanceof List<?> x ? x : List.of());
        clog.add(Data.mapOf("date", LocalDate.now(clock).toString(), "minutesMilli", minutes, "qtyMilli", produced, "scrapMilli", scrap, "scrapReason", Data.str(p, "scrapReason"), "by", actor));
        op.put("log", clog);
        op.put("producedMilli", Data.lng(op, "producedMilli") + produced); op.put("scrapConfirmedMilli", Data.lng(op, "scrapConfirmedMilli") + scrap);
        String cc = Data.str(op, "costCentre");
        long rate = cc == null ? 0 : costing.activityRatePerHour(cc);
        long value = bd(rate).multiply(bd(minutes)).divide(bd(60_000), 0, RoundingMode.HALF_UP).longValue();
        op.put("confirmedMinutesMilli", Data.lng(op, "confirmedMinutesMilli") + minutes); op.put("activityValue", Data.lng(op, "activityValue") + value);
        if (value > 0) {
            String src = nextSource(m, d, "AC");
            posting.post(new PostingRequest(BusinessEvents.PRODUCTION_ACTIVITY, d.companyCode(), LocalDate.now(clock), d.currency(), "pp", SOURCE, src, null, "Activity " + d.number() + " operation " + no, d.number(), Map.of("plant", Data.str(d.data(), "plant")),
                    List.of(new PostingRequest.Item("VALUE", value, Map.of(), Data.str(op, "description"))), List.of(), actor));
            costing.record(new CostingApi.Actual(cc, d.companyCode(), LocalDate.now(clock), "PRODUCTION_ACTIVITY", -value, d.currency(), d.number(), "Activity absorbed by " + d.number() + " operation " + no), actor);
        }
        m.put("activityValue", Data.lng(d.data(), "activityValue") + value); m.put("operations", ops);
        // QM-002: an active in-process inspection plan for this operation opens a lot at the first confirmation (once per operation)
        if (inspection != null && Data.str(op, "inspectionLot") == null) {
            long lotQty = produced > 0 ? produced : Data.lng(d.data(), "qtyMilli");
            inspection.createStepLot(Data.str(d.data(), "material"), Data.str(d.data(), "plant"), String.valueOf(no), d.number() + "/" + no, lotQty, actor).ifPresent(lot -> op.put("inspectionLot", lot));
        }
        return d.withData(m);
    }

    private Doc receive(Doc d, Map<String, Object> p, String actor) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        long ordered = Data.lng(d.data(), "qtyMilli"), got = Data.lng(d.data(), "receivedMilli"), q = Qty.milli(p.get("qty"));
        if (q <= 0) throw new PlatformException.Invalid("The quantity received must be positive.");
        long reworkQty = 0;
        for (Doc r : reworkOf(d.number())) reworkQty += Data.lng(r.data(), "qtyMilli");
        ordered = ordered - Data.lng(d.data(), "scrapMilli") - reworkQty;
        long tol = bd(ordered).multiply(bd(config.number(PpModuleConfig.Keys.OVERDELIVERY_BP, null))).divide(bd(10000), 0, RoundingMode.DOWN).longValue();
        if (got + q > ordered + tol) throw new PlatformException.Invalid("Ordered " + Qty.text(ordered) + ", already received " + Qty.text(got) + ", this receipt " + Qty.text(q) + ": more than the order quantity (configuration " + PpModuleConfig.Keys.OVERDELIVERY_BP + ").");
        long wip = Data.lng(d.data(), "issuedValue") + Data.lng(d.data(), "activityValue");
        long target = got + q >= ordered ? wip : bd(wip).multiply(bd(got + q)).divide(bd(ordered), 0, RoundingMode.HALF_UP).longValue();
        long value = Math.max(0, target - Data.lng(d.data(), "receivedWipShare"));
        String material = Data.str(d.data(), "material"), plant = Data.str(d.data(), "plant");
        StockApi.Moved mv = stock.receive(material, plant, Data.str(d.data(), "storageLocation"), q, value, "PRODUCTION_RECEIPT", d.number(), actor);
        String src = nextSource(m, d, "GR");
        if (mv.value() != 0) posting.post(new PostingRequest(BusinessEvents.GR_PRODUCTION, d.companyCode(), LocalDate.now(clock), d.currency(), "pp", SOURCE, src, null, "Production receipt " + d.number(), d.number(), Map.of("plant", plant),
                List.of(new PostingRequest.Item("VALUE", mv.value(), Map.of("materialGroup", mv.valuationClass()), "Finished goods " + material)), List.of(), actor));
        m.put("receivedMilli", got + q); m.put("receivedValue", Data.lng(d.data(), "receivedValue") + mv.value()); m.put("receivedWipShare", Data.lng(d.data(), "receivedWipShare") + value);
        Optional<String> lot = inspection.createLot(material, plant, "PRODUCTION", d.number(), q, actor);
        if (lot.isPresent()) {
            List<Object> lots = new ArrayList<>(d.data().get("inspectionLots") instanceof List<?> x ? x : List.of()); lots.add(lot.get()); m.put("inspectionLots", lots);
        }
        return d.withData(m);
    }

    /** Clears work in progress: what remains (issued material plus activity less the value received) goes to the production variance account, and Controlling records the variance against the standard cost. */
    private Doc settle(Doc d, String actor) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        long mat = Data.lng(d.data(), "issuedValue"), act = Data.lng(d.data(), "activityValue"), recv = Data.lng(d.data(), "receivedValue");
        long wip = mat + act - recv;
        if (wip != 0) {
            String comp = wip > 0 ? "VAR_DR" : "VAR_CR";
            posting.post(new PostingRequest(BusinessEvents.PRODUCTION_VARIANCE, d.companyCode(), LocalDate.now(clock), d.currency(), "pp", SOURCE, d.number() + "/SETTLE", null, "Settlement " + d.number(), d.number(), Map.of("plant", Data.str(d.data(), "plant")),
                    List.of(new PostingRequest.Item(comp, Math.abs(wip), Map.of(), "Variance " + d.number())), List.of(), actor));
        }
        List<CostingApi.ComponentActual> comps = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(d.data())) comps.add(new CostingApi.ComponentActual(Data.str(l, "component"), Data.lng(l, "issuedMilli"), Data.lng(l, "issuedValue")));
        List<CostingApi.OperationActual> ops = new ArrayList<>();
        if (d.data().get("operations") instanceof List<?> ol) for (Object o : ol) if (o instanceof Map<?, ?> om) {
            @SuppressWarnings("unchecked") Map<String, Object> op = (Map<String, Object>) om;
            if (Data.str(op, "costCentre") != null) ops.add(new CostingApi.OperationActual(Data.str(op, "costCentre"), Data.lng(op, "confirmedMinutesMilli"), Data.lng(op, "activityValue")));
        }
        CostingApi.SettlementResult r = costing.settleOrder(new CostingApi.Settlement(d.number(), d.companyCode(), Data.str(d.data(), "material"), Data.str(d.data(), "plant"), Data.lng(d.data(), "receivedMilli"), mat, act, LocalDate.now(clock), d.currency(), comps, ops), actor);
        m.put("settlement", r.document()); m.put("wipCleared", wip); m.put("materialVariance", r.materialVariance()); m.put("activityVariance", r.activityVariance()); m.put("hadStandard", r.hadStandard());
        return d.withData(m);
    }

    /** Yield per operation from the confirmations (good = produced less scrap) and the rolled throughput yield (the product of the operation yields), in basis points; null where nothing was reported. */
    public static Map<String, Object> yield(Doc order) {
        List<Object> rows = new ArrayList<>();
        java.math.BigDecimal rolled = null;
        long produced = 0, scrap = 0;
        if (order.data().get("operations") instanceof List<?> ops) for (Object o : ops) if (o instanceof Map<?, ?> op) {
            long pr = Data.lng(Data.mapOf("v", op.get("producedMilli")), "v"), sc = Data.lng(Data.mapOf("v", op.get("scrapConfirmedMilli")), "v");
            Long yb = pr > 0 ? Math.round((pr - sc) * 10_000.0 / pr) : null;
            if (yb != null) rolled = (rolled == null ? BigDecimal.ONE : rolled).multiply(BigDecimal.valueOf(yb)).divide(BigDecimal.valueOf(10_000), 8, RoundingMode.HALF_UP);
            produced += pr; scrap += sc;
            rows.add(Data.mapOf("operation", op.get("no"), "description", op.get("description"), "workCentre", op.get("workCentre"), "producedMilli", pr, "scrapMilli", sc, "goodMilli", pr - sc, "yieldBp", yb));
        }
        return Data.mapOf("order", order.number(), "rows", rows, "producedMilli", produced, "scrapMilli", scrap, "throughputYieldBp", rolled == null ? null : rolled.multiply(BigDecimal.valueOf(10_000)).setScale(0, RoundingMode.HALF_UP).longValue());
    }
}
