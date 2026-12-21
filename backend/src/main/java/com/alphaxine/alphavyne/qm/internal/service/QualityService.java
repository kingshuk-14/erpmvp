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
    private final InspectionRules rules;
    private final QmW4Service w4;

    public QualityService(RecordStores stores, NumberingApi numbering, ConfigApi config, Clock clock, AuditLog audit, List<QualityStockLink> stockLinks) {
        this.audit = audit;
        this.stockLinks = stockLinks;
        this.w4 = new QmW4Service(stores, config, clock);
        this.rules = new InspectionRules(stores, config, clock, new SupplierQualityService(stores, config));
        this.stores = stores;
        this.numbering = numbering;
        this.config = config;
        this.clock = clock;
    }

    RecordStore store() { return stores.of("qm"); }

    public Doc planBeforeSave(Doc d0) {
        Doc d = w4.planCheck(d0);
        List<String> errors = new ArrayList<>();
        String st = Data.str(d.data(), "sampleType");
        if ("TABLE".equals(st)) {
            String tno = Data.str(d.data(), "sampleTable");
            Doc table = tno == null ? null : store().find(QmDocTypes.SAMPLETABLE, tno).orElse(null);
            if (table == null) errors.add("A plan with sample type TABLE names a sample-size table" + (tno == null ? "." : "; " + tno + " does not exist."));
            else if (!"ACTIVE".equals(table.status())) errors.add("Sample-size table " + tno + " is " + table.status() + "; only an active table can be used.");
        }
        if (!"ALL".equals(st) && !"TABLE".equals(st) && (d.data().get("sampleValue") == null || Data.lng(d.data(), "sampleValue") <= 0)) errors.add("Give the sample size for sample type " + st + ".");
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
        String fam = Data.str(d.data(), "family");
        if (fam != null)   // a family has one active plan per plant, origin and step
            for (Doc o : store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").limit(5000)))
                if (!o.number().equals(d.number()) && fam.equals(Data.str(o.data(), "family")) && Data.str(d.data(), "plant").equals(Data.str(o.data(), "plant")) && Data.str(d.data(), "origin").equals(Data.str(o.data(), "origin"))
                        && java.util.Objects.equals(Data.str(d.data(), "processStep"), Data.str(o.data(), "processStep")))
                    store().update(new Doc(o.id(), o.kind(), o.number(), o.companyCode(), "INACTIVE", o.partnerId(), o.docDate(), o.currency(), o.amount(), o.data(), o.createdBy(), o.createdAt(), actor, Instant.now(clock), o.version()));
        return d;
    }

    private Optional<Doc> activePlan(String material, String plant, String origin) {
        Optional<Doc> own = store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").data("material", material).limit(50)).stream()
                .filter(p -> plant.equals(Data.str(p.data(), "plant")) && origin.equals(Data.str(p.data(), "origin"))).findFirst();
        if (own.isPresent() || !config.bool(QmConfig.Keys.PLAN_GROUP, null)) return own;
        return familyPlan(material, plant, origin, null, false);
    }

    /** The active plan of the material's product family (gap wave 4, qm.plan.group_enabled): same plant and origin, and for an in-process plan the same step. */
    private Optional<Doc> familyPlan(String material, String plant, String origin, String step, boolean stepPlan) {
        Optional<String> fam = w4.familyOf(material);
        if (fam.isEmpty()) return Optional.empty();
        return store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").limit(5000)).stream()
                .filter(p -> fam.get().equals(Data.str(p.data(), "family")) && plant.equals(Data.str(p.data(), "plant")) && origin.equals(Data.str(p.data(), "origin")) && (!stepPlan || java.util.Objects.equals(step, Data.str(p.data(), "processStep")))).findFirst();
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

    /** Rejecting a lot opens its non-conformance report at once (setting qm.decision.auto_ncr); the report names the lot, material and supplier and starts OPEN for root-cause analysis. */
    private String autoNcr(Doc lot, String actor) {
        Map<String, Object> n = new LinkedHashMap<>();
        n.put("title", "Lot " + lot.number() + " rejected"); n.put("severity", "MAJOR"); n.put("lot", lot.number()); n.put("material", Data.str(lot.data(), "material")); n.put("quantity", lot.data().get("qty"));
        if (Data.str(lot.data(), "supplier") != null) n.put("supplier", Data.str(lot.data(), "supplier"));
        n.put("description", "Opened automatically when inspection lot " + lot.number() + " was rejected.");
        Instant at = Instant.now(clock);
        Doc ncr = store().insert(new Doc(0, QmDocTypes.NCR, numbering.next("QM_" + QmDocTypes.NCR, "*", 0), null, "OPEN", Data.str(lot.data(), "supplier"), null, null, 0, n, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "qm", QmDocTypes.NCR + "_CREATED", "QM_" + QmDocTypes.NCR, ncr.number()).withAfter(Data.mapOf("number", ncr.number(), "status", "OPEN")).withDetail("Opened automatically from rejected lot " + lot.number()));
        return ncr.number();
    }

    @Override
    public boolean inspectionRequired(String material, String plant, String origin, String supplier, String reference) {
        if (!hasPlan(material, plant, origin)) return false;
        if (!"GOODS_RECEIPT".equals(origin) || !rules.dynamicEnabled()) return true;
        InspectionRules.Level lv = rules.level(supplier, material);
        if (!rules.skips(lv, supplier, material)) return true;
        Map<String, Object> k = new LinkedHashMap<>();
        k.put("material", material); k.put("plant", plant); k.put("supplier", supplier); k.put("reference", reference); k.put("rule", lv.rule()); k.put("scoreBp", lv.scoreBp());
        Instant at = Instant.now(clock);
        Doc d = store().insert(new Doc(0, QmDocTypes.SKIPLOT, numbering.next("QM_" + QmDocTypes.SKIPLOT, "*", 0), null, "RECORDED", supplier, null, null, 0, k, "system", at, "system", at, 0));
        audit.record(AuditEvent.of("system", "qm", QmDocTypes.SKIPLOT + "_CREATED", "QM_" + QmDocTypes.SKIPLOT, d.number()).withAfter(Data.mapOf("number", d.number(), "status", "RECORDED"))
                .withDetail("Receipt " + reference + " of " + material + " from " + supplier + " not inspected: rule set " + lv.rule() + ", quality score " + lv.scoreBp() + " bp, level SKIP"));
        return false;
    }

    @Override
    public Optional<String> createStepLot(String material, String plant, String step, String reference, long qtyMilli, String actor) {
        Optional<Doc> plan = store().list(RecordStore.Query.of(QmDocTypes.PLAN).status("ACTIVE").data("material", material).limit(50)).stream()
                .filter(p -> plant.equals(Data.str(p.data(), "plant")) && "IN_PROCESS".equals(Data.str(p.data(), "origin")) && step.equals(Data.str(p.data(), "processStep"))).findFirst();
        if (plan.isEmpty() && config.bool(QmConfig.Keys.PLAN_GROUP, null)) plan = familyPlan(material, plant, "IN_PROCESS", step, true);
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
        m.put("plan", plan.get().number()); m.put("lines", lines);
        if (supplier != null) m.put("supplier", supplier);
        InspectionRules.Sample sample = rules.sample(plan.get(), qtyMilli);
        long sampleMilli = sample.sampleMilli();
        if ("GOODS_RECEIPT".equals(origin)) {
            InspectionRules.Level lv = rules.level(supplier, material);
            if (!"NORMAL".equals(lv.level()) || lv.rule() != null) { m.put("dynLevel", lv.level()); if (lv.rule() != null) m.put("dynRule", lv.rule()); if (lv.scoreBp() >= 0) m.put("dynScoreBp", lv.scoreBp()); }
            if (lv.factorBp() != 10_000 && ("TIGHTENED".equals(lv.level()) || "REDUCED".equals(lv.level())))
                sampleMilli = Math.min(qtyMilli, BigDecimal.valueOf(sample.sampleMilli()).multiply(BigDecimal.valueOf(lv.factorBp())).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.UP).longValueExact());
        }
        m.put("sampleQtyMilli", sampleMilli);
        if (sample.acceptNumber() != null) { m.put("acceptNumber", sample.acceptNumber()); m.put("rejectNumber", sample.rejectNumber()); }
        if (sample.table() != null) m.put("sampleTable", sample.table());
        if (sample.note() != null) m.put("sampleNote", sample.note());
        Instant at = Instant.now(clock);
        Doc d = store().insert(new Doc(0, QmDocTypes.LOT, numbering.next("QM_" + QmDocTypes.LOT, "*", 0), null, "CREATED", null, null, null, 0, m, actor, at, actor, at, 0));
        audit.record(AuditEvent.of(actor, "qm", QmDocTypes.LOT + "_CREATED", "QM_" + QmDocTypes.LOT, d.number()).withAfter(Data.mapOf("number", d.number(), "status", d.status())).withDetail("Opened from " + origin + " " + reference));
        return d.number();
    }

    public Doc lotBeforeSave(Doc d) {
        w4.lotBatchCheck(d);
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
        m.put("lines", lines); m.put("qtyMilli", q);
        InspectionRules.Sample sample = rules.sample(plan, q);
        m.put("sampleQtyMilli", sample.sampleMilli());
        if (sample.acceptNumber() != null) { m.put("acceptNumber", sample.acceptNumber()); m.put("rejectNumber", sample.rejectNumber()); } else { m.remove("acceptNumber"); m.remove("rejectNumber"); }
        if (sample.table() != null) m.put("sampleTable", sample.table());
        if (sample.note() != null) m.put("sampleNote", sample.note()); else m.remove("sampleNote");
        return d.withData(m);
    }

    private Map<String, Object> finishRecord(Map<String, Object> m, List<Map<String, Object>> lines, String actor) {
        boolean all = lines.stream().allMatch(x -> Data.str(x, "verdict") != null), anyFail = lines.stream().anyMatch(x -> "FAIL".equals(Data.str(x, "verdict")));
        m.put("complete", all); m.put("autoResult", !all ? "INCOMPLETE" : anyFail ? "FAIL" : "PASS"); m.put("lastRecordedBy", actor);
        return m;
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
                if (p.get("defectiveUnits") != null) {
                    long du = Data.lng(p, "defectiveUnits");
                    if (du < 0) throw new PlatformException.Invalid("Defective units cannot be negative.");
                    if (du * 1000 > Data.lng(d.data(), "sampleQtyMilli")) throw new PlatformException.Invalid("More defective units (" + du + ") than units in the sample (" + Qty.text(Data.lng(d.data(), "sampleQtyMilli")) + ").");
                    l.put("defectiveUnits", du);
                }
                if (lines.stream().anyMatch(x -> x.get("defectiveUnits") != null)) m.put("defectiveUnits", lines.stream().mapToLong(x -> x.get("defectiveUnits") == null ? 0 : Data.lng(x, "defectiveUnits")).sum());
                l.put("verdict", verdict); l.put("recordedBy", actor); l.put("recordedAt", Instant.now(clock).toString());
                if (Data.str(p, "note") != null) l.put("note", Data.str(p, "note"));
                m.put("lines", lines);
                return d.withData(finishRecord(m, lines, actor));
            }
            case "record_unit": {
                w4.requireOn(QmConfig.Keys.RESULT_UNITS, "Recording results per sample unit");
                long no = Data.lng(p, "line");
                Map<String, Object> l = lines.stream().filter(x -> Data.lng(x, "lineNo") == no).findFirst().orElseThrow(() -> new PlatformException.Invalid("There is no characteristic line " + no + " on this lot."));
                long sampleUnits = (Data.lng(d.data(), "sampleQtyMilli") + 999) / 1000, unit = Data.lng(p, "unit");
                if (unit < 1 || unit > sampleUnits) throw new PlatformException.Invalid("Sample unit " + unit + " is outside the sample of " + sampleUnits + " unit(s).");
                boolean quant = "QUANTITATIVE".equals(Data.str(l, "type"));
                String verdict;
                Long milli = null;
                if (quant) {
                    if (p.get("value") == null) throw new PlatformException.Invalid("Enter the measured value for unit " + unit + ".");
                    long v = Qty.milli(p.get("value")); milli = v;
                    verdict = (l.get("lowerMilli") == null || v >= Data.lng(l, "lowerMilli")) && (l.get("upperMilli") == null || v <= Data.lng(l, "upperMilli")) ? "PASS" : "FAIL";
                } else {
                    if (Data.str(p, "verdict") == null) throw new PlatformException.Invalid("Give the verdict (PASS or FAIL) for unit " + unit + ".");
                    verdict = Data.str(p, "verdict");
                }
                List<Map<String, Object>> units = new ArrayList<>();
                if (l.get("units") instanceof List<?> old) for (Object o : old) { @SuppressWarnings("unchecked") Map<String, Object> u = (Map<String, Object>) o; if (Data.lng(u, "unit") != unit) units.add(new LinkedHashMap<>(u)); }
                Map<String, Object> u = new LinkedHashMap<>();
                u.put("unit", unit); u.put("verdict", verdict); if (milli != null) u.put("valueMilli", milli); if (Data.str(p, "note") != null) u.put("note", Data.str(p, "note"));
                units.add(u);
                units.sort(java.util.Comparator.comparingLong(x -> Data.lng(x, "unit")));
                long failing = units.stream().filter(x -> "FAIL".equals(Data.str(x, "verdict"))).count();
                l.put("units", units); l.put("unitsRecorded", (long) units.size()); l.put("defectiveUnits", failing);
                if (units.size() >= sampleUnits) {
                    boolean ok = d.data().get("acceptNumber") != null ? failing <= Data.lng(d.data(), "acceptNumber") : failing == 0;
                    l.put("verdict", ok ? "PASS" : "FAIL");
                    if (quant) l.put("resultMilli", Math.round(units.stream().filter(x -> x.get("valueMilli") != null).mapToLong(x -> Data.lng(x, "valueMilli")).average().orElse(0)));
                    l.put("recordedBy", actor); l.put("recordedAt", Instant.now(clock).toString());
                } else { l.remove("verdict"); }
                m.put("defectiveUnits", lines.stream().mapToLong(x -> x.get("defectiveUnits") == null ? 0 : Data.lng(x, "defectiveUnits")).sum());
                m.put("lines", lines);
                return d.withData(finishRecord(m, lines, actor));
            }
            case "accept": case "accept_deviation": case "reject": {
                if (!Data.bool(d.data(), "complete")) throw new PlatformException.Invalid("Record a result for every characteristic before the usage decision (" + lines.stream().filter(x -> Data.str(x, "verdict") == null).count() + " missing).");
                if (config.bool(QmConfig.Keys.FOUR_EYES, null) && actor.equals(Data.str(d.data(), "lastRecordedBy"))) throw new PlatformException.Invalid("Four-eyes rule: the person who recorded the results cannot take the usage decision (configuration " + QmConfig.Keys.FOUR_EYES + ").");
                String auto = Data.str(d.data(), "autoResult");
                if ("accept".equals(action) && "FAIL".equals(auto)) throw new PlatformException.Invalid("The results failed; reject the lot or accept it with a documented deviation.");
                if ("accept".equals(action) && d.data().get("acceptNumber") != null && Data.lng(d.data(), "defectiveUnits") > Data.lng(d.data(), "acceptNumber"))
                    throw new PlatformException.Invalid("The sample has " + Data.lng(d.data(), "defectiveUnits") + " defective unit(s) and the acceptance number of table " + Data.str(d.data(), "sampleTable") + " is " + Data.lng(d.data(), "acceptNumber") + "; reject the lot or accept it with a documented deviation.");
                Doc codeEntry = w4.decisionCheck(action, p);
                if ("accept".equals(action)) w4.blockAcceptOnCritical(d.number());
                m.put("decision", action.toUpperCase()); m.put("decisionBy", actor); m.put("decisionAt", Instant.now(clock).toString()); m.put("decisionComment", Data.str(p, "comment"));
                if ("GOODS_RECEIPT".equals(Data.str(d.data(), "origin")))
                    for (QualityStockLink l : stockLinks) l.decided(Data.str(d.data(), "reference"), d.number(), Data.str(d.data(), "material"), Data.str(d.data(), "plant"), "reject".equals(action) ? QualityStockLink.Decision.BLOCK : QualityStockLink.Decision.RELEASE, actor);
                if ("reject".equals(action) && config.bool(QmConfig.Keys.AUTO_NCR, null)) m.put("ncr", autoNcr(d, actor));
                if (config.bool(QmConfig.Keys.DECISION_CODES, null)) {
                    if (codeEntry != null) m.put("decisionCode", codeEntry.number());
                    m.put("qualityScoreBp", w4.qualityScoreBp(d));
                    m.put("defectCounts", new LinkedHashMap<String, Object>(w4.defectCounts(d.number())));
                    if ("NCR".equals(Data.str(p, "followUp")) && m.get("ncr") == null) m.put("ncr", autoNcr(d, actor));
                }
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

    /**
     * Automatic usage decision (gap wave 4, qm.decision.auto_enabled): a lot in inspection whose results are complete and all pass, with no recorded defect, is accepted by the system.
     * Anything else is left for a person and the reason is returned; nothing changes then.
     */
    @org.springframework.transaction.annotation.Transactional
    public Map<String, Object> autoDecide(String lotNumber, String actor) {
        w4.requireOn(QmConfig.Keys.DECISION_AUTO, "The automatic usage decision");
        Doc lot = store().findForUpdate(QmDocTypes.LOT, lotNumber).orElseThrow(() -> new PlatformException.NotFound("Inspection lot " + lotNumber + " not found."));
        if (!"IN_INSPECTION".equals(lot.status())) return Data.mapOf("lot", lotNumber, "decided", false, "reason", "The lot is " + lot.status() + "; only a lot in inspection is decided.");
        if (!"PASS".equals(Data.str(lot.data(), "autoResult"))) return Data.mapOf("lot", lotNumber, "decided", false, "reason", "The results are " + Data.str(lot.data(), "autoResult") + "; a person decides.");
        if (!w4.recordedDefects(lotNumber).isEmpty()) return Data.mapOf("lot", lotNumber, "decided", false, "reason", "Defects are recorded on the lot; a person decides.");
        Doc after;
        try { after = lotTransition(lot, "accept", Map.of("comment", "Automatic usage decision: every characteristic passed"), "system"); }
        catch (PlatformException.Invalid e) { return Data.mapOf("lot", lotNumber, "decided", false, "reason", e.getMessage()); }
        Map<String, Object> m = new LinkedHashMap<>(after.data()); m.put("decisionAuto", true);
        Instant at = Instant.now(clock);
        store().update(new Doc(lot.id(), lot.kind(), lot.number(), lot.companyCode(), "ACCEPTED", lot.partnerId(), lot.docDate(), lot.currency(), lot.amount(), m, lot.createdBy(), lot.createdAt(), "system", at, lot.version()));
        audit.record(AuditEvent.of(actor, "qm", QmDocTypes.LOT + "_AUTO_DECIDED", "QM_" + QmDocTypes.LOT, lot.number()).withAfter(Data.mapOf("number", lot.number(), "status", "ACCEPTED")).withDetail("Accepted automatically: all characteristics passed, no defect recorded"));
        return Data.mapOf("lot", lotNumber, "decided", true, "status", "ACCEPTED");
    }

    /** Lots waiting for the automatic decision (for the job). */
    public List<String> autoDecisionCandidates() {
        List<String> out = new ArrayList<>();
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).status("IN_INSPECTION").limit(5000))) if ("PASS".equals(Data.str(l.data(), "autoResult"))) out.add(l.number());
        return out;
    }

    /** Sets batch and serial on a lot that is still open (gap wave 4, qm.lot.batch_enabled). */
    @org.springframework.transaction.annotation.Transactional
    public Doc setLotBatch(String lotNumber, String batch, String serial, String actor) {
        w4.requireOn(QmConfig.Keys.LOT_BATCH, "Batch and serial number on an inspection lot");
        Doc lot = store().findForUpdate(QmDocTypes.LOT, lotNumber).orElseThrow(() -> new PlatformException.NotFound("Inspection lot " + lotNumber + " not found."));
        if (!List.of("CREATED", "IN_INSPECTION").contains(lot.status())) throw new PlatformException.Conflict("Lot " + lot.number() + " is " + lot.status() + "; its batch can no longer be set.");
        Map<String, Object> m = new LinkedHashMap<>(lot.data());
        if (batch != null) m.put("batch", batch);
        if (serial != null) m.put("serial", serial);
        Doc u = new Doc(lot.id(), lot.kind(), lot.number(), lot.companyCode(), lot.status(), lot.partnerId(), lot.docDate(), lot.currency(), lot.amount(), m, lot.createdBy(), lot.createdAt(), actor, Instant.now(clock), lot.version());
        store().update(u);
        return u;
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
