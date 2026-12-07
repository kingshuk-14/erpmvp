package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Non-conformance feedback loop of a production order (PP-007). A defect reported on an operation is either reworked (a rework order is created from that operation
 * onward, released and scheduled against the capacity left) or scrapped (the order's good quantity shrinks and a replacement planned order is opened). The parent order
 * cannot be completed while rework is open, and what it may still receive is its quantity less scrap less the quantity sent to rework.
 */
@Service
public class ReworkService {
    private final DocEngine engine;
    private final RecordStores stores;
    private final SchedulingService scheduling;
    private final ConfigApi config;
    private final Clock clock;
    private final com.alphaxine.alphavyne.qm.api.InspectionApi quality;

    public ReworkService(DocEngine engine, RecordStores stores, SchedulingService scheduling, ConfigApi config, Clock clock, com.alphaxine.alphavyne.qm.api.InspectionApi quality) {
        this.engine = engine; this.stores = stores; this.scheduling = scheduling; this.config = config; this.clock = clock; this.quality = quality;
    }

    public record Defect(long operation, long qtyMilli, String reason, String disposition, String ncr) {}

    @Transactional
    public Map<String, Object> report(String orderNumber, Defect df, Principal by) {
        Doc o = engine.get("pp", PpDocTypes.PRODORDER, orderNumber, by);
        if (!List.of("RELEASED", "IN_PROGRESS").contains(o.status())) throw new PlatformException.Conflict("Production order " + orderNumber + " is " + o.status() + "; defects are reported on released orders in progress.");
        if (df == null || df.qtyMilli() <= 0) throw new PlatformException.Invalid("The defective quantity must be positive.");
        if (df.reason() == null || df.reason().isBlank()) throw new PlatformException.Invalid("Give the reason of the defect.");
        String disp = df.disposition() == null ? "" : df.disposition().toUpperCase();
        if (!disp.equals("REWORK") && !disp.equals("SCRAP")) throw new PlatformException.Invalid("The disposition is REWORK or SCRAP.");
        List<Map<String, Object>> ops = Data.lines(Map.of("lines", o.data().get("operations") == null ? List.of() : o.data().get("operations")));
        Map<String, Object> op = ops.stream().filter(x -> Data.lng(x, "no") == df.operation()).findFirst().orElse(null);
        if (!ops.isEmpty() && op == null) throw new PlatformException.Invalid("Operation " + df.operation() + " is not on this order's routing.");
        long qty = Data.lng(o.data(), "qtyMilli"), scrap = Data.lng(o.data(), "scrapMilli"), rework = Data.lng(o.data(), "reworkMilli");
        long good = qty - scrap - rework;
        if (df.qtyMilli() > good) throw new PlatformException.Invalid("Only " + Qty.text(good) + " of the order quantity is still good; " + Qty.text(df.qtyMilli()) + " cannot be reported defective.");
        if (df.qtyMilli() > good - Data.lng(o.data(), "receivedMilli")) throw new PlatformException.Invalid("Of the good quantity, " + Qty.text(Data.lng(o.data(), "receivedMilli")) + " is already received into stock; report the defect before the receipt.");
        boolean auto = config.bool(PpModuleConfig.Keys.AUTO_REPLAN, null);
        LocalDate today = LocalDate.now(clock);
        Map<String, Object> rec = new LinkedHashMap<>();
        rec.put("date", today.toString()); rec.put("operation", df.operation()); rec.put("workCentre", op == null ? null : Data.str(op, "workCentre")); rec.put("qtyMilli", df.qtyMilli());
        rec.put("reason", df.reason().trim()); rec.put("disposition", disp); rec.put("by", by.username());
        if (df.ncr() != null && !df.ncr().isBlank()) rec.put("ncr", df.ncr().trim());
        else if (quality != null && config.bool(PpModuleConfig.Keys.AUTO_NCR, null)) {
            // PP-007: the non-conformance goes to Quality Management by its public API; the report starts OPEN for root-cause analysis and CAPA there
            java.util.Optional<String> ncr = quality.raiseNcr("Production defect on " + orderNumber + " operation " + df.operation() + " (" + disp.toLowerCase() + ")", "REWORK".equals(disp) ? "MINOR" : "MAJOR",
                    Data.str(o.data(), "material"), "PRODORDER", orderNumber, Qty.text(df.qtyMilli()) + " defective: " + df.reason().trim(), by.username());
            if (ncr.isPresent()) { rec.put("ncr", ncr.get()); rec.put("ncrAuto", true); }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        if (rec.get("ncr") != null) out.put("ncr", rec.get("ncr"));
        if (disp.equals("REWORK")) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("material", Data.str(o.data(), "material")); h.put("plant", Data.str(o.data(), "plant")); h.put("companyCode", o.companyCode()); h.put("storageLocation", Data.str(o.data(), "storageLocation"));
            h.put("qty", Qty.of(df.qtyMilli())); h.put("docDate", today.toString()); h.put("dueDate", Data.str(o.data(), "dueDate")); h.put("currency", o.currency());
            h.put("orderType", "REWORK"); h.put("parentOrder", o.number()); h.put("reworkFromOp", df.operation()); h.put("note", "Rework of " + o.number() + ": " + df.reason().trim());
            if (Data.str(o.data(), "mode") != null && !"MTS".equals(Data.str(o.data(), "mode"))) { h.put("mode", Data.str(o.data(), "mode")); h.put("salesOrder", Data.str(o.data(), "salesOrder")); }
            Doc r = engine.create("pp", PpDocTypes.PRODORDER, h, List.of(), by);
            engine.transition("pp", PpDocTypes.PRODORDER, r.number(), "release", Map.of(), by);
            rec.put("reworkOrder", r.number()); out.put("reworkOrder", r.number());
            if (auto) {
                Doc fresh = engine.get("pp", PpDocTypes.PRODORDER, r.number(), by);
                if (((List<?>) fresh.data().getOrDefault("operations", List.of())).isEmpty()) out.put("scheduled", false);
                else { Doc sch = scheduling.scheduleOrder(r.number(), null, by.username()); out.put("scheduled", true); out.put("scheduledFinish", Data.str(sch.data(), "scheduledFinish")); rec.put("scheduledFinish", Data.str(sch.data(), "scheduledFinish")); }
            }
        } else if (auto) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("material", Data.str(o.data(), "material")); h.put("plant", Data.str(o.data(), "plant")); h.put("companyCode", o.companyCode()); h.put("storageLocation", Data.str(o.data(), "storageLocation"));
            h.put("qty", Qty.of(df.qtyMilli())); h.put("dueDate", Data.str(o.data(), "dueDate") == null ? today.toString() : Data.str(o.data(), "dueDate"));
            if (Data.str(o.data(), "mode") != null && !"MTS".equals(Data.str(o.data(), "mode"))) { h.put("mode", Data.str(o.data(), "mode")); h.put("salesOrder", Data.str(o.data(), "salesOrder")); }
            Doc pl = engine.create("pp", PpDocTypes.PLANORDER, h, List.of(), by);
            rec.put("replacement", pl.number()); out.put("replacementPlannedOrder", pl.number());
        }
        Doc cur = stores.of("pp").findForUpdate(PpDocTypes.PRODORDER, orderNumber).orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>(cur.data());
        List<Object> log = new ArrayList<>(m.get("defects") instanceof List<?> x ? x : List.of()); log.add(rec); m.put("defects", log);
        if (disp.equals("SCRAP")) m.put("scrapMilli", Data.lng(cur.data(), "scrapMilli") + df.qtyMilli()); else m.put("reworkMilli", Data.lng(cur.data(), "reworkMilli") + df.qtyMilli());
        if (!stores.of("pp").update(cur.withData(m))) throw new PlatformException.Conflict("Production order " + orderNumber + " was changed concurrently; retry.");
        out.put("order", orderNumber); out.put("disposition", disp); out.put("goodMilli", good - df.qtyMilli());
        return out;
    }

    /** Orders with rework open and how long it has been open. */
    public List<Map<String, Object>> openRework() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("orderType", "REWORK").limit(5000)))
            if (List.of("CREATED", "RELEASED", "IN_PROGRESS").contains(o.status())) out.add(Data.mapOf("order", o.number(), "parent", Data.str(o.data(), "parentOrder"), "status", o.status(), "qtyMilli", Data.lng(o.data(), "qtyMilli"), "since", o.createdAt().toString(), "scheduledFinish", Data.str(o.data(), "scheduledFinish")));
        return out;
    }

    /**
     * Rework cost kept apart from the normal cost of the order (PP-007). Per parent order: its own cost (issued material plus activity), the cost of its rework orders
     * (their issued material plus activity, shown separately and never added into the parent's figures) and the rework share; per defect reason: how often, how many
     * pieces, rework cost of the orders opened for it and scrapped pieces. Values are the booked order values (minor units); nothing here posts or re-books anything.
     * Scrap is counted in pieces only (what a scrapped piece cost is not separable from the parent's cost without a policy).
     */
    public Map<String, Object> costReport(String plant, LocalDate from, LocalDate to, java.util.function.Predicate<String> canSeePlant) {
        Map<String, Doc> byNumber = new LinkedHashMap<>();
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).limit(100000))) byNumber.put(o.number(), o);
        List<Map<String, Object>> parents = new ArrayList<>();
        Map<String, long[]> reasons = new LinkedHashMap<>();     // reason -> {defects, qtyMilli, reworkCost, scrapMilli}
        long totalRework = 0, totalParent = 0;
        for (Doc p : byNumber.values()) {
            if ("REWORK".equals(Data.str(p.data(), "orderType")) || "CANCELLED".equals(p.status())) continue;
            if (plant != null && !plant.equals(Data.str(p.data(), "plant"))) continue;
            if (canSeePlant != null && !canSeePlant.test(Data.str(p.data(), "plant"))) continue;
            if (from != null && p.docDate() != null && p.docDate().isBefore(from)) continue;
            if (to != null && p.docDate() != null && p.docDate().isAfter(to)) continue;
            if (!(p.data().get("defects") instanceof List<?> defects) || defects.isEmpty()) continue;
            long own = Data.lng(p.data(), "issuedValue") + Data.lng(p.data(), "activityValue");
            List<Map<String, Object>> rws = new ArrayList<>();
            long reworkCost = 0;
            for (Object o : defects) {
                @SuppressWarnings("unchecked") Map<String, Object> df = (Map<String, Object>) o;
                String reason = String.valueOf(df.get("reason"));
                long[] r = reasons.computeIfAbsent(reason, k -> new long[4]);
                r[0]++; r[1] += Data.lng(df, "qtyMilli");
                if ("SCRAP".equals(df.get("disposition"))) { r[3] += Data.lng(df, "qtyMilli"); continue; }
                Doc rw = byNumber.get(Data.str(df, "reworkOrder"));
                if (rw == null) continue;
                long mat = Data.lng(rw.data(), "issuedValue"), act = Data.lng(rw.data(), "activityValue");
                reworkCost += mat + act; r[2] += mat + act;
                rws.add(Data.mapOf("order", rw.number(), "status", rw.status(), "reason", reason, "operation", df.get("operation"), "qtyMilli", Data.lng(rw.data(), "qtyMilli"), "materialValue", mat, "activityValue", act, "totalCost", mat + act));
            }
            totalRework += reworkCost; totalParent += own;
            parents.add(Data.mapOf("order", p.number(), "product", Data.str(p.data(), "material"), "plant", Data.str(p.data(), "plant"), "status", p.status(), "ownCost", own, "reworkCost", reworkCost,
                    "reworkShareBp", own + reworkCost > 0 ? Math.round(reworkCost * 10_000.0 / (own + reworkCost)) : 0L, "scrapMilli", Data.lng(p.data(), "scrapMilli"), "reworkMilli", Data.lng(p.data(), "reworkMilli"), "reworkOrders", rws));
        }
        List<Map<String, Object>> byReason = new ArrayList<>();
        reasons.forEach((k, v) -> byReason.add(Data.mapOf("reason", k, "defects", v[0], "qtyMilli", v[1], "reworkCost", v[2], "scrapMilli", v[3])));
        byReason.sort((a, b) -> Long.compare(Data.lng(b, "reworkCost"), Data.lng(a, "reworkCost")));
        return Data.mapOf("orders", parents, "byReason", byReason, "totalOwnCost", totalParent, "totalReworkCost", totalRework);
    }
}
