package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.config.PpModuleConfig;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/**
 * Work-centre capacity profiles and planned downtime (gap wave 4, pp.capacity.profile_enabled). One instance is built per scheduling call for a plant. With the key off every answer is
 * the value passed in, so scheduling and the capacity report are unchanged. Quantities are milli-minutes.
 */
final class CapacityProfiles {
    private final boolean on;
    private final Map<String, Doc> profiles = new HashMap<>();
    private final Map<String, Long> plannedDowntime = new HashMap<>();   // "wc|date" -> milli-minutes

    CapacityProfiles(RecordStores stores, ConfigApi config, String plant) {
        this.on = config.bool(PpModuleConfig.Keys.CAPACITY_PROFILE, null);
        if (!on) return;
        for (Doc d : stores.of("pp").list(RecordStore.Query.of("ref." + PpDocTypes.WC_CAPACITY).status("ACTIVE").limit(20000)))
            if (plant.equals(Data.str(d.data(), "plant"))) profiles.put(Data.str(d.data(), "workCentre"), d);
        for (Doc d : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.DOWNTIME).limit(100000)))
            if (plant.equals(Data.str(d.data(), "plant")) && Data.bool(d.data(), "planned") && d.data().get("minutes") != null)
                plannedDowntime.merge(Data.str(d.data(), "workCentre") + "|" + Data.str(d.data(), "date"), Qty.milli(d.data().get("minutes")), Long::sum);
    }

    /** Capacity on a day: the profile (machines x shifts x minutes x efficiency x utilisation) when the work centre has a complete one, else {@code base}; less planned downtime. */
    long cap(String wc, LocalDate date, long base) {
        if (!on) return base;
        long c = base;
        Doc p = profiles.get(wc);
        if (p != null && p.data().get("shiftsPerDay") != null && p.data().get("minutesPerShift") != null) {
            long machines = p.data().get("machines") == null ? 1 : Math.max(1, Data.lng(p.data(), "machines"));
            long eff = p.data().get("efficiencyBp") == null ? 10_000 : Math.max(0, Data.lng(p.data(), "efficiencyBp")), util = p.data().get("utilisationBp") == null ? 10_000 : Math.max(0, Data.lng(p.data(), "utilisationBp"));
            c = machines * Math.max(0, Data.lng(p.data(), "shiftsPerDay")) * Math.max(0, Data.lng(p.data(), "minutesPerShift")) * 1000L * eff / 10_000 * util / 10_000;
        }
        return Math.max(0, c - plannedDowntime.getOrDefault(wc + "|" + date, 0L));
    }

    /** Queue plus move days after an operation at the work centre (the plant-wide queue when the profile names none). */
    long queueDays(String wc, long plantQueue) {
        if (!on) return plantQueue;
        Doc p = profiles.get(wc);
        if (p == null) return plantQueue;
        long q = p.data().get("queueDays") == null ? plantQueue : Math.max(0, Data.lng(p.data(), "queueDays"));
        return q + (p.data().get("moveDays") == null ? 0 : Math.max(0, Data.lng(p.data(), "moveDays")));
    }
}
