package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.InstrumentRegister;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * The quality dashboard and the inspector's worklist (QM-005, QM-006, QM-008), read-only figures over the quality documents: rejection by material and month, parts per million and quality score by
 * supplier, non-conformance ageing, corrective-action and calibration due, SPC signals; and the lists a person works from (lots to inspect, lots awaiting the usage decision, actions due, instruments
 * due, claims open). Ratios are whole basis points computed in integers; nothing here posts or changes a document.
 */
@Service
public class QualityDashboardService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;
    private final SupplierQualityService suppliers;
    private final CapaService capa;
    private final CalibrationService calibration;
    private final SpcService spc;

    public QualityDashboardService(RecordStores stores, ConfigApi config, Clock clock, SupplierQualityService suppliers, CapaService capa, CalibrationService calibration, SpcService spc) {
        this.stores = stores; this.config = config; this.clock = clock; this.suppliers = suppliers; this.capa = capa; this.calibration = calibration; this.spc = spc;
    }

    private RecordStore store() { return stores.of("qm"); }

    private static boolean decided(Doc l) { return List.of("ACCEPTED", "ACCEPTED_DEVIATION", "REJECTED").contains(l.status()); }

    private static LocalDate decidedOn(Doc l) {
        String at = Data.str(l.data(), "decisionAt");
        return at == null ? l.createdAt().atZone(ZoneOffset.UTC).toLocalDate() : java.time.Instant.parse(at).atZone(ZoneOffset.UTC).toLocalDate();
    }

    private static boolean in(LocalDate d, LocalDate from, LocalDate to) { return (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to)); }

    private static long bp(long part, long whole) { return whole == 0 ? 0 : part * 10_000 / whole; }

    List<Long> ageingBounds() {
        List<Long> out = new ArrayList<>();
        String s = config.string(QmConfig.Keys.NCR_AGEING, null);
        for (String t : (s == null || s.isBlank() ? "7,30,60" : s).split("[,;\\s]+")) { try { long v = Long.parseLong(t.trim()); if (v > 0) out.add(v); } catch (NumberFormatException ignored) { /* skip */ } }
        out.sort(Comparator.naturalOrder());
        return out.isEmpty() ? List.of(7L, 30L, 60L) : out.stream().distinct().toList();
    }

    /** Open non-conformance reports by age in days since they were opened: one bucket per configured bound and one above the last. */
    public List<Map<String, Object>> ncrAgeing(LocalDate asOf) {
        List<Long> bounds = ageingBounds();
        long[] counts = new long[bounds.size() + 1];
        for (Doc n : store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(100000))) {
            if ("CLOSED".equals(n.status())) continue;
            long age = ChronoUnit.DAYS.between(n.createdAt().atZone(ZoneOffset.UTC).toLocalDate(), asOf);
            int i = 0;
            while (i < bounds.size() && age > bounds.get(i)) i++;
            counts[i]++;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i <= bounds.size(); i++) {
            String label = i == 0 ? "0-" + bounds.get(0) + " days" : i < bounds.size() ? (bounds.get(i - 1) + 1) + "-" + bounds.get(i) + " days" : "over " + bounds.get(bounds.size() - 1) + " days";
            out.add(Data.mapOf("bucket", label, "count", counts[i]));
        }
        return out;
    }

    public Map<String, Object> dashboard(LocalDate from, LocalDate to) {
        LocalDate asOf = LocalDate.now(clock);
        LocalDate end = to == null ? asOf : to;
        long decided = 0, rejected = 0, receivedMilli = 0, rejectedMilli = 0;
        Map<String, long[]> byMat = new TreeMap<>();
        Map<YearMonth, long[]> byMonth = new TreeMap<>();
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000))) {
            if (!decided(l)) continue;
            LocalDate on = decidedOn(l);
            if (!in(on, from, end)) continue;
            boolean rej = "REJECTED".equals(l.status());
            decided++;
            if (rej) rejected++;
            long[] m = byMat.computeIfAbsent(String.valueOf(Data.str(l.data(), "material")), k -> new long[2]);
            m[0]++; if (rej) m[1]++;
            long[] t = byMonth.computeIfAbsent(YearMonth.from(on), k -> new long[2]);
            t[0]++; if (rej) t[1]++;
            if ("GOODS_RECEIPT".equals(Data.str(l.data(), "origin"))) { long q = Qty.milli(l.data(), "qty"); receivedMilli += q; if (rej) rejectedMilli += q; }
        }
        List<Map<String, Object>> materials = new ArrayList<>();
        byMat.forEach((k, v) -> materials.add(Data.mapOf("material", k, "decided", v[0], "rejected", v[1], "rejectionBp", bp(v[1], v[0]))));
        materials.sort(Comparator.<Map<String, Object>>comparingLong(r -> -Data.lng(r, "rejectionBp")).thenComparing(r -> String.valueOf(r.get("material"))));
        long months = Math.max(1, config.number(QmConfig.Keys.TREND_MONTHS, null));
        List<Map<String, Object>> trend = new ArrayList<>();
        YearMonth last = YearMonth.from(end);
        for (long i = months - 1; i >= 0; i--) {
            YearMonth ym = last.minusMonths(i);
            long[] v = byMonth.getOrDefault(ym, new long[2]);
            trend.add(Data.mapOf("month", ym.toString(), "decided", v[0], "rejected", v[1], "rejectionBp", bp(v[1], v[0])));
        }
        List<Map<String, Object>> sup = new ArrayList<>();
        for (SupplierQualityService.Row r : suppliers.scorecards(from, end)) sup.add(Data.mapOf("supplier", r.supplier(), "lots", r.lots(), "ppm", r.ppm(), "qualityBp", r.qualityBp(), "tier", r.tier(), "openNcr", r.openNcr()));
        sup.sort(Comparator.<Map<String, Object>>comparingLong(r -> -Data.lng(r, "ppm")).thenComparing(r -> String.valueOf(r.get("supplier"))));

        List<Map<String, Object>> due = capa.due(asOf);
        long overdueCapa = due.stream().filter(x -> "OVERDUE".equals(x.get("state"))).count();
        List<InstrumentRegister.Instrument> inst = calibration.schedule();
        long calOverdue = inst.stream().filter(i -> "OVERDUE".equals(i.state()) || "NOT_CALIBRATED".equals(i.state())).count(), calLocked = inst.stream().filter(i -> "LOCKED_OUT".equals(i.state())).count(), calSoon = inst.stream().filter(i -> "DUE_SOON".equals(i.state())).count();
        List<Map<String, Object>> spcRows = new ArrayList<>();
        long signals = 0;
        for (Map<String, Object> r : spc.overview()) { signals += Data.lng(r, "signals"); if (Data.lng(r, "signals") > 0 || "CONFIG_ERROR".equals(r.get("chartStatus"))) spcRows.add(r); }
        long openNcr = store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(100000)).stream().filter(n -> !"CLOSED".equals(n.status())).count();
        long openClaims = store().list(RecordStore.Query.of(QmDocTypes.SUPCLAIM).limit(100000)).stream().filter(c -> "DRAFT".equals(c.status()) || "SUBMITTED".equals(c.status())).count();
        long skipped = store().list(RecordStore.Query.of(QmDocTypes.SKIPLOT).limit(100000)).stream().filter(k -> in(k.createdAt().atZone(ZoneOffset.UTC).toLocalDate(), from, end)).count();

        Map<String, Object> kpi = new LinkedHashMap<>();
        kpi.put("lotsDecided", decided); kpi.put("lotsRejected", rejected); kpi.put("lotRejectionBp", bp(rejected, decided));
        kpi.put("ppm", receivedMilli == 0 ? 0 : rejectedMilli * 1_000_000 / receivedMilli); kpi.put("receivedMilli", receivedMilli); kpi.put("rejectedMilli", rejectedMilli);
        kpi.put("openNcr", openNcr); kpi.put("capaDue", due.size() - overdueCapa); kpi.put("capaOverdue", overdueCapa);
        kpi.put("calibrationOverdue", calOverdue); kpi.put("calibrationDueSoon", calSoon); kpi.put("calibrationLockedOut", calLocked);
        kpi.put("spcSignals", signals); kpi.put("openSupplierClaims", openClaims); kpi.put("skippedReceipts", skipped);
        return Data.mapOf("asOf", asOf.toString(), "from", from == null ? null : from.toString(), "to", end.toString(), "kpi", kpi, "rejectionByMaterial", materials, "trend", trend, "suppliers", sup, "ncrAgeing", ncrAgeing(asOf), "spc", spcRows);
    }

    /** What the quality department has to do now. */
    public Map<String, Object> worklist() {
        LocalDate asOf = LocalDate.now(clock);
        List<Map<String, Object>> toInspect = new ArrayList<>(), toDecide = new ArrayList<>();
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000))) {
            if (!"CREATED".equals(l.status()) && !"IN_INSPECTION".equals(l.status())) continue;
            List<Map<String, Object>> lines = Data.lines(l.data());
            long missing = lines.stream().filter(x -> Data.str(x, "verdict") == null).count();
            Map<String, Object> row = Data.mapOf("lot", l.number(), "status", l.status(), "material", Data.str(l.data(), "material"), "origin", Data.str(l.data(), "origin"), "reference", Data.str(l.data(), "reference"), "supplier", Data.str(l.data(), "supplier"),
                    "qtyMilli", Data.lng(l.data(), "qtyMilli"), "sampleQtyMilli", Data.lng(l.data(), "sampleQtyMilli"), "characteristics", lines.size(), "missing", missing, "autoResult", Data.str(l.data(), "autoResult"), "openedOn", l.createdAt().atZone(ZoneOffset.UTC).toLocalDate().toString(), "calibrationAlert", Data.str(l.data(), "calibrationAlert"));
            (missing == 0 && "IN_INSPECTION".equals(l.status()) ? toDecide : toInspect).add(row);
        }
        toInspect.sort(Comparator.comparing(r -> String.valueOf(r.get("openedOn")))); toDecide.sort(Comparator.comparing(r -> String.valueOf(r.get("openedOn"))));
        List<Map<String, Object>> instruments = new ArrayList<>();
        for (InstrumentRegister.Instrument i : calibration.schedule()) {
            if (!List.of("OVERDUE", "NOT_CALIBRATED", "LOCKED_OUT", "DUE_SOON").contains(i.state())) continue;
            long days = i.nextDue() == null ? 0 : ChronoUnit.DAYS.between(asOf, i.nextDue());
            instruments.add(Data.mapOf("equipment", i.equipment(), "name", i.name(), "plant", i.plant(), "state", i.state(), "nextDue", i.nextDue() == null ? null : i.nextDue().toString(), "daysLeft", days, "lastResult", i.lastResult(), "lastRecord", i.lastRecord(), "usable", !"LOCKED_OUT".equals(i.state())));
        }
        instruments.sort(Comparator.<Map<String, Object>>comparingInt(r -> switch (String.valueOf(r.get("state"))) { case "LOCKED_OUT" -> 0; case "OVERDUE" -> 1; case "NOT_CALIBRATED" -> 2; default -> 3; }).thenComparingLong(r -> Data.lng(r, "daysLeft")));
        List<Map<String, Object>> claims = new ArrayList<>();
        for (Doc c : store().list(RecordStore.Query.of(QmDocTypes.SUPCLAIM).limit(100000)))
            if ("DRAFT".equals(c.status()) || "SUBMITTED".equals(c.status())) claims.add(Data.mapOf("claim", c.number(), "ncr", Data.str(c.data(), "ncr"), "supplier", Data.str(c.data(), "supplier"), "status", c.status(), "claimType", Data.str(c.data(), "claimType"), "amount", c.amount(), "currency", c.currency()));
        List<Map<String, Object>> ncrs = new ArrayList<>();
        for (Doc n : store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(100000))) {
            if ("CLOSED".equals(n.status())) continue;
            ncrs.add(Data.mapOf("ncr", n.number(), "title", Data.str(n.data(), "title"), "severity", Data.str(n.data(), "severity"), "status", n.status(), "ageDays", ChronoUnit.DAYS.between(n.createdAt().atZone(ZoneOffset.UTC).toLocalDate(), asOf), "supplier", Data.str(n.data(), "supplier")));
        }
        ncrs.sort(Comparator.<Map<String, Object>>comparingLong(r -> -Data.lng(r, "ageDays")));
        return Data.mapOf("asOf", asOf.toString(), "lotsToInspect", toInspect, "lotsToDecide", toDecide, "capa", capa.due(asOf), "instruments", instruments, "supplierClaims", claims, "openNcr", ncrs);
    }
}
