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

    /**
     * Production version (gap wave 4, pp.prodversion.enabled): the active version of the product in the plant whose lot-size range and validity contain the order. No version for the product = the
     * BOM and routing valid on the date, as before; versions that exist but none fits, or several fit, refuse the order (fail closed).
     */
    private Optional<Doc> productionVersion(String material, String plant, long qtyMilli, LocalDate on) {
        if (!config.bool(PpModuleConfig.Keys.PRODVERSION, null)) return Optional.empty();
        List<Doc> mine = new ArrayList<>(), fit = new ArrayList<>();
        for (Doc v : stores.of("pp").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of("ref." + PpDocTypes.PRODVERSION).status("ACTIVE").limit(20000))) {
            if (!material.equals(Data.str(v.data(), "material")) || !plant.equals(Data.str(v.data(), "plant"))) continue;
            mine.add(v);
            var d = v.data();
            boolean lot = (d.get("lotFrom") == null || qtyMilli >= Qty.milli(d.get("lotFrom"))) && (d.get("lotTo") == null || qtyMilli <= Qty.milli(d.get("lotTo")));
            boolean valid = (Data.str(d, "validFrom") == null || !LocalDate.parse(Data.str(d, "validFrom")).isAfter(on)) && (Data.str(d, "validTo") == null || !LocalDate.parse(Data.str(d, "validTo")).isBefore(on));
            if (lot && valid) fit.add(v);
        }
        if (mine.isEmpty()) return Optional.empty();
        if (fit.isEmpty()) throw new PlatformException.Invalid("Product " + material + " has production versions in plant " + plant + " but none fits a lot of " + Qty.text(qtyMilli) + " on " + on + ".");
        if (fit.size() > 1) throw new PlatformException.Invalid("Production versions " + fit.stream().map(Doc::number).sorted().toList() + " all fit a lot of " + Qty.text(qtyMilli) + " on " + on + "; narrow their lot-size ranges or validity.");
        return Optional.of(fit.get(0));
    }

    /** Component availability check at release (gap wave 4, pp.release.check_mode OFF, WARN or BLOCK). */
    private Doc availabilityCheck(Doc d) {
        String mode = config.string(PpModuleConfig.Keys.RELEASE_CHECK, null);
        if (mode == null || mode.isBlank() || "OFF".equalsIgnoreCase(mode.trim())) return d;
        String plant = Data.str(d.data(), "plant");
        java.util.Map<String, Long> need = new java.util.LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            long open = Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (open > 0) need.merge(Data.str(l, "component"), open, Long::sum);
        }
        List<Object> short_ = new ArrayList<>();
        for (var e : need.entrySet()) {
            long have = stock.available(e.getKey(), plant);
            if (have < e.getValue()) short_.add(Data.mapOf("component", e.getKey(), "requiredMilli", e.getValue(), "availableMilli", Math.max(0, have), "shortMilli", e.getValue() - Math.max(0, have)));
        }
        if (short_.isEmpty()) return d.put("availabilityShortages", new ArrayList<>());
        if (!"WARN".equalsIgnoreCase(mode.trim())) {
            List<String> names = new ArrayList<>();
            for (Object o : short_) names.add(String.valueOf(((Map<?, ?>) o).get("component")));
            throw new PlatformException.Invalid("Order " + d.number() + " cannot be released: component(s) " + String.join(", ", names) + " are not available in plant " + plant + " (configuration " + PpModuleConfig.Keys.RELEASE_CHECK + " = BLOCK; WARN shows the shortage and releases).");
        }
        return d.put("availabilityShortages", short_);
    }

    /** Delivery-complete flag and under-delivery tolerance (gap wave 4, pp.receipt.delivery_complete_enabled). */
    private Doc receiveW4(Doc d, Map<String, Object> p, String actor) {
        if (!config.bool(PpModuleConfig.Keys.DELIVERY_COMPLETE, d.companyCode())) {
            if (p.get("deliveryComplete") != null) throw new PlatformException.Invalid("Marking a delivery complete is switched off (configuration " + PpModuleConfig.Keys.DELIVERY_COMPLETE + ").");
            return receive(d, p, actor);
        }
        if (Data.bool(d.data(), "deliveryComplete")) throw new PlatformException.Conflict("The delivery of " + d.number() + " was marked complete; nothing more can be received.");
        Doc after = receive(d, p, actor);
        if (Data.bool(p, "deliveryComplete")) {
            long ordered = netOrdered(d), got = Data.lng(after.data(), "receivedMilli");
            long min = ordered - bd(ordered).multiply(bd(Math.max(0, config.number(PpModuleConfig.Keys.UNDERDELIVERY_BP, d.companyCode())))).divide(bd(10000), 0, RoundingMode.DOWN).longValue();
            if (got < min) throw new PlatformException.Invalid("Received " + Qty.text(got) + " of " + Qty.text(ordered) + ": below the under-delivery tolerance (minimum " + Qty.text(min) + "), so the delivery cannot be marked complete.");
            after = after.put("deliveryComplete", true);
        }
        return after;
    }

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
        Optional<Doc> pver = creating && !"REWORK".equals(type) ? productionVersion(material, plant, qty, on) : Optional.empty();
        PlmApi.BomView bom = "REWORK".equals(type) ? null : pver.isPresent() && Data.str(pver.get().data(), "bom") != null ? plm.bomByNumber(Data.str(pver.get().data(), "bom")).orElseThrow(() -> new PlatformException.Invalid("Production version " + pver.get().number() + " names bill of material " + Data.str(pver.get().data(), "bom") + ", which is not released."))
                : plm.releasedBom(material, plant, on).orElse(null);
        if (pver.isPresent()) m.put("productionVersion", pver.get().number());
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
            PlmApi.RoutingView rt = pver.isPresent() && Data.str(pver.get().data(), "routing") != null ? plm.routingByNumber(Data.str(pver.get().data(), "routing")).orElseThrow(() -> new PlatformException.Invalid("Production version " + pver.get().number() + " names routing " + Data.str(pver.get().data(), "routing") + ", which is not released."))
                    : plm.releasedRouting(material, plant, on).orElse(null);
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
            case "release": d = availabilityCheck(d); if ("ETO".equals(Data.str(d.data(), "mode")) && Data.str(d.data(), "engineeredBy") == null) throw new PlatformException.Invalid("An engineer-to-order order needs its engineering released first.");
                if (Data.lines(d.data()).isEmpty() && Data.lng(d.data(), "qtyMilli") > 0 && ((List<?>) d.data().getOrDefault("operations", List.of())).isEmpty()) throw new PlatformException.Invalid("An order with neither components nor operations cannot be released."); return reserveComponents(d, actor);
            case "issue": return issue(d, p, actor);
            case "confirm": return confirm(d, p, actor);
            case "receive": return receiveW4(d, p, actor);
            case "complete":
                releaseReservation(d, "Order completed technically", actor);
                for (Doc r : reworkOf(d.number())) if (!List.of("TECO", "SETTLED").contains(r.status())) throw new PlatformException.Conflict("Rework order " + r.number() + " of " + d.number() + " is still " + r.status() + "; finish it first.");
                if (Data.lng(d.data(), "receivedMilli") <= 0) throw new PlatformException.Invalid("Nothing has been received from this order; cancel it instead if it will not be produced.");
                if (config.bool(PpModuleConfig.Keys.DELIVERY_COMPLETE, d.companyCode()) && !Data.bool(d.data(), "deliveryComplete")) {
                    long ord = netOrdered(d), min = ord - bd(ord).multiply(bd(Math.max(0, config.number(PpModuleConfig.Keys.UNDERDELIVERY_BP, d.companyCode())))).divide(bd(10000), 0, RoundingMode.DOWN).longValue();
                    if (Data.lng(d.data(), "receivedMilli") < min) throw new PlatformException.Invalid("Received " + Qty.text(Data.lng(d.data(), "receivedMilli")) + " of " + Qty.text(ord) + ": below the under-delivery tolerance; receive the rest or mark the delivery complete first.");
                }
                return d.put("completedBy", actor);
            case "settle": return settle(d, actor);
            case "close": requireFlag(PpModuleConfig.Keys.CLOSE_ENABLED, d, "Closing a settled order"); return d.put("closedBy", actor).put("closedOn", LocalDate.now(clock).toString());
            case "op_start": return opStart(d, p, actor);
            case "op_stop": return opStop(d, p, actor);
            case "op_clear_clock": return opClearClock(d, p);
            case "reverse_confirm": return reverseConfirmation(d, p, actor);
            case "reverse_issue": return reverseIssue(d, p, actor);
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

    private Doc issue(Doc d, Map<String, Object> p, String actor) { return issue(d, p, actor, null); }

    /** @param exact when not null, the quantity to issue per component (backflush); the component list of {@code p} is then ignored. */
    private Doc issue(Doc d, Map<String, Object> p, String actor, Map<String, Long> exact) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Object> booked = new ArrayList<>();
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
            long q = exact != null ? exact.getOrDefault(c, 0L) : only != null && p.get("qty") != null ? Qty.milli(p.get("qty")) : Data.lng(l, "qtyMilli") - Data.lng(l, "issuedMilli");
            if (q <= 0) { if (only != null) errors.add("Nothing is left to issue for " + c + "; enter a quantity to issue more."); continue; }
            long avail = stock.availableIn(c, plant, sloc);
            if (avail < q) { errors.add(c + ": " + Qty.text(avail) + " in stock at " + plant + "/" + sloc + ", " + Qty.text(q) + " needed."); continue; }
            String resv = reservations == null ? null : reservations.openReservation("PRODUCTION_ORDER", d.number()).orElse(null);
            StockApi.Moved mv = stock.issue(c, plant, sloc, q, d.number(), actor, resv);
            if (resv != null) reservations.consume(resv, c, q, SOURCE, d.number(), actor);
            l.put("issuedMilli", Data.lng(l, "issuedMilli") + q); l.put("issuedValue", Data.lng(l, "issuedValue") + mv.value());
            byClass.merge(mv.valuationClass(), mv.value(), Long::sum); total += mv.value();
            booked.add(Data.mapOf("component", c, "qtyMilli", q, "value", mv.value()));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (byClass.isEmpty()) throw new PlatformException.Invalid("There is nothing to issue.");
        List<PostingRequest.Item> items = new ArrayList<>();
        byClass.forEach((cls, v) -> { if (v > 0) items.add(new PostingRequest.Item("VALUE", v, Map.of("materialGroup", cls), "Components to " + d.number() + " (" + cls + ")")); });
        String src = nextSource(m, d, "GI");
        String fiDoc = null;
        if (!items.isEmpty()) fiDoc = posting.post(new PostingRequest(BusinessEvents.GI_PRODUCTION, d.companyCode(), LocalDate.now(clock), d.currency(), "pp", SOURCE, src, null, "Component issue " + d.number(), d.number(), Map.of("plant", plant), items, List.of(), actor)).documentNumber();
        m.put("issuedValue", Data.lng(d.data(), "issuedValue") + total); m.put("lines", lines);
        // journal of the issues, so that one can be reversed as a whole (pp.reversal.enabled); additive data only, no effect on posting
        List<Object> journal = new ArrayList<>(d.data().get("issues") instanceof List<?> x ? x : List.of());
        journal.add(Data.mapOf("id", src.substring(src.lastIndexOf('/') + 1), "doc", fiDoc, "date", LocalDate.now(clock).toString(), "by", actor, "backflush", exact != null, "reversed", false, "value", total, "lines", booked));
        m.put("issues", journal);
        return d.withData(m);
    }

    private Doc confirm(Doc d, Map<String, Object> p, String actor) {
        long no = Data.lng(p, "operation");
        long minutes = Qty.milli(p.get("minutes"));
        long produced = p.get("qty") == null ? 0 : Qty.milli(p.get("qty"));
        long scrap = p.get("scrap") == null ? 0 : Qty.milli(p.get("scrap"));
        return confirmCore(d, no, minutes, produced, scrap, Data.str(p, "scrapReason"), actor, null);
    }

    /** @param clockFrom when the minutes were measured by the shop-floor clock (pp.terminal.enabled): the start time, kept in the confirmation log. */
    private Doc confirmCore(Doc d, long no, long minutes, long produced, long scrap, String scrapReason, String actor, String clockFrom) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> ops = new ArrayList<>();
        if (m.get("operations") instanceof List<?> src) for (Object o : src) { @SuppressWarnings("unchecked") Map<String, Object> mo = (Map<String, Object>) o; ops.add(new LinkedHashMap<>(mo)); }
        Map<String, Object> op = ops.stream().filter(o -> Data.lng(o, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("Operation " + no + " is not on this order's routing."));
        if (minutes <= 0) throw new PlatformException.Invalid("Minutes worked must be positive.");
        requireSteps(d, no);
        if (inspection != null) { List<String> holds = inspection.visionHolds(d.number(), String.valueOf(no)); if (!holds.isEmpty()) throw new PlatformException.Invalid(holds); }
        if (scrap < 0) throw new PlatformException.Invalid("Scrap cannot be negative.");
        if (scrap > produced) throw new PlatformException.Invalid("Scrap " + Qty.text(scrap) + " is more than the quantity produced " + Qty.text(produced) + " (give the quantity produced including scrap).");
        List<Object> clog = new ArrayList<>(op.get("log") instanceof List<?> x ? x : List.of());
        Map<String, Object> entry = Data.mapOf("date", LocalDate.now(clock).toString(), "minutesMilli", minutes, "qtyMilli", produced, "scrapMilli", scrap, "scrapReason", scrapReason, "by", actor);
        entry.put("id", clog.size() + 1L);
        if (clockFrom != null) entry.put("clockFrom", clockFrom);
        clog.add(entry);
        op.put("log", clog);
        op.put("producedMilli", Data.lng(op, "producedMilli") + produced); op.put("scrapConfirmedMilli", Data.lng(op, "scrapConfirmedMilli") + scrap);
        String cc = Data.str(op, "costCentre");
        long rate = cc == null ? 0 : costing.activityRatePerHour(cc);
        long value = bd(rate).multiply(bd(minutes)).divide(bd(60_000), 0, RoundingMode.HALF_UP).longValue();
        op.put("confirmedMinutesMilli", Data.lng(op, "confirmedMinutesMilli") + minutes); op.put("activityValue", Data.lng(op, "activityValue") + value);
        entry.put("value", value);
        if (value > 0) {
            String src = nextSource(m, d, "AC");
            String fiDoc = posting.post(new PostingRequest(BusinessEvents.PRODUCTION_ACTIVITY, d.companyCode(), LocalDate.now(clock), d.currency(), "pp", SOURCE, src, null, "Activity " + d.number() + " operation " + no, d.number(), Map.of("plant", Data.str(d.data(), "plant")),
                    List.of(new PostingRequest.Item("VALUE", value, Map.of(), Data.str(op, "description"))), List.of(), actor)).documentNumber();
            entry.put("doc", fiDoc);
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

    /** Quantity the order is still expected to deliver: ordered less scrap and the quantity that went to rework orders. */
    private long netOrdered(Doc d) {
        long reworkQty = 0;
        for (Doc r : reworkOf(d.number())) reworkQty += Data.lng(r.data(), "qtyMilli");
        return Data.lng(d.data(), "qtyMilli") - Data.lng(d.data(), "scrapMilli") - reworkQty;
    }

    /** Backflush (pp.backflush.enabled): the receipt first brings the issued component quantities up to the planned quantity in proportion to the delivered share, so work in progress carries the material before the finished goods leave it. */
    private Doc backflush(Doc d, long q, String actor) {
        long ordered = netOrdered(d);
        if (ordered <= 0) return d;
        long upTo = Math.min(ordered, Data.lng(d.data(), "receivedMilli") + q);
        Map<String, Long> want = new LinkedHashMap<>();
        for (Map<String, Object> l : Data.lines(d.data())) {
            if (Boolean.FALSE.equals(l.get("backflush")) || Boolean.TRUE.equals(l.get("unplanned"))) continue;
            long target = bd(Data.lng(l, "qtyMilli")).multiply(bd(upTo)).divide(bd(ordered), 0, RoundingMode.HALF_UP).longValue(), delta = target - Data.lng(l, "issuedMilli");
            if (delta > 0) want.merge(Data.str(l, "component"), delta, Long::sum);
        }
        return want.isEmpty() ? d : issue(d, Map.of(), actor, want);
    }

    private Doc receive(Doc d, Map<String, Object> p, String actor) {
        if (Qty.milli(p.get("qty")) > 0 && config.bool(PpModuleConfig.Keys.BACKFLUSH, d.companyCode())) d = backflush(d, Qty.milli(p.get("qty")), actor);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        long ordered = Data.lng(d.data(), "qtyMilli"), got = Data.lng(d.data(), "receivedMilli"), q = Qty.milli(p.get("qty"));
        if (q <= 0) throw new PlatformException.Invalid("The quantity received must be positive.");
        ordered = netOrdered(d);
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

    private void requireFlag(String key, Doc d, String what) {
        if (!config.bool(key, d.companyCode())) throw new PlatformException.Invalid(what + " is switched off (configuration " + key + ").");
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> copyOps(Doc d) {
        List<Map<String, Object>> ops = new ArrayList<>();
        if (d.data().get("operations") instanceof List<?> src) for (Object o : src) ops.add(new LinkedHashMap<>((Map<String, Object>) o));
        return ops;
    }

    private static Map<String, Object> opOf(List<Map<String, Object>> ops, long no) {
        return ops.stream().filter(o -> Data.lng(o, "no") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("Operation " + no + " is not on this order's routing."));
    }

    // ---- shop-floor clock (pp.terminal.enabled) ------------------------------------------------------------------------------------------------------

    /** Starts the clock of an operation: the minutes of the confirmation are then measured instead of typed. */
    private Doc opStart(Doc d, Map<String, Object> p, String actor) {
        requireFlag(PpModuleConfig.Keys.TERMINAL_ENABLED, d, "The shop-floor terminal");
        long no = Data.lng(p, "operation");
        List<Map<String, Object>> ops = copyOps(d);
        Map<String, Object> op = opOf(ops, no);
        if (op.get("clock") instanceof Map<?, ?> c) throw new PlatformException.Conflict("Operation " + no + " of " + d.number() + " is already running since " + c.get("startedAt") + " (started by " + c.get("by") + "); stop it or clear the clock first.");
        op.put("clock", Data.mapOf("startedAt", Instant.now(clock).toString(), "by", actor));
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("operations", ops);
        return d.withData(m);
    }

    private Doc opClearClock(Doc d, Map<String, Object> p) {
        requireFlag(PpModuleConfig.Keys.TERMINAL_ENABLED, d, "The shop-floor terminal");
        long no = Data.lng(p, "operation");
        List<Map<String, Object>> ops = copyOps(d);
        Map<String, Object> op = opOf(ops, no);
        if (op.remove("clock") == null) throw new PlatformException.Invalid("Operation " + no + " is not running.");
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("operations", ops);
        return d.withData(m);
    }

    /** Stops the clock and confirms the operation with the measured minutes (or the typed ones, when the operator corrects them). */
    private Doc opStop(Doc d, Map<String, Object> p, String actor) {
        requireFlag(PpModuleConfig.Keys.TERMINAL_ENABLED, d, "The shop-floor terminal");
        long no = Data.lng(p, "operation");
        List<Map<String, Object>> ops = copyOps(d);
        Map<String, Object> op = opOf(ops, no);
        if (!(op.get("clock") instanceof Map<?, ?> c)) throw new PlatformException.Invalid("Operation " + no + " is not running; start it first.");
        String from = String.valueOf(c.get("startedAt"));
        long minutes;
        if (p.get("minutes") != null && !String.valueOf(p.get("minutes")).isBlank()) minutes = Qty.milli(p.get("minutes"));
        else {
            long seconds = java.time.Duration.between(Instant.parse(from), Instant.now(clock)).getSeconds();
            minutes = bd(Math.max(0, seconds)).multiply(bd(1000)).divide(bd(60), 0, RoundingMode.HALF_UP).longValue();
            if (minutes <= 0) throw new PlatformException.Invalid("No time has passed since the operation was started; clear the clock, or enter the minutes.");
        }
        op.remove("clock");
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("operations", ops);
        long produced = p.get("qty") == null ? 0 : Qty.milli(p.get("qty")), scrap = p.get("scrap") == null ? 0 : Qty.milli(p.get("scrap"));
        return confirmCore(d.withData(m), no, minutes, produced, scrap, Data.str(p, "scrapReason"), actor, from);
    }

    // ---- reversals (pp.reversal.enabled) --------------------------------------------------------------------------------------------------------------

    /** Reverses one confirmation of an operation: its activity posting is reversed by FI, Controlling gets the opposite actual, and the minutes, quantities and value come off the operation. */
    private Doc reverseConfirmation(Doc d, Map<String, Object> p, String actor) {
        requireFlag(PpModuleConfig.Keys.REVERSAL_ENABLED, d, "Reversal of confirmations");
        String reason = Data.str(p, "reason");
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("Give the reason for the reversal.");
        long no = Data.lng(p, "operation");
        List<Map<String, Object>> ops = copyOps(d);
        Map<String, Object> op = opOf(ops, no);
        List<Map<String, Object>> log = new ArrayList<>();
        if (op.get("log") instanceof List<?> x) for (Object o : x) { @SuppressWarnings("unchecked") Map<String, Object> e = new LinkedHashMap<>((Map<String, Object>) o); log.add(e); }
        Map<String, Object> entry = null;
        if (p.get("entry") != null && !String.valueOf(p.get("entry")).isBlank()) {
            long id = Data.lng(p, "entry");
            for (Map<String, Object> e : log) if (Data.lng(e, "id") == id) entry = e;
            if (entry == null) throw new PlatformException.Invalid("Operation " + no + " has no confirmation " + id + ".");
        } else for (Map<String, Object> e : log) if (!Boolean.TRUE.equals(e.get("reversed"))) entry = e;
        if (entry == null) throw new PlatformException.Invalid("Operation " + no + " has no confirmation to reverse.");
        if (Boolean.TRUE.equals(entry.get("reversed"))) throw new PlatformException.Conflict("Confirmation " + entry.get("id") + " of operation " + no + " was already reversed.");
        long minutes = Data.lng(entry, "minutesMilli"), produced = Data.lng(entry, "qtyMilli"), scrap = Data.lng(entry, "scrapMilli"), value = Data.lng(entry, "value");
        if (value > 0) {
            String doc = Data.str(entry, "doc");
            if (doc == null) throw new PlatformException.Invalid("Confirmation " + entry.get("id") + " has no recorded accounting document (it was posted before reversal existed); correct it with a journal.");
            posting.reverse(new com.alphaxine.alphavyne.fi.api.ReversalRequest(d.companyCode(), doc, LocalDate.now(clock), "Reversal of confirmation " + d.number() + "/" + no + "/" + entry.get("id") + ": " + reason, "pp", actor));
            String cc = Data.str(op, "costCentre");
            if (cc != null) costing.record(new CostingApi.Actual(cc, d.companyCode(), LocalDate.now(clock), "PRODUCTION_ACTIVITY", value, d.currency(), d.number(), "Reversal of activity on " + d.number() + " operation " + no), actor);
        }
        entry.put("reversed", true); entry.put("reversedBy", actor); entry.put("reversedOn", LocalDate.now(clock).toString()); entry.put("reverseReason", reason);
        op.put("log", new ArrayList<Object>(log));
        op.put("confirmedMinutesMilli", Data.lng(op, "confirmedMinutesMilli") - minutes); op.put("activityValue", Data.lng(op, "activityValue") - value);
        op.put("producedMilli", Data.lng(op, "producedMilli") - produced); op.put("scrapConfirmedMilli", Data.lng(op, "scrapConfirmedMilli") - scrap);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("operations", ops); m.put("activityValue", Data.lng(d.data(), "activityValue") - value);
        return d.withData(m);
    }

    /** Reverses one component issue as a whole: the stock goes back at the value it left with, FI reverses the issue document, the issued quantities come off the lines. Refused once goods were received (work in progress was valued by then). */
    private Doc reverseIssue(Doc d, Map<String, Object> p, String actor) {
        requireFlag(PpModuleConfig.Keys.REVERSAL_ENABLED, d, "Reversal of component issues");
        String reason = Data.str(p, "reason");
        if (reason == null || reason.isBlank()) throw new PlatformException.Invalid("Give the reason for the reversal.");
        if (Data.lng(d.data(), "receivedMilli") > 0) throw new PlatformException.Conflict("Finished goods were already received from " + d.number() + "; a component issue can no longer be reversed (reverse by a stock adjustment, or settle with the variance).");
        List<Map<String, Object>> journal = new ArrayList<>();
        if (d.data().get("issues") instanceof List<?> x) for (Object o : x) { @SuppressWarnings("unchecked") Map<String, Object> e = new LinkedHashMap<>((Map<String, Object>) o); journal.add(e); }
        Map<String, Object> entry = null;
        String want = Data.str(p, "issue");
        for (Map<String, Object> e : journal) if (want != null ? want.equals(Data.str(e, "id")) : !Boolean.TRUE.equals(e.get("reversed"))) entry = e;
        if (entry == null) throw new PlatformException.Invalid(want != null ? "There is no issue " + want + " on " + d.number() + "." : d.number() + " has no component issue to reverse.");
        if (Boolean.TRUE.equals(entry.get("reversed"))) throw new PlatformException.Conflict("Issue " + entry.get("id") + " was already reversed.");
        String plant = Data.str(d.data(), "plant"), sloc = Data.str(d.data(), "storageLocation");
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (entry.get("lines") instanceof List<?> el) for (Object o : el) if (o instanceof Map<?, ?> em) {
            @SuppressWarnings("unchecked") Map<String, Object> bl = (Map<String, Object>) em;
            String comp = Data.str(bl, "component");
            long q = Data.lng(bl, "qtyMilli"), v = Data.lng(bl, "value");
            StockApi.Moved mv = stock.receive(comp, plant, sloc, q, v, "PRODUCTION_RETURN", d.number() + "/" + entry.get("id"), actor);
            if (mv.value() != v) throw new PlatformException.Conflict("The valuation of " + comp + " changed since the issue (" + v + " then, " + mv.value() + " now); return the stock with a stock adjustment instead.");
            for (Map<String, Object> l : lines) if (comp.equals(Data.str(l, "component"))) { l.put("issuedMilli", Data.lng(l, "issuedMilli") - q); l.put("issuedValue", Data.lng(l, "issuedValue") - v); break; }
        }
        String doc = Data.str(entry, "doc");
        if (doc != null) posting.reverse(new com.alphaxine.alphavyne.fi.api.ReversalRequest(d.companyCode(), doc, LocalDate.now(clock), "Reversal of component issue " + d.number() + "/" + entry.get("id") + ": " + reason, "pp", actor));
        entry.put("reversed", true); entry.put("reversedBy", actor); entry.put("reversedOn", LocalDate.now(clock).toString()); entry.put("reverseReason", reason);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lines", lines); m.put("issues", new ArrayList<Object>(journal)); m.put("issuedValue", Data.lng(d.data(), "issuedValue") - Data.lng(entry, "value"));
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
