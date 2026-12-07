package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Reads that cross modules, always as the caller through the document engine: the requirements traceability matrix (PLM-006) and the digital product record with as-built capture from a production order (PLM-007). */
@Service
public class PlmTraceFlows {
    private static final Set<String> DEAD = Set.of("OBSOLETE", "CANCELLED", "REJECTED", "WITHDRAWN", "REVOKED");
    private final DocEngine engine;
    private final ConfigApi config;

    public PlmTraceFlows(DocEngine engine, ConfigApi config) { this.engine = engine; this.config = config; }

    private Map<String, Object> resolve(Doc link, Principal by) {
        Map<String, Object> o = new LinkedHashMap<>();
        String module = Data.str(link.data(), "module"), kind = Data.str(link.data(), "docKind"), number = Data.str(link.data(), "docNumber");
        o.put("link", link.number()); o.put("module", module); o.put("kind", kind); o.put("number", number); o.put("note", Data.str(link.data(), "note") == null ? "" : Data.str(link.data(), "note"));
        try { Doc t = engine.get(module, kind, number, by); o.put("status", t.status()); }
        catch (PlatformException e) { o.put("status", "UNAVAILABLE"); o.put("unavailable", e.getMessage()); }
        return o;
    }

    /** One row per requirement with its design elements and test evidence read live from the linked documents. */
    public Map<String, Object> matrix(String source, String status, String material, Principal by) {
        Set<String> passing = Set.copyOf(config.stringList(PlmConfigKeys.RTM_EVIDENCE_STATUSES, null));
        List<Doc> reqs = engine.list("plm", PlmDocTypes.REQUIREMENT, RecordStore.Query.of(PlmDocTypes.REQUIREMENT).status(status).limit(1000), by);
        List<Doc> links = engine.list("plm", PlmDocTypes.TRACELINK, RecordStore.Query.of(PlmDocTypes.TRACELINK).status("ACTIVE").limit(5000), by);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Long> byState = new LinkedHashMap<>();
        for (Doc r : reqs) {
            if (source != null && !source.isBlank() && !source.equals(Data.str(r.data(), "source"))) continue;
            if (material != null && !material.isBlank() && !material.equals(Data.str(r.data(), "material"))) continue;
            List<Map<String, Object>> design = new ArrayList<>(), evidence = new ArrayList<>();
            for (Doc l : links) {
                if (!r.number().equals(Data.str(l.data(), "requirement"))) continue;
                Map<String, Object> t = resolve(l, by);
                boolean dead = DEAD.contains(String.valueOf(t.get("status")));
                if ("DESIGN".equals(Data.str(l.data(), "role"))) { t.put("live", !dead && !"UNAVAILABLE".equals(t.get("status"))); design.add(t); }
                else { t.put("passing", passing.contains(String.valueOf(t.get("status")))); evidence.add(t); }
            }
            boolean designed = design.stream().anyMatch(x -> Boolean.TRUE.equals(x.get("live")));
            boolean allPass = !evidence.isEmpty() && evidence.stream().allMatch(x -> Boolean.TRUE.equals(x.get("passing")));
            String state = r.status().equals("WITHDRAWN") ? "WITHDRAWN" : !designed ? "UNCOVERED" : evidence.isEmpty() ? "DESIGNED" : allPass ? "VERIFIED" : "IN_VERIFICATION";
            byState.merge(state, 1L, Long::sum);
            List<String> gaps = new ArrayList<>();
            if (!"WITHDRAWN".equals(state)) {
                if (!designed) gaps.add(design.isEmpty() ? "No design element is linked." : "Every linked design element is obsolete or not visible to you.");
                if (evidence.isEmpty()) gaps.add("No test evidence is linked.");
                else if (!allPass) gaps.add("Evidence is not passing yet: " + evidence.stream().filter(x -> !Boolean.TRUE.equals(x.get("passing"))).map(x -> x.get("kind") + " " + x.get("number") + " is " + x.get("status")).toList());
            }
            rows.add(Data.mapOf("requirement", r.number(), "title", Data.str(r.data(), "title"), "source", Data.str(r.data(), "source"), "reference", Data.str(r.data(), "reference") == null ? "" : Data.str(r.data(), "reference"),
                    "priority", Data.str(r.data(), "priority"), "status", r.status(), "material", Data.str(r.data(), "material") == null ? "" : Data.str(r.data(), "material"), "state", state, "design", design, "evidence", evidence, "gaps", gaps));
        }
        long active = rows.stream().filter(x -> !"WITHDRAWN".equals(x.get("state"))).count();
        long covered = active - byState.getOrDefault("UNCOVERED", 0L), verified = byState.getOrDefault("VERIFIED", 0L);
        return Data.mapOf("rows", rows, "byState", byState, "activeRequirements", active, "designCoveragePct", active == 0 ? 0L : covered * 100 / active, "verifiedPct", active == 0 ? 0L : verified * 100 / active,
                "passingStatuses", new ArrayList<>(passing).stream().sorted().toList());
    }

    // ---- as-built capture and the digital product record --------------------------------------------------------------------------------

    /** Opens an as-built record from a production order: the actual components are what was issued (scaled to the quantity covered), the as-designed BOM is the one the order used. */
    @Transactional
    public Doc captureFromOrder(String order, String serial, String batch, Object qty, Principal by) {
        Doc o = engine.get("pp", "PRODORDER", order, by);
        if (List.of("CREATED", "RELEASED", "CANCELLED").contains(o.status())) throw new PlatformException.Conflict("Production order " + o.number() + " is " + o.status() + "; as-built capture starts once production has begun.");
        long orderQty = Data.lng(o.data(), "qtyMilli") == 0 ? 1000 : Data.lng(o.data(), "qtyMilli");
        long units = qty == null ? (serial != null ? 1000 : orderQty) : Qty.milli(qty);
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(o.data())) {
            long issued = Data.lng(l, "issuedMilli");
            if (issued <= 0) continue;
            long q = Math.round((double) issued * units / orderQty);
            if (q <= 0) continue;
            Map<String, Object> x = new LinkedHashMap<>();
            x.put("component", Data.str(l, "component")); x.put("qty", Qty.of(q)); if (Data.str(l, "uom") != null) x.put("uom", Data.str(l, "uom"));
            lines.add(x);
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("material", Data.str(o.data(), "material")); h.put("plant", Data.str(o.data(), "plant")); h.put("qty", Qty.of(units)); h.put("productionOrder", o.number());
        if (serial != null) h.put("serial", serial);
        if (batch != null) h.put("batch", batch);
        if (Data.str(o.data(), "bom") != null) h.put("bom", Data.str(o.data(), "bom"));
        if (o.docDate() != null) h.put("builtOn", o.docDate().toString());
        return engine.create("plm", PlmDocTypes.ASBUILT, h, lines, by);
    }

    /** Everything known about one built unit or batch: as-built records, their seals, the production order, the attached inspection and other documents, and the engineering changes of the BOM. */
    public Map<String, Object> productRecord(String material, String serial, String batch, Principal by) {
        if (material == null || material.isBlank()) throw new PlatformException.Invalid("Give the product (material).");
        if ((serial == null || serial.isBlank()) && (batch == null || batch.isBlank())) throw new PlatformException.Invalid("Give a serial number or a batch.");
        List<Map<String, Object>> records = new ArrayList<>();
        for (Doc r : engine.list("plm", PlmDocTypes.ASBUILT, RecordStore.Query.of(PlmDocTypes.ASBUILT).data("material", material).limit(1000), by)) {
            if (serial != null && !serial.isBlank() && !serial.equals(Data.str(r.data(), "serial"))) continue;
            if (batch != null && !batch.isBlank() && !batch.equals(Data.str(r.data(), "batch"))) continue;
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("record", r.number()); rec.put("status", r.status()); rec.put("serial", Data.str(r.data(), "serial") == null ? "" : Data.str(r.data(), "serial")); rec.put("batch", Data.str(r.data(), "batch") == null ? "" : Data.str(r.data(), "batch"));
            rec.put("builtOn", Data.str(r.data(), "builtOn") == null ? "" : Data.str(r.data(), "builtOn")); rec.put("components", Data.lines(r.data()).stream().map(l -> Data.mapOf("component", Data.str(l, "component"), "qtyMilli", Data.lng(l, "qtyMilli"), "batch", Data.str(l, "batch") == null ? "" : Data.str(l, "batch"),
                    "serial", Data.str(l, "serial") == null ? "" : Data.str(l, "serial"), "supplierLot", Data.str(l, "supplierLot") == null ? "" : Data.str(l, "supplierLot"))).toList());
            rec.put("deviations", r.data().get("deviations")); rec.put("seal", r.data().get("seal") instanceof Map<?, ?> m ? m.get("hash") : "");
            rec.put("sealValid", "SEALED".equals(r.status()) || "SUPERSEDED".equals(r.status()) ? asBuiltVerify(r) : null);
            String po = Data.str(r.data(), "productionOrder");
            if (po != null) rec.put("productionOrder", linked("pp", "PRODORDER", po, by));
            List<Map<String, Object>> att = new ArrayList<>();
            for (Map<String, Object> a : DocumentControlService.listOf(r, "attachments")) att.add(linked(Data.str(a, "module"), Data.str(a, "kind"), Data.str(a, "number"), by));
            rec.put("attachments", att);
            String bom = Data.str(r.data(), "bom");
            if (bom != null) {
                rec.put("bom", bom);
                List<Map<String, Object>> changes = new ArrayList<>();
                try {
                    for (Doc c : engine.list("plm", PlmDocTypes.CHANGE, RecordStore.Query.of(PlmDocTypes.CHANGE).limit(1000), by))
                        if (bom.equals(Data.str(c.data(), "targetBom")) || (material.equals(Data.str(c.data(), "material")) && "IMPLEMENTED".equals(c.status()))) changes.add(Data.mapOf("change", c.number(), "title", Data.str(c.data(), "title"), "status", c.status()));
                } catch (PlatformException e) { rec.put("changesUnavailable", e.getMessage()); }
                rec.put("changes", changes);
            }
            records.add(rec);
        }
        return Data.mapOf("material", material, "serial", serial == null ? "" : serial, "batch", batch == null ? "" : batch, "records", records, "found", (long) records.size());
    }

    private boolean asBuiltVerify(Doc r) {
        Map<String, Object> s = r.data().get("seal") instanceof Map<?, ?> m ? castMap(m) : null;
        return s != null && AsBuiltService.seal(r).equals(Data.str(s, "hash"));
    }

    @SuppressWarnings("unchecked") private static Map<String, Object> castMap(Map<?, ?> m) { return (Map<String, Object>) m; }

    private Map<String, Object> linked(String module, String kind, String number, Principal by) {
        Map<String, Object> o = Data.mapOf("module", module, "kind", kind, "number", number);
        try { o.put("status", engine.get(module, kind, number, by).status()); } catch (PlatformException e) { o.put("status", "UNAVAILABLE"); o.put("unavailable", e.getMessage()); }
        return o;
    }
}
