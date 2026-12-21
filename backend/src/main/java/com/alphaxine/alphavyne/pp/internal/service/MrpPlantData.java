package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Plant-level MRP data (PP_MRPDATA, gap wave 4). With pp.mrp.plant_data_enabled off every method answers with the legacy value it is given, so a run is unchanged. Stateless. */
final class MrpPlantData {
    private final RecordStores stores;
    private final ConfigApi config;

    MrpPlantData(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    boolean on() { return config.bool(PpModuleConfig.Keys.PLANT_DATA, null); }

    Optional<Doc> of(String material, String plant) {
        if (!on()) return Optional.empty();
        return stores.of("pp").list(RecordStore.Query.of("ref." + PpDocTypes.MRPDATA).status("ACTIVE").limit(20000)).stream()
                .filter(d -> material.equals(Data.str(d.data(), "material")) && plant.equals(Data.str(d.data(), "plant"))).findFirst();
    }

    /** Materials that have plant data in the plant (they take part in a run even without demand when they have a safety stock). */
    List<String> materialsWithSafety(String plant) {
        List<String> out = new ArrayList<>();
        if (!on()) return out;
        for (Doc d : stores.of("pp").list(RecordStore.Query.of("ref." + PpDocTypes.MRPDATA).status("ACTIVE").limit(20000)))
            if (plant.equals(Data.str(d.data(), "plant")) && d.data().get("safetyStock") != null) out.add(Data.str(d.data(), "material"));
        return out;
    }

    boolean excluded(String material, String plant) { return of(material, plant).map(d -> "ND".equals(Data.str(d.data(), "mrpType"))).orElse(false); }

    String controller(String material, String plant) { return of(material, plant).map(d -> Data.str(d.data(), "controller")).orElse(null); }

    long safety(String material, String plant, long legacy) { return of(material, plant).filter(d -> d.data().get("safetyStock") != null).map(d -> Qty.milli(d.data().get("safetyStock"))).orElse(legacy); }

    String mode(String material, String plant, String legacy) { return of(material, plant).map(d -> Data.str(d.data(), "mode")).filter(x -> x != null && !x.isBlank()).orElse(legacy); }

    /** Working days: in-house time for a made product, planned delivery plus goods receipt processing for a bought one; the legacy lead time when the plant data names none. */
    long lead(String material, String plant, boolean made, long legacyDays) {
        Optional<Doc> d = of(material, plant);
        if (d.isEmpty()) return legacyDays;
        if (made) return d.get().data().get("inhouseDays") != null ? Math.max(0, Data.lng(d.get().data(), "inhouseDays")) : legacyDays;
        boolean any = d.get().data().get("plannedDeliveryDays") != null || d.get().data().get("grProcessingDays") != null;
        return any ? Math.max(0, Data.lng(d.get().data(), "plannedDeliveryDays")) + Math.max(0, Data.lng(d.get().data(), "grProcessingDays")) : legacyDays;
    }

    private static long up(long v, long multiple) { return multiple <= 0 ? v : ((v + multiple - 1) / multiple) * multiple; }

    /** The proposal quantity for a net requirement. */
    long size(String material, String plant, long net, long legacyLot) {
        Optional<Doc> o = of(material, plant);
        if (o.isEmpty()) return legacyLot > 0 ? up(net, legacyLot) : net;
        var d = o.get().data();
        long fixed = "FIXED".equals(Data.str(d, "lotKey")) && d.get("fixedLot") != null ? Qty.milli(d.get("fixedLot")) : 0;
        long round = fixed > 0 ? fixed : d.get("roundingValue") != null ? Qty.milli(d.get("roundingValue")) : legacyLot;
        long q = up(net, round);
        long min = d.get("minLot") == null ? 0 : Qty.milli(d.get("minLot"));
        if (min > 0 && q < min) q = up(min, round);
        return q;
    }

    /** The proposal split by the maximum lot size (a single entry when there is none). */
    List<Long> chunks(String material, String plant, long proposal) {
        List<Long> out = new ArrayList<>();
        long max = of(material, plant).filter(d -> d.data().get("maxLot") != null).map(d -> Qty.milli(d.data().get("maxLot"))).orElse(0L);
        if (max <= 0 || proposal <= max) { out.add(proposal); return out; }
        long left = proposal;
        while (left > max) { out.add(max); left -= max; }
        if (left > 0) out.add(left);
        return out;
    }
}
