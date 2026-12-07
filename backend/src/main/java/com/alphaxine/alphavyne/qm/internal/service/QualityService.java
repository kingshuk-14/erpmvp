package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.qm.api.InspectionApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.api.QualityStockLink;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/** Inspection plans (one active per material, plant and origin), lots with sample size, results evaluated against limits, and the usage decision. */
@Service
public class QualityService implements InspectionApi {
    private final RecordStores stores;
    private final NumberingApi numbering;
    private final ConfigApi config;
    private final Clock clock;
    private final AuditLog audit;
    private final List<QualityStockLink> stockLinks;

    public QualityService(RecordStores stores, NumberingApi numbering, ConfigApi config, Clock clock, AuditLog audit, List<QualityStockLink> stockLinks) {
        this.audit = audit;
        this.stockLinks = stockLinks;
        this.stores = stores;
        this.numbering = numbering;
        this.config = config;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("qm"); }

    public Doc planBeforeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        String st = Data.str(d.data(), "sampleType");
        if (!"ALL".equals(st) && (d.data().get("sampleValue") == null || Data.lng(d.data(), "sampleValue") <= 0)) errors.add("Give the sample size for sample type " + st + ".");
        if ("PERCENT".equals(st) && Data.lng(d.data(), "sampleValue") > 100) errors.add("A percentage sample is at most 100.");
        int i = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            i++;
            boolean quant = "QUANTITATIVE".equals(Data.str(l, "type"));
            if (quant && l.get("lower") == null && l.get("upper") == null) errors.add("Line " + i + ": a quantitative characteristic needs a lower or an upper limit.");
            if (!quant && (l.get("lower") != null || l.get("upper") != null)) errors.add("Line " + i + ": a qualitative characteristic has no limits.");
            if (l.get("lower") != null) l.put("lowerMilli", Qty.milli(l.get("lower")));
            if (l.get("upper") != null) l.put("upperMilli", Qty.milli(l.get("upper")));
            if (l.get("lower") != null && l.get("upper") != null && Qty.milli(l.get("lower")) > Qty.milli(l.get("upper"))) errors.add("Line " + i + ": the lower limit is above the upper limit.");
        }
        String sref = Data.str(d.data(), "standardRef");
        if (sref != null && store().find("ref." + QmDocTypes.STANDARD, sref).isEmpty()) errors.add("Quality standard " + sref + " is not configured.");
        if ("IN_PROCESS".equals(Data.str(d.data(), "origin")) && Data.str(d.data(), "processStep") == null) errors.add("An in-process plan names the process step (operation number) it applies to.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines);
        return d.withData(m);
    }

    /** Activating a plan switches off the previously active plan of the same material, plant and origin. */
    public Doc activatePlan(Doc d, String actor) {
        for (Doc o : store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").data("material", Data.str(d.data(), "material")).limit(200)))
            if (!o.number().equals(d.number()) && Data.str(d.data(), "plant").equals(Data.str(o.data(), "plant")) && Data.str(d.data(), "origin").equals(Data.str(o.data(), "origin"))
                    && java.util.Objects.equals(Data.str(d.data(), "processStep"), Data.str(o.data(), "processStep")))
                store().update(new Doc(o.id(), o.kind(), o.number(), o.companyCode(), "INACTIVE", o.partnerId(), o.docDate(), o.currency(), o.amount(), o.data(), o.createdBy(), o.createdAt(), actor, Instant.now(clock), o.version()));
        return d;
    }

    private Optional<Doc> activePlan(String material, String plant, String origin) {
        return store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").data("material", material).limit(50)).stream()
                .filter(p -> plant.equals(Data.str(p.data(), "plant")) && origin.equals(Data.str(p.data(), "origin"))).findFirst();
    }

    static long sampleQty(Doc plan, long lotMilli) {
        String t = Data.str(plan.data(), "sampleType");
        if ("ALL".equals(t)) return lotMilli;
        long v = Data.lng(plan.data(), "sampleValue");
        long s = "FIXED".equals(t) ? v * 1000 : BigDecimal.valueOf(lotMilli).multiply(BigDecimal.valueOf(v)).divide(BigDecimal.valueOf(100), 0, RoundingMode.UP).longValueExact();
        return Math.min(s, lotMilli);
    }

    @Override
    public Optional<String> raiseNcr(String title, String severity, String material, String sourceKind, String sourceRef, String description, String actor) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("title", title); n.put("severity", severity == null ? "MAJOR" : severity); n.put("description", description == null ? title : description);
        if (material != null) n.put("material", material);
        n.put("sourceKind", sourceKind); n.put("sourceRef", sourceRef);
        Instant at = Instant.now(clock);
        Doc ncr = store().insert(new Doc(0, QmDocTypes.NCR, numbering.next("QM_" + QmDocTypes.NCR, "*", 0), null, "OPEN", null, null, null, 0, n, actor, at, actor, at, 0));
        audit.record(com.alphaxine.alphavyne.platform.audit.api.AuditEvent.of(actor, "qm", QmDocTypes.NCR + "_CREATED", "QM_" + QmDocTypes.NCR, ncr.number()).withAfter(Data.mapOf("number", ncr.number(), "status", "OPEN")).withDetail("Raised from " + sourceKind + " " + sourceRef));
        return Optional.of(ncr.number());
    }

    @Override
    public Optional<String> createStepLot(String material, String plant, String step, String reference, long qtyMilli, String actor) {
        Optional<Doc> plan = store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").data("material", material).limit(50)).stream()
                .filter(p -> plant.equals(Data.str(p.data(), "plant")) && "IN_PROCESS".equals(Data.str(p.data(), "origin")) && step.equals(Data.str(p.data(), "processStep"))).findFirst();
        return plan.isEmpty() ? Optional.empty() : Optional.of(openLot(plan.get(), material, plant, "IN_PROCESS", reference, qtyMilli, actor, null));
    }

    @Override
    public boolean hasPlan(String material, String plant, String origin) { return activePlan(material, plant, origin).isPresent(); }

    @Override
    public Optional<String> createLot(String material, String plant, String origin, String reference, long qtyMilli, String actor) { return createLot(material, plant, origin, reference, qtyMilli, actor, null); }

    @Override
    public Optional<String> createLot(String material, String plant, String origin, String reference, long qtyMilli, String actor, String supplier) {
        Optional<Doc> plan = activePlan(material, plant, origin);
        if (plan.isEmpty()) return Optional.empty();
        return Optional.of(openLot(plan.get(), material, plant, origin, reference, qtyMilli, actor, supplier));
    }

    private String openLot(Doc planDoc, String material, String plant, String origin, String reference, long qtyMilli, String actor, String supplier) {
        Optional<Doc> plan = Optional.of(planDoc);
        List<Map<String, Object>> lines = new ArrayList<>();
        long n = 0;
        for (Map<String, Object> pl : Data.lines(plan.get().data())) {
            Map<String, Object> l = new LinkedHashMap<>(pl); l.put("lineNo", ++n); lines.add(l);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("material", material); m.put("plant", plant); m.put("origin", origin); m.put("reference", reference); m.put("qty", Qty.of(qtyMilli)); m.put("qtyMilli", qtyMilli);
        m.put("plan", plan.get().number()); m.put("sampleQtyMilli", sampleQty(plan.get(), qtyMilli)); m.put("lines", lines);
        if (supplier != null) m.put("supplier", supplier);
        Instant at = Instant.now(clock);
        Doc d = store().insert(new Doc(0, QmDocTypes.LOT, numbering.next("QM_" + QmDocTypes.LOT, "*", 0), null, "CREATED", null, null, null, 0, m, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "qm", QmDocTypes.LOT + "_CREATED", "QM_" + QmDocTypes.LOT, d.number()).withAfter(Data.mapOf("number", d.number(), "status", d.status())).withDetail("Opened from " + origin + " " + reference));
        return d.number();
    }

    public Doc lotBeforeSave(Doc d) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        Doc plan = store().find(QmDocTypes.PLAN, Data.str(d.data(), "plan")).orElseThrow(() -> new PlatformException.Invalid("Inspection plan not found."));
        if (!"ACTIVE".equals(plan.status())) throw new PlatformException.Invalid("Plan " + plan.number() + " is " + plan.status() + "; only an active plan can be used.");
        long q = Qty.milli(d.data().get("qty"));
        if (q <= 0) throw new PlatformException.Invalid("The lot quantity must be positive.");
        long n = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            l.put("lineNo", ++n);
            if (l.get("lower") != null) l.put("lowerMilli", Qty.milli(l.get("lower")));
            if (l.get("upper") != null) l.put("upperMilli", Qty.milli(l.get("upper")));
        }
        m.put("lines", lines); m.put("qtyMilli", q); m.put("sampleQtyMilli", sampleQty(plan, q));
        return d.withData(m);
    }

    public Doc lotTransition(Doc d, String action, Map<String, Object> p, String actor) {
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<Map<String, Object>> lines = Data.lines(d.data());
        switch (action) {
            case "record": {
                long no = Data.lng(p, "line");
                Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no characteristic line " + no + " on this lot."));
                boolean quant = "QUANTITATIVE".equals(Data.str(l, "type"));
                String verdict;
                if (quant) {
                    if (p.get("value") == null) throw new PlatformException.Invalid("Enter the measured value for '" + Data.str(l, "characteristic") + "'.");
                    long v = Qty.milli(p.get("value"));
                    l.put("resultMilli", v);
                    boolean low = l.get("lowerMilli") == null || v >= Data.lng(l, "lowerMilli"), up = l.get("upperMilli") == null || v <= Data.lng(l, "upperMilli");
                    verdict = low && up ? "PASS" : "FAIL";
                } else {
                    if (Data.str(p, "verdict") == null) throw new PlatformException.Invalid("Give the verdict (PASS or FAIL) for '" + Data.str(l, "characteristic") + "'.");
                    verdict = Data.str(p, "verdict");
                }
                if (Data.str(p, "instrument") != null) l.put("instrument", Data.str(p, "instrument"));
                l.put("verdict", verdict); l.put("recordedBy", actor); l.put("recordedAt", Instant.now(clock).toString());
                if (Data.str(p, "note") != null) l.put("note", Data.str(p, "note"));
                m.put("lines", lines);
                boolean all = lines.stream().allMatch(x -> Data.str(x, "verdict") != null), anyFail = lines.stream().anyMatch(x -> "FAIL".equals(Data.str(x, "verdict")));
                m.put("complete", all); m.put("autoResult", !all ? "INCOMPLETE" : anyFail ? "FAIL" : "PASS"); m.put("lastRecordedBy", actor);
                return d.withData(m);
            }
            case "accept": case "accept_deviation": case "reject": {
                if (!Data.bool(d.data(), "complete")) throw new PlatformException.Invalid("Record a result for every characteristic before the usage decision (" + lines.stream().filter(x -> Data.str(x, "verdict") == null).count() + " missing).");
                if (config.bool(QmConfig.Keys.FOUR_EYES, null) && actor.equals(Data.str(d.data(), "lastRecordedBy"))) throw new PlatformException.Invalid("Four-eyes rule: the person who recorded the results cannot take the usage decision (configuration " + QmConfig.Keys.FOUR_EYES + ").");
                String auto = Data.str(d.data(), "autoResult");
                if ("accept".equals(action) && "FAIL".equals(auto)) throw new PlatformException.Invalid("The results failed; reject the lot or accept it with a documented deviation.");
                m.put("decision", action.toUpperCase()); m.put("decisionBy", actor); m.put("decisionAt", Instant.now(clock).toString()); m.put("decisionComment", Data.str(p, "comment"));
                if ("GOODS_RECEIPT".equals(Data.str(d.data(), "origin")))
                    for (QualityStockLink l : stockLinks) l.decided(Data.str(d.data(), "reference"), d.number(), Data.str(d.data(), "material"), Data.str(d.data(), "plant"), "reject".equals(action) ? QualityStockLink.Decision.BLOCK : QualityStockLink.Decision.RELEASE, actor);
                return d.withData(m);
            }
            case "cancel": {
                if ("GOODS_RECEIPT".equals(Data.str(d.data(), "origin")))
                    for (QualityStockLink l : stockLinks) if (l.holdsStock(Data.str(d.data(), "reference"), d.number(), Data.str(d.data(), "material"))) throw new PlatformException.Conflict("Lot " + d.number() + " holds stock in quality inspection; record the results and take the usage decision instead of cancelling it.");
                return d;
            }
            default: return d;
        }
    }

    /** Lots by status and, per material, accepted vs rejected lots and the rejection rate. */
    public Map<String, Object> summary() {
        Map<String, Long> byStatus = new TreeMap<>();
        Map<String, long[]> byMaterial = new TreeMap<>();
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(10000))) {
            byStatus.merge(l.status(), 1L, Long::sum);
            if (List.of("ACCEPTED", "ACCEPTED_DEVIATION", "REJECTED").contains(l.status())) {
                long[] v = byMaterial.computeIfAbsent(Data.str(l.data(), "material"), k -> new long[2]);
                if ("REJECTED".equals(l.status())) v[1]++; else v[0]++;
            }
        }
        List<Object> mats = new ArrayList<>();
        byMaterial.forEach((k, v) -> mats.add(Data.mapOf("material", k, "accepted", v[0], "rejected", v[1], "rejectionPercent", Math.round(v[1] * 1000.0 / (v[0] + v[1])) / 10.0)));
        long open = store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(10000)).stream().filter(n -> !"CLOSED".equals(n.status())).count();
        return Data.mapOf("lotsByStatus", new LinkedHashMap<>(byStatus), "byMaterial", mats, "openNcr", open);
    }

    @Override public List<String> visionHolds(String productionOrder, String operation) { return VisionService.holds(stores.of("qm"), productionOrder, operation); }
}
