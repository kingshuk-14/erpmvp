package com.alphaxine.alphavyne.pm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * MTBF, MTTR and availability per equipment and category (PM-010). A failure is a breakdown notification raised in the period. Repair time of a completed breakdown order is
 * elapsed time from the notification (or the order, when it has none) to completion, or the labour minutes confirmed, by configuration {@code pm.mttr.basis} (ELAPSED or LABOUR).
 * MTBF = (observed hours - repair hours) / failures; availability = (observed hours - repair hours) / observed hours. Equipment with at least
 * {@code pm.reliability.candidate_failures} failures is listed as a candidate for predictive-maintenance scoping.
 */
@Service
public class ReliabilityService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public ReliabilityService(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private RecordStore store() { return stores.of("pm"); }

    private static double r2(double v) { return Math.round(v * 100.0) / 100.0; }

    public Map<String, Object> report(LocalDate from, LocalDate to, String category) {
        LocalDate end = to == null ? LocalDate.now(clock) : to, start = from == null ? end.minusDays(364) : from;
        boolean labour = "LABOUR".equalsIgnoreCase(config.string(PmModuleConfig.Keys.MTTR_BASIS, null));
        long candidate = Math.max(1, config.number(PmModuleConfig.Keys.CANDIDATE_FAILURES, null));
        Instant startI = start.atStartOfDay().toInstant(ZoneOffset.UTC), endI = end.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC);
        Map<String, Doc> notifications = new LinkedHashMap<>();
        for (Doc n : store().list(RecordStore.Query.of(PmDocTypes.NOTIFICATION).limit(100000))) notifications.put(n.number(), n);
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, double[]> byCat = new TreeMap<>();     // failures, repairs, repairHours, observedHours
        double totFail = 0, totObs = 0, totRepair = 0, totRepairs = 0;
        for (Doc eq : store().list(RecordStore.Query.of(PmDocTypes.EQUIPMENT).limit(100000))) {
            String cat = Data.str(eq.data(), "category");
            if (category != null && !category.isBlank() && !category.equalsIgnoreCase(cat)) continue;
            Instant from0 = eq.createdAt().isAfter(startI) ? eq.createdAt() : startI;
            if (!from0.isBefore(endI)) continue;
            double observed = Duration.between(from0, endI).toMinutes() / 60.0;
            long failures = 0;
            for (Doc n : notifications.values()) if (eq.number().equals(Data.str(n.data(), "equipment")) && "BREAKDOWN".equals(Data.str(n.data(), "type")) && !"CANCELLED".equals(n.status()) && !n.createdAt().isBefore(startI) && n.createdAt().isBefore(endI)) failures++;
            double repairHours = 0; long repairs = 0;
            for (Doc o : store().list(RecordStore.Query.of(PmDocTypes.ORDER).data("equipment", eq.number()).limit(100000))) {
                if (!"BREAKDOWN".equals(Data.str(o.data(), "type")) || !List.of("COMPLETED", "SETTLED").contains(o.status()) || Data.str(o.data(), "completedAt") == null) continue;
                Instant done = Instant.parse(Data.str(o.data(), "completedAt"));
                if (done.isBefore(startI) || !done.isBefore(endI)) continue;
                double h;
                if (labour) h = Data.lng(o.data(), "labourMinutesMilli") / 1000.0 / 60.0;
                else { Doc n = notifications.get(Data.str(o.data(), "notification")); h = Duration.between(n != null ? n.createdAt() : o.createdAt(), done).toMinutes() / 60.0; }
                repairHours += h; repairs++;
            }
            double operating = Math.max(0, observed - repairHours);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("equipment", eq.number()); r.put("name", Data.str(eq.data(), "name")); r.put("category", cat); r.put("twinId", Data.str(eq.data(), "twinId")); r.put("failures", failures); r.put("repairs", repairs);
            r.put("observedHours", r2(observed)); r.put("repairHours", r2(repairHours)); r.put("mtbfHours", failures == 0 ? null : r2(operating / failures)); r.put("mttrHours", repairs == 0 ? null : r2(repairHours / repairs));
            r.put("availabilityPercent", observed == 0 ? null : r2(100.0 * operating / observed)); r.put("predictiveCandidate", failures >= candidate);
            rows.add(r);
            double[] c = byCat.computeIfAbsent(cat == null ? "(none)" : cat, k -> new double[4]);
            c[0] += failures; c[1] += repairs; c[2] += repairHours; c[3] += observed;
            totFail += failures; totObs += observed; totRepair += repairHours; totRepairs += repairs;
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> -((Number) r.get("failures")).longValue()).thenComparing(r -> String.valueOf(r.get("equipment"))));
        List<Map<String, Object>> cats = new ArrayList<>();
        byCat.forEach((k, v) -> cats.add(Data.mapOf("category", k, "failures", (long) v[0], "mtbfHours", v[0] == 0 ? null : r2((v[3] - v[2]) / v[0]), "mttrHours", v[1] == 0 ? null : r2(v[2] / v[1]), "availabilityPercent", v[3] == 0 ? null : r2(100.0 * (v[3] - v[2]) / v[3]))));
        Map<String, Object> fleet = Data.mapOf("failures", (long) totFail, "mtbfHours", totFail == 0 ? null : r2((totObs - totRepair) / totFail), "mttrHours", totRepairs == 0 ? null : r2(totRepair / totRepairs), "availabilityPercent", totObs == 0 ? null : r2(100.0 * (totObs - totRepair) / totObs));
        return Data.mapOf("from", start.toString(), "to", end.toString(), "basis", labour ? "LABOUR" : "ELAPSED", "candidateFailures", candidate, "fleet", fleet, "byCategory", cats, "rows", rows);
    }
}
