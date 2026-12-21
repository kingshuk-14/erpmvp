package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.api.PlmW4;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** BOM copy and mass replacement (PLM-R10) run as the signed-in user through the document engine; the result is always a draft that goes through the normal release. */
@Service
public class PlmW4Flows {
    private final DocEngine engine;
    private final ConfigApi config;

    public PlmW4Flows(DocEngine engine, ConfigApi config) { this.engine = engine; this.config = config; }

    private void need() { if (!config.bool(PlmW4.CFG_BOM_TOOLS, null)) throw new PlatformException.Invalid("BOM copy and mass replacement are switched off (configuration " + PlmW4.CFG_BOM_TOOLS + ")."); }

    private static Map<String, Object> clone(Doc src, Map<String, Object> over) {
        Map<String, Object> h = new LinkedHashMap<>();
        for (String k : List.of("material", "plant", "version", "validFrom", "baseQty", "uom", "bomType", "family", "usage", "alternative", "lotFromQty", "lotToQty", "note")) if (src.data().get(k) != null) h.put(k, src.data().get(k));
        h.putAll(over);
        h.put("note", "Copy of " + src.number() + (Data.str(over, "note") == null ? "" : " - " + Data.str(over, "note")));
        return h;
    }

    private static List<Map<String, Object>> lines(Doc src) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> l : Data.lines(src.data())) {
            Map<String, Object> o = new LinkedHashMap<>();
            for (String k : List.of("component", "qty", "uom", "scrapBp", "itemCategory", "phantom", "itemValidFrom", "itemValidTo", "operation", "backflush", "itemNo", "document")) if (l.get(k) != null) o.put(k, l.get(k));
            out.add(o);
        }
        return out;
    }

    /** A new draft BOM from an existing one for another plant, version, alternative, product or valid-from date (the target must differ in at least one of product, plant, version or alternative). */
    @Transactional
    public Doc copy(String bom, Map<String, Object> over, Principal by) {
        need();
        Doc src = engine.get("plm", PlmDocTypes.BOM, bom, by);
        Map<String, Object> o = new LinkedHashMap<>();
        for (String k : List.of("material", "plant", "version", "validFrom", "alternative")) if (over.get(k) != null && !String.valueOf(over.get(k)).isBlank()) o.put(k, over.get(k));
        if (o.isEmpty()) throw new PlatformException.Invalid("Name what differs in the copy: product, plant, version, alternative or valid-from date.");
        if (Data.str(o, "version") == null && Data.str(o, "plant") == null && Data.str(o, "material") == null && Data.str(o, "alternative") == null) throw new PlatformException.Invalid("The copy needs another version, plant, product or alternative.");
        o.put("note", Data.str(over, "note"));
        return engine.create("plm", PlmDocTypes.BOM, clone(src, o), lines(src), by);
    }

    /** Replaces a component in a list of BOMs: each becomes a new DRAFT copy with the component replaced (the originals are untouched; release goes through the normal rules). BOMs that do not use the component are reported as skipped; any other refusal aborts the whole run. */
    @Transactional
    public Map<String, Object> massReplace(List<String> boms, String from, String to, String version, String validFrom, Principal by) {
        need();
        if (from == null || to == null || from.isBlank() || to.isBlank() || from.equals(to)) throw new PlatformException.Invalid("Name the component to replace and a different one to use instead.");
        if (version == null || version.isBlank() || validFrom == null || validFrom.isBlank()) throw new PlatformException.Invalid("The new drafts need a version and a valid-from date.");
        if (boms == null || boms.isEmpty() || boms.size() > 200) throw new PlatformException.Invalid("Give between 1 and 200 BOMs.");
        List<String> created = new ArrayList<>();
        Map<String, String> skipped = new LinkedHashMap<>();
        for (String n : boms) {
            Doc src = engine.get("plm", PlmDocTypes.BOM, n, by);
            List<Map<String, Object>> ls = lines(src);
            long hits = ls.stream().filter(l -> from.equals(Data.str(l, "component"))).count();
            if (hits == 0) { skipped.put(n, "does not use " + from); continue; }
            if (ls.stream().anyMatch(l -> to.equals(Data.str(l, "component")))) { skipped.put(n, "already uses " + to + "; combine the quantities by hand"); continue; }
            if (to.equals(Data.str(src.data(), "material"))) { skipped.put(n, "the product cannot be its own component"); continue; }
            for (Map<String, Object> l : ls) if (from.equals(Data.str(l, "component"))) l.put("component", to);
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("version", version); o.put("validFrom", validFrom); o.put("note", from + " replaced by " + to);
            created.add(engine.create("plm", PlmDocTypes.BOM, clone(src, o), ls, by).number());   // a refusal aborts the whole run (nothing half done)
        }
        return Data.mapOf("created", created, "skipped", skipped);
    }
}
