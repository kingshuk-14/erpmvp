package com.alphaxine.alphavyne.plm.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import com.alphaxine.alphavyne.plm.internal.config.PlmConfigKeys;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** What the standard-parts library says about the components of a BOM (PLM-008): deprecated or obsolete parts and parts restricted to other product families. */
final class StandardPartRules {
    private StandardPartRules() {}

    static List<String> families(Doc part) {
        String f = Data.str(part.data(), "families");
        if (f == null || f.isBlank()) return List.of();
        return Arrays.stream(f.split(",")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    /** The library part that stands for a material, if any (one record per material). */
    static Doc partOf(RecordStore store, String material) {
        return store.list(RecordStore.Query.of(PlmDocTypes.STDPART).data("material", material).limit(5)).stream().filter(p -> !"CANCELLED".equals(p.status())).findFirst().orElse(null);
    }

    static List<String> findings(RecordStore store, Doc bom) {
        List<String> out = new ArrayList<>();
        String family = Data.str(bom.data(), "family");
        for (Map<String, Object> l : Data.lines(bom.data())) {
            String c = Data.str(l, "component");
            Doc part = partOf(store, c);
            if (part == null) continue;
            switch (part.status()) {
                case "DEPRECATED", "OBSOLETE" -> {
                    String rep = Data.str(part.data(), "replacement");
                    out.add("Component " + c + " is a " + part.status().toLowerCase(java.util.Locale.ROOT) + " standard part (" + part.number() + ")" + (rep == null ? "." : "; use " + rep + " instead."));
                }
                case "DRAFT" -> out.add("Component " + c + " is a standard part (" + part.number() + ") that has not been approved yet.");
                default -> {
                    List<String> fams = families(part);
                    if (!fams.isEmpty() && (family == null || !fams.contains(family))) out.add("Component " + c + " is a standard part (" + part.number() + ") limited to the product families " + fams + (family == null ? "; this BOM names no family." : ", not " + family + "."));
                }
            }
        }
        return out;
    }

    static void checkBom(RecordStore store, ConfigApi config, Doc bom) {
        if (!config.bool(PlmConfigKeys.STD_BLOCK_DEPRECATED, null)) return;
        List<String> f = findings(store, bom);
        if (!f.isEmpty()) throw new PlatformException.Invalid(f);
    }
}
