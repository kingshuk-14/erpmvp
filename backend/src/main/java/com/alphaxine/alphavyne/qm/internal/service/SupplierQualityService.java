package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Supplier quality scorecards (QM-008) from decided goods-receipt lots and the supplier's non-conformance reports in a period: acceptance by quantity, parts per million
 * rejected, non-conformances by severity, and a quality score in basis points (acceptance minus a configured deduction per non-conformance by severity) with a tier.
 * Sourcing (SRC) takes the quality component of its supplier scorecard from here, which is how it reaches MM vendor evaluation.
 */
@Service
public class SupplierQualityService {
    public record Row(String supplier, long lots, long accepted, long deviation, long rejected, long receivedMilli, long rejectedMilli, long ppm, long acceptanceBp,
                      long ncrMinor, long ncrMajor, long ncrCritical, long openNcr, long penaltyBp, long qualityBp, String tier) {}

    private final RecordStores stores;
    private final ConfigApi config;

    public SupplierQualityService(RecordStores stores, ConfigApi config) { this.stores = stores; this.config = config; }

    private RecordStore store() { return stores.of("qm"); }

    private static LocalDate day(Doc d) { return d.createdAt().atZone(ZoneOffset.UTC).toLocalDate(); }

    private static boolean in(LocalDate d, LocalDate from, LocalDate to) { return (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to)); }

    public List<Row> scorecards(LocalDate from, LocalDate to) {
        Map<String, long[]> a = new TreeMap<>();   // lots, accepted, deviation, rejected, receivedMilli, rejectedMilli, minor, major, critical, open
        for (Doc l : store().list(RecordStore.Query.of(QmDocTypes.LOT).limit(100000))) {
            String sup = Data.str(l.data(), "supplier");
            if (sup == null || !"GOODS_RECEIPT".equals(Data.str(l.data(), "origin")) || !in(day(l), from, to)) continue;
            if (!List.of("ACCEPTED", "ACCEPTED_DEVIATION", "REJECTED").contains(l.status())) continue;
            long[] v = a.computeIfAbsent(sup, k -> new long[10]);
            long q = Qty.milli(l.data(), "qty");
            v[0]++; v[4] += q;
            if ("REJECTED".equals(l.status())) { v[3]++; v[5] += q; } else if ("ACCEPTED_DEVIATION".equals(l.status())) { v[2]++; v[1]++; } else v[1]++;
        }
        for (Doc n : store().list(RecordStore.Query.of(QmDocTypes.NCR).limit(100000))) {
            String sup = Data.str(n.data(), "supplier");
            if (sup == null || !in(day(n), from, to)) continue;
            long[] v = a.computeIfAbsent(sup, k -> new long[10]);
            String sev = Data.str(n.data(), "severity");
            if ("CRITICAL".equals(sev)) v[8]++; else if ("MAJOR".equals(sev)) v[7]++; else v[6]++;
            if (!"CLOSED".equals(n.status())) v[9]++;
        }
        long pMinor = config.number(QmConfig.Keys.SUP_MINOR, null), pMajor = config.number(QmConfig.Keys.SUP_MAJOR, null), pCrit = config.number(QmConfig.Keys.SUP_CRITICAL, null);
        long tierA = config.number(QmConfig.Keys.SUP_TIER_A, null), tierB = config.number(QmConfig.Keys.SUP_TIER_B, null);
        List<Row> out = new ArrayList<>();
        a.forEach((sup, v) -> {
            long acc = v[4] == 0 ? 10_000 : (v[4] - v[5]) * 10_000 / v[4];
            long ppm = v[4] == 0 ? 0 : v[5] * 1_000_000 / v[4];
            long pen = v[6] * pMinor + v[7] * pMajor + v[8] * pCrit;
            long score = Math.max(0, acc - pen);
            out.add(new Row(sup, v[0], v[1], v[2], v[3], v[4], v[5], ppm, acc, v[6], v[7], v[8], v[9], pen, score, score >= tierA ? "A" : score >= tierB ? "B" : "C"));
        });
        return out;
    }

    /** The score of one supplier in the period, when it has lots or non-conformances in it. */
    public Optional<Long> qualityBp(String supplier, LocalDate from, LocalDate to) {
        return scorecards(from, to).stream().filter(r -> r.supplier().equals(supplier)).map(Row::qualityBp).findFirst();
    }
}
