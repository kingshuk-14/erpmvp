package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pm.api.DigitalTwinProvider;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Service;

/** The twin as far as AlphaVyne knows it: the latest value per measure from the sensor readings held for the equipment. It does not call any external platform. */
@Service
public class LocalTwinProvider implements DigitalTwinProvider {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public LocalTwinProvider(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    @Override public String id() { return "LOCAL"; }

    @Override
    public TwinState state(String twinId, String equipment) {
        Map<String, Double> values = new LinkedHashMap<>();
        Map<String, Instant> at = new LinkedHashMap<>();
        for (Doc r : stores.of("pm").list(RecordStore.Query.of(PmDocTypes.SENSORREADING).limit(1000000))) {
            if (!equipment.equals(Data.str(r.data(), "equipment"))) continue;
            String m = Data.str(r.data(), "measure"); Instant t = Instant.parse(Data.str(r.data(), "readingAt"));
            if (at.get(m) == null || t.isAfter(at.get(m))) { at.put(m, t); values.put(m, Qty.milli(r.data().get("value")) / 1000.0); }
        }
        if (values.isEmpty()) return new TwinState(twinId, id(), "NO_DATA", null, Map.of(), "No sensor readings are held for " + equipment + ".");
        Instant newest = at.values().stream().max(Instant::compareTo).orElseThrow();
        boolean stale = Duration.between(newest, Instant.now(clock)).toHours() > Math.max(1, config.number(PmModuleConfig.Keys.TWIN_STALE_HOURS, null));
        return new TwinState(twinId, id(), stale ? "STALE" : "ONLINE", newest, values, "Built from AlphaVyne sensor readings (no external twin platform connected).");
    }
}
