package com.alphaxine.alphavyne.pp.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * OEE, downtime and bottleneck figures per work centre (PP-010). Per work centre over a period of working days:
 * planned production time = capacity (hours per day) less planned downtime; run time = that less unplanned downtime; availability = run time / planned production time.
 * Performance = standard minutes earned / minutes confirmed, where a confirmation that reports a quantity earns quantity x the operation's standard run minutes per unit
 * and one without a quantity counts as on standard (100%). Quality = good / (good + defective) of the quantities reported produced on the work centre; without reported
 * quantities it is 100% and flagged as not measured. OEE = availability x performance x quality. The bottleneck is the work centre with the highest booked utilisation in the period.
 */
@Service
public class OeeService {
    private final RecordStores stores;
    private final SchedulingService scheduling;

    public OeeService(RecordStores stores, SchedulingService scheduling) { this.stores = stores; this.scheduling = scheduling; }

    private static long bp(double num, double den) { return den <= 0 ? 10_000 : Math.round(num * 10_000 / den); }

    /** OEE per work centre in consecutive buckets of {@code bucketDays} calendar days (at most 53), for a trend over time. Each bucket is the ordinary dashboard of its own period. */
    public Map<String, Object> trend(String plant, LocalDate from, LocalDate to, int bucketDays) {
        if (to.isBefore(from)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The period ends before it starts.");
        int step = Math.max(1, Math.min(bucketDays, 366));
        if (java.time.temporal.ChronoUnit.DAYS.between(from, to) / step >= 53) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("Too many periods: at most 53 buckets; use longer buckets.");
        List<Object> buckets = new ArrayList<>();
        for (LocalDate s = from; !s.isAfter(to); s = s.plusDays(step)) {
            LocalDate e = s.plusDays(step - 1L).isAfter(to) ? to : s.plusDays(step - 1L);
            Map<String, Object> dash = dashboard(plant, s, e);
            List<Object> wcs = new ArrayList<>();
            long sum = 0; int n = 0;
            for (Object o : (List<?>) dash.get("workCentres")) {
                @SuppressWarnings("unchecked") Map<String, Object> w = (Map<String, Object>) o;
                wcs.add(Data.mapOf("workCentre", w.get("workCentre"), "oeeBp", w.get("oeeBp"), "availabilityBp", w.get("availabilityBp"), "performanceBp", w.get("performanceBp"), "qualityBp", w.get("qualityBp"), "utilisationBp", w.get("utilisationBp"), "confirmedMilli", w.get("confirmedMilli")));
                if (Data.lng(w, "capacityMilli") > 0) { sum += Data.lng(w, "oeeBp"); n++; }
            }
            buckets.add(Data.mapOf("from", s.toString(), "to", e.toString(), "workCentres", wcs, "plantOeeBp", n == 0 ? null : Math.round((double) sum / n)));
        }
        return Data.mapOf("plant", plant, "bucketDays", step, "buckets", buckets);
    }

    public Map<String, Object> dashboard(String plant, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new com.alphaxine.alphavyne.platform.common.PlatformException.Invalid("The period ends before it starts.");
        PlantCalendar cal = scheduling.calendar(plant);
        int days = (int) cal.workdaysBetween(cal.workday(from), to);
        Map<String, Map<String, Object>> cap = new LinkedHashMap<>();
        for (Map<String, Object> wc : scheduling.capacity(plant, from, days)) cap.put(String.valueOf(wc.get("workCentre")), wc);
        Map<String, long[]> acc = new LinkedHashMap<>(); // capacity, load, planned down, unplanned down, confirmed, earned, produced, defective, confirmations, quantity-bearing confirmations, estimated produced (standard rate)
        Map<String, String> names = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, Object>> e : cap.entrySet()) {
            long capacity = 0, load = 0;
            for (Object o : (List<?>) e.getValue().get("days")) { @SuppressWarnings("unchecked") Map<String, Object> d = (Map<String, Object>) o; capacity += Data.lng(d, "capacityMilli"); load += Data.lng(d, "loadMilli"); }
            acc.put(e.getKey(), new long[] {capacity, load, 0, 0, 0, 0, 0, 0, 0, 0, 0}); names.put(e.getKey(), String.valueOf(e.getValue().get("name")));
        }
        Map<String, Long> pareto = new LinkedHashMap<>();
        for (Doc d : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.DOWNTIME).limit(100000))) {
            if (!plant.equals(Data.str(d.data(), "plant"))) continue;
            LocalDate on = LocalDate.parse(Data.str(d.data(), "date"));
            long[] a = acc.get(Data.str(d.data(), "workCentre"));
            if (on.isBefore(from) || on.isAfter(to) || a == null) continue;
            long minutes = com.alphaxine.alphavyne.platform.common.records.Qty.milli(d.data().get("minutes"));
            if (Boolean.TRUE.equals(d.data().get("planned"))) a[2] += minutes; else { a[3] += minutes; pareto.merge(Data.str(d.data(), "reason"), minutes, Long::sum); }
        }
        for (Doc o : stores.of("pp").list(RecordStore.Query.of(PpDocTypes.PRODORDER).data("plant", plant).limit(100000))) {
            for (Map<String, Object> op : Data.lines(Map.of("lines", o.data().get("operations") == null ? List.of() : o.data().get("operations")))) {
                long[] a = acc.get(Data.str(op, "workCentre"));
                if (a == null) continue;
                if (op.get("log") instanceof List<?> log) for (Object x : log) if (x instanceof Map<?, ?> lm) {
                    LocalDate on = LocalDate.parse(String.valueOf(lm.get("date")));
                    if (on.isBefore(from) || on.isAfter(to)) continue;
                    long mins = Data.lng(Data.mapOf("v", lm.get("minutesMilli")), "v"), qty = Data.lng(Data.mapOf("v", lm.get("qtyMilli")), "v");
                    a[4] += mins; a[8]++;
                    if (qty > 0) { a[5] += qty * Data.lng(op, "runMinutesMilli") / 1000; a[6] += qty; a[9]++; a[7] += Data.lng(Data.mapOf("v", lm.get("scrapMilli")), "v"); }
                    else { a[5] += mins; if (Data.lng(op, "runMinutesMilli") > 0) a[10] += mins * 1000 / Data.lng(op, "runMinutesMilli"); }   // standard-rate fallback: no quantity reported, so the quantity is estimated at the operation's standard minutes per unit
                }
            }
            if (o.data().get("defects") instanceof List<?> ds) for (Object x : ds) if (x instanceof Map<?, ?> dm && dm.get("workCentre") != null) {
                long[] a = acc.get(String.valueOf(dm.get("workCentre")));
                LocalDate on = LocalDate.parse(String.valueOf(dm.get("date")));
                if (a != null && !on.isBefore(from) && !on.isAfter(to)) a[7] += Data.lng(Data.mapOf("v", dm.get("qtyMilli")), "v");
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : acc.entrySet()) {
            long[] a = e.getValue();
            long planned = Math.max(0, a[0] - a[2]), run = Math.max(0, planned - a[3]);
            long availability = bp(run, planned), performance = bp(a[5], a[4]),  basis = a[6] + a[10], quality = basis > 0 ? bp(Math.max(0, basis - a[7]), basis) : 10_000;
            long oee = Math.round((double) availability * performance * quality / 1e8);
            rows.add(Data.mapOf("workCentre", e.getKey(), "name", names.get(e.getKey()), "capacityMilli", a[0], "plannedDowntimeMilli", a[2], "unplannedDowntimeMilli", a[3], "confirmedMilli", a[4], "loadMilli", a[1],
                    "utilisationBp", a[0] <= 0 ? 0 : Math.round(a[1] * 10_000.0 / a[0]), "availabilityBp", availability, "performanceBp", performance, "qualityBp", quality,
                    "qualityMeasured", a[6] > 0, "performanceMeasured", a[9] > 0,
                    "performanceBasis", a[9] > 0 ? "MEASURED" : a[8] > 0 ? "STANDARD_RATE_ASSUMED" : "NONE", "qualityBasis", a[6] > 0 ? "MEASURED" : a[10] > 0 ? "ESTIMATED_AT_STANDARD_RATE" : "NONE", "estimatedProducedMilli", a[10], "oeeBp", oee, "confirmations", a[8], "bottleneck", false));
        }
        rows.sort(Comparator.comparingLong((Map<String, Object> r) -> -Data.lng(r, "utilisationBp")));
        if (!rows.isEmpty() && Data.lng(rows.get(0), "utilisationBp") > 0) rows.get(0).put("bottleneck", true);
        List<Map<String, Object>> par = new ArrayList<>();
        long total = pareto.values().stream().mapToLong(Long::longValue).sum(), cum = 0;
        for (Map.Entry<String, Long> e : pareto.entrySet().stream().sorted((x, y) -> Long.compare(y.getValue(), x.getValue())).toList()) { cum += e.getValue(); par.add(Data.mapOf("reason", e.getKey(), "minutesMilli", e.getValue(), "cumulativeBp", bp(cum, total))); }
        return Data.mapOf("plant", plant, "from", from.toString(), "to", to.toString(), "workingDays", days, "workCentres", rows, "downtimePareto", par);
    }
}
