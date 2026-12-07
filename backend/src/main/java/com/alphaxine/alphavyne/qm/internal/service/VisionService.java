package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.audit.api.AuditEvent;
import com.alphaxine.alphavyne.platform.audit.api.AuditLog;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.api.VisionInspectionProvider;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Computer-vision defect checkpoints (QM-007, PP-006). A checkpoint (reference data) names the production line, process step, provider and model, the defect classes that count and
 * the confidence at which a defect fails the item. Recording a result sends only the image reference to the provider (SPI {@link VisionInspectionProvider}) and stores verdict PASS,
 * FAIL (a counted defect at or above the confidence threshold) or REVIEW (only lower-confidence defects, a person decides). A person can always confirm or overturn the result;
 * a failed item raises a non-conformance report when the checkpoint says so. The provider never changes stock, orders or usage decisions by itself.
 */
@Service
public class VisionService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final NumberingApi numbering;
    private final AuditLog audit;
    private final Clock clock;
    private final List<VisionInspectionProvider> providers;
    private final List<com.alphaxine.alphavyne.qm.api.ProductionOperationLookup> productionLookups;

    public VisionService(RecordStores stores, ConfigApi config, NumberingApi numbering, AuditLog audit, Clock clock, List<VisionInspectionProvider> providers, List<com.alphaxine.alphavyne.qm.api.ProductionOperationLookup> productionLookups) {
        this.stores = stores; this.config = config; this.numbering = numbering; this.audit = audit; this.clock = clock; this.providers = providers; this.productionLookups = productionLookups;
    }

    /** The reasons an operation of a production order is held by vision checkpoints: a checkpoint that holds the step needs a latest result for the order whose final verdict is PASS (a result awaiting review holds too). */
    static List<String> holds(RecordStore store, String order, String operation) {
        List<String> out = new ArrayList<>();
        List<Doc> results = store.list(RecordStore.Query.of(QmDocTypes.VISIONRESULT).limit(100000));
        for (Doc cp : store.list(RecordStore.Query.of("ref." + QmDocTypes.VISION_CHECKPOINT).limit(2000))) {
            if ("INACTIVE".equals(cp.status()) || !Boolean.TRUE.equals(cp.data().get("holdsOperation")) || !operation.equals(Data.str(cp.data(), "processStep"))) continue;
            Doc latest = null;
            for (Doc r : results) if (cp.number().equals(Data.str(r.data(), "checkpoint")) && order.equals(Data.str(r.data(), "productionOrder")) && operation.equals(Data.str(r.data(), "operation")) && (latest == null || r.number().compareTo(latest.number()) > 0)) latest = r;
            if (latest == null) out.add("Vision checkpoint " + cp.number() + " needs a result for this order and operation before the operation can be confirmed.");
            else if (!"PASS".equals(Data.str(latest.data(), "finalVerdict"))) out.add("Vision result " + latest.number() + " of checkpoint " + cp.number() + " is " + (Data.str(latest.data(), "finalVerdict") == null ? "awaiting review" : Data.str(latest.data(), "finalVerdict")) + "; the operation is held until a result passes.");
        }
        return out;
    }

    private RecordStore store() { return stores.of("qm"); }

    private Doc checkpoint(String code) {
        return store().find("ref." + QmDocTypes.VISION_CHECKPOINT, code).filter(r -> !"INACTIVE".equals(r.status())).orElseThrow(() -> new PlatformException.Invalid("Vision checkpoint " + code + " not found or switched off."));
    }

    public Doc beforeSave(Doc d, String by, boolean creating) {
        if (!creating) return d;
        Doc cp = checkpoint(Data.str(d.data(), "checkpoint"));
        String ord = Data.str(d.data(), "productionOrder"), opn = Data.str(d.data(), "operation");
        if (ord != null && !productionLookups.isEmpty()) {
            if (productionLookups.stream().noneMatch(l -> l.orderExists(ord))) throw new PlatformException.Invalid("Production order " + ord + " does not exist.");
            if (opn != null && productionLookups.stream().noneMatch(l -> l.hasOperation(ord, opn))) throw new PlatformException.Invalid("Production order " + ord + " has no operation " + opn + " in its routing.");
        }
        String pid = Data.str(cp.data(), "provider") == null ? config.string(QmConfig.Keys.VISION_PROVIDER, null) : Data.str(cp.data(), "provider");
        VisionInspectionProvider prov = providers.stream().filter(p -> p.id().equalsIgnoreCase(pid)).findFirst().orElseThrow(() -> new PlatformException.Invalid("No vision provider '" + pid + "' is installed."));
        List<String> classes = Data.str(cp.data(), "defectClasses") == null ? List.of() : Arrays.stream(Data.str(cp.data(), "defectClasses").split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        long min = cp.data().get("minConfidenceBp") == null ? config.number(QmConfig.Keys.VISION_MIN_CONF, null) : Data.lng(cp.data(), "minConfidenceBp");
        VisionInspectionProvider.Result r;
        try { r = prov.inspect(new VisionInspectionProvider.Request(cp.number(), Data.str(cp.data(), "model"), Data.str(d.data(), "imageRef"), classes)); }
        catch (RuntimeException e) { throw new PlatformException.Invalid("The vision provider " + prov.id() + " failed: " + e.getMessage()); }
        List<Map<String, Object>> defects = new ArrayList<>();
        boolean fail = false;
        for (VisionInspectionProvider.Defect x : r.defects()) {
            boolean counts = x.confidenceBp() >= min;
            fail |= counts;
            defects.add(Data.mapOf("type", x.type(), "confidenceBp", (long) x.confidenceBp(), "region", x.region(), "failsItem", counts));
        }
        String verdict = defects.isEmpty() ? "PASS" : fail ? "FAIL" : "REVIEW";
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("verdict", verdict); m.put("defects", defects); m.put("confidenceBp", (long) r.overallConfidenceBp()); m.put("provider", prov.id()); m.put("model", Data.str(cp.data(), "model")); m.put("modelVersion", r.modelVersion());
        m.put("minConfidenceBp", min); m.put("productionLine", Data.str(cp.data(), "productionLine")); m.put("processStep", Data.str(cp.data(), "processStep")); m.put("finalVerdict", "REVIEW".equals(verdict) ? null : verdict);
        Doc out = d.withData(m);
        if ("FAIL".equals(verdict) && "RAISE_NCR".equals(Data.str(cp.data(), "onFail"))) m.put("ncr", raiseNcr(d, cp, defects, by));
        return out.withData(m);
    }

    public Doc onReview(Doc d, Map<String, Object> p, String by) {
        String decision = Data.str(p, "decision"), verdict = "CONFIRM_FAIL".equals(decision) ? "FAIL" : "PASS";
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("decision", decision); m.put("reviewNote", Data.str(p, "note")); m.put("reviewedBy", by); m.put("reviewedAt", Instant.now(clock).toString());
        m.put("overturned", !verdict.equals(Data.str(d.data(), "verdict")) && !"REVIEW".equals(Data.str(d.data(), "verdict"))); m.put("finalVerdict", verdict);
        if ("FAIL".equals(verdict) && Data.str(d.data(), "ncr") == null) {
            Doc cp = checkpoint(Data.str(d.data(), "checkpoint"));
            if ("RAISE_NCR".equals(Data.str(cp.data(), "onFail"))) {
                m.put("ncr", raiseNcr(d, cp, defectList(d), by));
            }
        }
        return d.withData(m);
    }

    private static List<Map<String, Object>> defectList(Doc d) { return Data.lines(Map.of("lines", d.data().get("defects") == null ? List.of() : d.data().get("defects"))); }

    private String raiseNcr(Doc d, Doc cp, List<Map<String, Object>> defects, String by) {
        String types = String.join(", ", defects.stream().map(x -> String.valueOf(x.get("type"))).distinct().toList());
        Map<String, Object> n = Data.mapOf("title", "Vision checkpoint " + cp.number() + " failed an item (" + types + ")", "severity", "MAJOR", "visionResult", d.number(),
                "description", "Checkpoint " + cp.number() + " (" + Data.str(cp.data(), "name") + ", line " + Data.str(cp.data(), "productionLine") + ", step " + Data.str(cp.data(), "processStep") + ") reported " + types + " on image " + Data.str(d.data(), "imageRef")
                        + (Data.str(d.data(), "productionOrder") == null ? "" : ", production order " + Data.str(d.data(), "productionOrder")) + ".");
        if (Data.str(d.data(), "material") != null) n.put("material", Data.str(d.data(), "material"));
        Instant at = Instant.now(clock);
        Doc ncr = store().insert(new Doc(0, QmDocTypes.NCR, numbering.next("QM_" + QmDocTypes.NCR, "*", 0), null, "OPEN", null, null, null, 0, n, by, at, by, at, 0));
        audit.record(AuditEvent.of(by, "qm", QmDocTypes.NCR + "_CREATED", "QM_" + QmDocTypes.NCR, ncr.number()).withAfter(Data.mapOf("number", ncr.number(), "status", "OPEN")).withDetail("Raised from vision result " + d.number()));
        return ncr.number();
    }

    public List<Doc> resultsForOrder(String order) {
        List<Doc> out = new ArrayList<>();
        for (Doc r : store().list(RecordStore.Query.of(QmDocTypes.VISIONRESULT).limit(100000))) if (order.equals(Data.str(r.data(), "productionOrder"))) out.add(r);
        return out;
    }

    /** Pass/fail/review counts per checkpoint and defect-type counts. */
    public Map<String, Object> summary(String line) {
        Map<String, Map<String, Object>> per = new TreeMap<>();
        Map<String, Long> types = new TreeMap<>();
        for (Doc r : store().list(RecordStore.Query.of(QmDocTypes.VISIONRESULT).limit(100000))) {
            if (line != null && !line.isBlank() && !line.equalsIgnoreCase(Data.str(r.data(), "productionLine"))) continue;
            Map<String, Object> row = per.computeIfAbsent(Data.str(r.data(), "checkpoint"), k -> Data.mapOf("checkpoint", k, "line", Data.str(r.data(), "productionLine"), "step", Data.str(r.data(), "processStep"), "total", 0L, "pass", 0L, "fail", 0L, "review", 0L));
            String v = Data.str(r.data(), "finalVerdict") == null ? "REVIEW" : Data.str(r.data(), "finalVerdict");
            row.merge("total", 1L, (a, b) -> (Long) a + 1);
            row.merge(v.toLowerCase(), 1L, (a, b) -> (Long) a + 1);
            if ("FAIL".equals(v)) for (Map<String, Object> x : defectList(r)) types.merge(String.valueOf(x.get("type")), 1L, Long::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>(per.values());
        for (Map<String, Object> x : rows) x.put("failRateBp", (Long) x.get("total") == 0 ? 0L : (Long) x.get("fail") * 10000 / (Long) x.get("total"));
        return Data.mapOf("rows", rows, "defectTypes", new LinkedHashMap<>(types));
    }
}
