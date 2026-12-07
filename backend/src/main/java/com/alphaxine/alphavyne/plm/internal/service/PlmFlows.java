package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Implementing an approved change and the impact analysis across planning and quality documents (read through the document engine as the caller, so permissions apply). */
@Service
public class PlmFlows {
    private final DocEngine engine;

    public PlmFlows(DocEngine engine) { this.engine = engine; }

    /** Releases the new BOM and/or routing the change names, then marks the change implemented. */
    @Transactional
    public Doc implement(String change, Principal by) {
        Doc ch = engine.get("plm", PlmDocTypes.CHANGE, change, by);
        if (!"APPROVED".equals(ch.status())) throw new PlatformException.Conflict("Change " + ch.number() + " is " + ch.status() + "; only an approved change can be implemented.");
        if (Data.str(ch.data(), "targetBom") != null) engine.transition("plm", PlmDocTypes.BOM, Data.str(ch.data(), "targetBom"), "release", Map.of("change", ch.number()), by);
        if (Data.str(ch.data(), "targetRouting") != null) engine.transition("plm", PlmDocTypes.ROUTING, Data.str(ch.data(), "targetRouting"), "release", Map.of("change", ch.number()), by);
        return engine.transition("plm", PlmDocTypes.CHANGE, ch.number(), "implement", Map.of(), by);
    }

    /** Creates the manufacturing BOM from a transformation whose gates are all approved and publishes the transformation (the BOM itself is released later through the normal BOM release). */
    @Transactional
    public Doc publishMbom(String number, Principal by) {
        Doc x = engine.get("plm", PlmDocTypes.MBOMXFORM, number, by);
        if (!"IN_REVIEW".equals(x.status())) throw new PlatformException.Conflict("Transformation " + x.number() + " is " + x.status() + "; only one in review can be published.");
        List<String> open = new ArrayList<>();
        for (Object g : x.data().get("gates") instanceof List<?> l ? l : List.of()) if (g instanceof Map<?, ?> gm && !"APPROVED".equals(String.valueOf(gm.get("status")))) open.add(gm.get("gate") + " is " + gm.get("status"));
        if (!open.isEmpty() || !(x.data().get("gates") instanceof List<?> gl) || gl.isEmpty()) throw new PlatformException.Invalid("Not every review gate is approved: " + (open.isEmpty() ? "none was run" : open) + ".");
        Doc e = engine.get("plm", PlmDocTypes.BOM, Data.str(x.data(), "ebom"), by);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("material", Data.str(e.data(), "material")); h.put("plant", Data.str(x.data(), "targetPlant")); h.put("version", Data.str(x.data(), "mbomVersion")); h.put("validFrom", Data.str(x.data(), "validFrom"));
        h.put("baseQty", e.data().get("baseQty")); h.put("uom", Data.str(e.data(), "uom")); h.put("bomType", "MBOM"); h.put("transformation", x.number());
        if (Data.str(e.data(), "family") != null) h.put("family", Data.str(e.data(), "family"));
        h.put("note", "Created from " + x.number() + " (EBOM " + e.number() + " " + Data.str(e.data(), "version") + ")");
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(x.data())) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("component", Data.str(l, "component")); o.put("qty", l.get("qty")); o.put("uom", Data.str(l, "uom")); if (l.get("scrapBp") != null) o.put("scrapBp", l.get("scrapBp"));
            lines.add(o);
        }
        Doc bom = engine.create("plm", PlmDocTypes.BOM, h, lines, by);
        return engine.transition("plm", PlmDocTypes.MBOMXFORM, x.number(), "publish", Map.of("mbom", bom.number()), by);
    }

    private static final String[][] SOURCES = {{"pp", "PLANORDER", "Open planned orders", "OPEN"}, {"pp", "PRODORDER", "Production orders not yet completed", "CREATED,RELEASED,IN_PROGRESS,DELIVERED"}, {"qm", "INSPPLAN", "Active inspection plans", "ACTIVE"},
            {"mm", "PR", "Open purchase requisitions", "DRAFT,APPROVED"}, {"mm", "PO", "Open purchase orders", "RELEASED,PARTIALLY_RECEIVED"}};

    /** Open documents that use the product or its components. Document types of modules that are not installed or not readable by the caller are reported, never hidden. */
    public Map<String, Object> impact(String change, Principal by) {
        Doc ch = engine.get("plm", PlmDocTypes.CHANGE, change, by);
        String product = Data.str(ch.data(), "material");
        java.util.Set<String> materials = new java.util.LinkedHashSet<>(List.of(product));
        for (String k : new String[] {"targetBom"}) {
            String n = Data.str(ch.data(), k);
            if (n != null) for (Map<String, Object> l : Data.lines(engine.get("plm", PlmDocTypes.BOM, n, by).data())) materials.add(Data.str(l, "component"));
        }
        List<Map<String, Object>> sections = new ArrayList<>();
        for (String[] s : SOURCES) {
            Map<String, Object> sec = new LinkedHashMap<>();
            sec.put("title", s[2]);
            List<Object> rows = new ArrayList<>();
            try {
                for (String st : s[3].split(",")) for (Doc d : engine.list(s[0], s[1], RecordStore.Query.of(s[1]).status(st).limit(1000), by)) {
                    boolean hit = materials.contains(Data.str(d.data(), "material"));
                    if (!hit) for (Map<String, Object> l : Data.lines(d.data())) if (materials.contains(Data.str(l, "material")) || materials.contains(Data.str(l, "component"))) hit = true;
                    if (hit) rows.add(Data.mapOf("number", d.number(), "status", d.status(), "material", Data.str(d.data(), "material") == null ? "" : Data.str(d.data(), "material")));
                }
                sec.put("rows", rows);
            } catch (PlatformException e) {
                sec.put("rows", List.of()); sec.put("unavailable", "Not available to you or not installed: " + e.getMessage());
            }
            sections.add(sec);
        }
        return Data.mapOf("change", ch.number(), "product", product, "materialsChecked", new ArrayList<>(materials), "sections", sections);
    }
}
