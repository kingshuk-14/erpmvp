package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Reusable standard-parts library shared across product families (PLM-008): one library record per material, an approval and deprecation lifecycle with a named replacement, and usage by product family. */
@Service
public class StandardPartService {
    private final RecordStores stores;

    public StandardPartService(RecordStores stores) { this.stores = stores; }

    RecordStore store() { return stores.of("plm"); }

    public Doc beforeSave(Doc d, boolean creating) {
        String material = Data.str(d.data(), "material");
        for (Doc o : store().list(RecordStore.Query.of(PlmDocTypes.STDPART).data("material", material).limit(10)))
            if (!o.number().equals(d.number()) && !"OBSOLETE".equals(o.status())) throw new PlatformException.Invalid("Material " + material + " is already in the library as " + o.number() + "; each material has one library record.");
        return d;
    }

    public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        switch (action) {
            case "deprecate" -> {
                String rep = Data.str(p, "replacement");
                if (rep != null) {
                    Doc r = store().find(PlmDocTypes.STDPART, rep).orElseThrow(() -> new PlatformException.Invalid("Replacement " + rep + " is not a library part."));
                    if (r.number().equals(d.number())) throw new PlatformException.Invalid("A part cannot replace itself.");
                    if (!"APPROVED".equals(r.status())) throw new PlatformException.Invalid("Replacement " + rep + " is " + r.status() + "; it must be approved.");
                    return d.put("replacement", Data.str(r.data(), "material")).put("replacementPart", r.number()).put("deprecationReason", Data.str(p, "reason"));
                }
                return d.put("deprecationReason", Data.str(p, "reason"));
            }
            case "obsolete" -> { return d.put("obsoleteReason", Data.str(p, "reason")); }
            default -> { return d; }
        }
    }

    /** Where the part is used: BOMs (released, draft, obsolete) containing its material, grouped by product family. */
    public Map<String, Object> usage(Doc part) {
        String material = Data.str(part.data(), "material");
        List<Map<String, Object>> boms = new ArrayList<>();
        Map<String, Long> byFamily = new LinkedHashMap<>();
        Set<String> products = new LinkedHashSet<>();
        for (Doc b : store().list(RecordStore.Query.of(PlmDocTypes.BOM).limit(2000))) {
            if (Data.lines(b.data()).stream().noneMatch(l -> material.equals(Data.str(l, "component")))) continue;
            String fam = Data.str(b.data(), "family") == null ? "(no family)" : Data.str(b.data(), "family");
            boms.add(Data.mapOf("bom", b.number(), "product", Data.str(b.data(), "material"), "plant", Data.str(b.data(), "plant"), "version", Data.str(b.data(), "version"), "status", b.status(), "family", fam));
            byFamily.merge(fam, 1L, Long::sum); products.add(Data.str(b.data(), "material"));
        }
        List<String> permitted = StandardPartRules.families(part);
        return Data.mapOf("part", part.number(), "material", material, "status", part.status(), "bomCount", (long) boms.size(), "productCount", (long) products.size(), "byFamily", byFamily,
                "permittedFamilies", permitted, "boms", boms);
    }
}
