package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.masterdata.api.MasterDataDirectory;
import com.alphaxine.alphavyne.platform.records.api.DocEngine;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creating the extraction document from a model revision and the draft EBOM from a reviewed extraction (both through the document engine as the caller, so permissions apply). */
@Service
public class BomExtractionFlows {
    private final DocEngine engine;
    private final BomExtractionService extraction;
    private final MasterDataDirectory master;
    private final Clock clock;

    public BomExtractionFlows(DocEngine engine, BomExtractionService extraction, MasterDataDirectory master, Clock clock) { this.engine = engine; this.extraction = extraction; this.master = master; this.clock = clock; }

    @Transactional
    public Doc extract(String document, String rev, String material, String plant, Principal by) {
        Doc d = engine.get("plm", PlmDocTypes.DOCUMENT, document, by);
        BomExtractionService.Extraction x = extraction.extract(d, rev, by);
        Map<String, Object> header = new java.util.LinkedHashMap<>(Data.mapOf("document", d.number(), "rev", rev == null || rev.isBlank() ? latest(d) : rev.toUpperCase(java.util.Locale.ROOT), "material", material, "plant", plant, "provider", x.provider()));
        if (!x.notes().isEmpty()) header.put("notes", String.join("\n", x.notes()));
        List<Map<String, Object>> lines = new ArrayList<>();
        for (Map<String, Object> l : x.lines()) lines.add(l);
        Doc created = engine.create("plm", PlmDocTypes.BOMXTRACT, header, lines, by);
        return created;
    }

    private static String latest(Doc d) {
        List<?> revs = d.data().get("revisions") instanceof List<?> l ? l : List.of();
        return revs.isEmpty() || !(revs.get(revs.size() - 1) instanceof Map<?, ?> m) ? "A" : String.valueOf(m.get("rev"));
    }

    /** A single-level draft EBOM from the lines at level 1 (children of the top assembly); every one of them must be mapped to a material. */
    @Transactional
    public Doc createBom(String number, Principal by) {
        Doc x = engine.get("plm", PlmDocTypes.BOMXTRACT, number, by);
        if (!"DRAFT".equals(x.status())) throw new PlatformException.Conflict("Extraction " + x.number() + " is " + x.status() + "; only a draft extraction can create a BOM.");
        List<Map<String, Object>> comps = new ArrayList<>();
        List<String> unmapped = new ArrayList<>();
        long deeper = 0;
        for (Map<String, Object> l : Data.lines(x.data())) {
            long level = l.get("level") == null ? 1 : Data.lng(l, "level");
            if (level == 0) continue;
            if (level > 1) { deeper++; continue; }
            String mat = Data.str(l, "material");
            if (mat == null) { unmapped.add(Data.str(l, "partNumber")); continue; }
            comps.add(Data.mapOf("component", mat, "qty", l.get("qty"), "uom", master.materialBaseUom(mat).orElse("EA")));
        }
        if (!unmapped.isEmpty()) throw new PlatformException.Invalid("Map every component to a material first; not mapped: " + String.join(", ", unmapped) + ".");
        if (comps.isEmpty()) throw new PlatformException.Invalid("The extraction has no level-1 components to create a BOM from.");
        String product = Data.str(x.data(), "material");
        Map<String, Object> h = new java.util.LinkedHashMap<>(Data.mapOf("material", product, "plant", Data.str(x.data(), "plant"), "version", "AI-" + x.number(), "validFrom", LocalDate.now(clock.withZone(ZoneOffset.UTC)).toString(), "baseQty", 1,
                "uom", master.materialBaseUom(product).orElse("EA"), "bomType", "EBOM", "note", "Draft created from model extraction " + x.number() + (deeper > 0 ? "; " + deeper + " deeper-level part(s) need their own BOMs" : "") + ". Review before release."));
        Doc bom = engine.create("plm", PlmDocTypes.BOM, h, comps, by);
        return engine.transition("plm", PlmDocTypes.BOMXTRACT, x.number(), "confirm", Map.of("bom", bom.number()), by);
    }
}
