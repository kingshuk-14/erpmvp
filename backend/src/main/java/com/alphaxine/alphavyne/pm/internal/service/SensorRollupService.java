package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.numbering.api.NumberingApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Retention of sensor readings (PM-003): readings older than {@code pm.sensor.rollup_after_days} are summarised per equipment, measure and UTC day into one aggregate
 * (count, lowest, highest, average). The run is idempotent (a day already summarised is skipped) and additive: raw readings are kept, because the record store has no delete;
 * purging them after roll-up is a storage decision that needs approval A-501. The history view serves old days from the aggregates and recent days from the raw readings.
 */
@Service
public class SensorRollupService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final NumberingApi numbering;
    private final Clock clock;

    public SensorRollupService(RecordStores stores, ConfigApi config, NumberingApi numbering, Clock clock) { this.stores = stores; this.config = config; this.numbering = numbering; this.clock = clock; }

    private RecordStore store() { return stores.of("pm"); }

    private static LocalDate day(Doc reading) { return Instant.parse(Data.str(reading.data(), "readingAt")).atZone(ZoneOffset.UTC).toLocalDate(); }

    /** Summarises every complete day older than the retention window; returns how many aggregates were written and how many readings they cover. */
    public Map<String, Object> rollup(String by) {
        long after = Math.max(1, config.number(PmModuleConfig.Keys.ROLLUP_AFTER_DAYS, null));
        LocalDate cutoff = LocalDate.now(clock).minusDays(after);        // days strictly before the cutoff are rolled up
        Set<String> have = new HashSet<>();
        for (Doc a : store().list(RecordStore.Query.of(PmDocTypes.SENSORAGG).limit(1000000))) have.add(key(Data.str(a.data(), "equipment"), Data.str(a.data(), "measure"), LocalDate.parse(Data.str(a.data(), "day"))));
        Map<String, List<Doc>> groups = new TreeMap<>();
        for (Doc r : store().list(RecordStore.Query.of(PmDocTypes.SENSORREADING).limit(1000000))) {
            LocalDate d = day(r);
            if (!d.isBefore(cutoff)) continue;
            String k = key(Data.str(r.data(), "equipment"), Data.str(r.data(), "measure"), d);
            if (have.contains(k)) continue;
            groups.computeIfAbsent(k, x -> new ArrayList<>()).add(r);
        }
        long written = 0, covered = 0;
        Instant now = Instant.now(clock);
        for (Map.Entry<String, List<Doc>> g : groups.entrySet()) {
            List<Doc> rs = g.getValue();
            long min = Long.MAX_VALUE, max = Long.MIN_VALUE, sum = 0;
            for (Doc r : rs) { long v = Qty.milli(r.data().get("value")); min = Math.min(min, v); max = Math.max(max, v); sum += v; }
            Doc first = rs.get(0);
            Map<String, Object> data = Data.mapOf("equipment", Data.str(first.data(), "equipment"), "measure", Data.str(first.data(), "measure"), "day", day(first).toString(), "count", (long) rs.size(), "min", Qty.of(min), "max", Qty.of(max), "avg", Qty.of(Math.round((double) sum / rs.size())));
            store().insert(new Doc(0, PmDocTypes.SENSORAGG, numbering.next("PM_" + PmDocTypes.SENSORAGG, "*", 0), null, "RECORDED", null, null, null, 0, data, by, now, by, now, 0));
            written++; covered += rs.size();
        }
        return Data.mapOf("cutoff", cutoff.toString(), "aggregatesWritten", written, "readingsCovered", covered);
    }

    private static String key(String eq, String measure, LocalDate d) { return eq + "|" + measure.toUpperCase() + "|" + d; }

    /** Daily lowest, highest, average and count for one equipment and measure over a period: aggregates for rolled-up days, raw readings for the rest. */
    public List<Map<String, Object>> history(String equipment, String measure, LocalDate from, LocalDate to) {
        Map<String, Map<String, Object>> days = new TreeMap<>();
        for (Doc a : store().list(RecordStore.Query.of(PmDocTypes.SENSORAGG).limit(1000000))) {
            if (!equipment.equals(Data.str(a.data(), "equipment")) || !measure.equalsIgnoreCase(Data.str(a.data(), "measure"))) continue;
            LocalDate d = LocalDate.parse(Data.str(a.data(), "day"));
            if ((from != null && d.isBefore(from)) || (to != null && d.isAfter(to))) continue;
            days.put(d.toString(), Data.mapOf("day", d.toString(), "count", Data.lng(a.data(), "count"), "min", Qty.milli(a.data().get("min")), "max", Qty.milli(a.data().get("max")), "avg", Qty.milli(a.data().get("avg")), "source", "AGGREGATE"));
        }
        Map<String, long[]> raw = new TreeMap<>();
        for (Doc r : store().list(RecordStore.Query.of(PmDocTypes.SENSORREADING).limit(1000000))) {
            if (!equipment.equals(Data.str(r.data(), "equipment")) || !measure.equalsIgnoreCase(Data.str(r.data(), "measure"))) continue;
            LocalDate d = day(r);
            if ((from != null && d.isBefore(from)) || (to != null && d.isAfter(to)) || days.containsKey(d.toString())) continue;
            long v = Qty.milli(r.data().get("value"));
            long[] a = raw.computeIfAbsent(d.toString(), k -> new long[]{0, Long.MAX_VALUE, Long.MIN_VALUE, 0});
            a[0]++; a[1] = Math.min(a[1], v); a[2] = Math.max(a[2], v); a[3] += v;
        }
        raw.forEach((d, a) -> days.put(d, Data.mapOf("day", d, "count", a[0], "min", a[1], "max", a[2], "avg", Math.round((double) a[3] / a[0]), "source", "READINGS")));
        return new ArrayList<>(new LinkedHashMap<>(days).values());
    }
}
