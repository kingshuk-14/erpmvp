package com.alphaxine.alphavyne.qm.internal.service;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Statistics over warranty and defect-liability claims that need no language model (QM-010): a Pareto of failure modes (the stated failure mode, else the theme words of the claim's cluster) with the
 * cumulative share in basis points, claims and cost (per currency) per month of claim, and a split in and out of warranty. Counts and sums only (integers); a person decides what they mean.
 */
@Service
public class WarrantyAnalysisService {
    private final RecordStores stores;
    private final WarrantyService warranty;

    public WarrantyAnalysisService(RecordStores stores, WarrantyService warranty) { this.stores = stores; this.warranty = warranty; }

    private RecordStore store() { return stores.of("qm"); }

    @SuppressWarnings("unchecked")
    public Map<String, Object> analysis(String material, String from, String to) {
        Map<String, Object> cl = warranty.clusters(material, from, to);
        Map<String, String> theme = new LinkedHashMap<>();
        for (Object o : (List<?>) cl.get("clusters")) { Map<String, Object> c = (Map<String, Object>) o; for (Object n : (List<?>) c.get("claims")) theme.put(String.valueOf(n), String.valueOf(c.get("label"))); }
        Map<String, Long> modes = new TreeMap<>();
        Map<String, Long> monthClaims = new TreeMap<>();
        Map<String, Map<String, Long>> monthCost = new TreeMap<>();
        long total = 0, in = 0, out = 0;
        for (Doc c : store().list(RecordStore.Query.of(QmDocTypes.WARRANTY).limit(100000))) {
            if ("REJECTED".equals(c.status())) continue;
            if (material != null && !material.isBlank() && !material.equals(Data.str(c.data(), "material"))) continue;
            String on = Data.str(c.data(), "claimedOn");
            if (from != null && !from.isBlank() && on.compareTo(from) < 0) continue;
            if (to != null && !to.isBlank() && on.compareTo(to) > 0) continue;
            total++;
            if ("IN_WARRANTY".equals(Data.str(c.data(), "coverage"))) in++; else out++;
            String mode = Data.str(c.data(), "failureMode");
            if (mode == null || mode.isBlank()) mode = theme.getOrDefault(c.number(), "unclassified");
            modes.merge(mode.trim().toLowerCase(), 1L, Long::sum);
            monthClaims.merge(on.substring(0, 7), 1L, Long::sum);
            if (c.data().get("repairCost") != null) monthCost.computeIfAbsent(on.substring(0, 7), k -> new TreeMap<>()).merge(String.valueOf(Data.str(c.data(), "currency") == null ? "?" : Data.str(c.data(), "currency")), Data.lng(c.data(), "repairCost"), Long::sum);
        }
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(modes.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        List<Map<String, Object>> pareto = new ArrayList<>();
        long run = 0;
        for (var e : sorted) { run += e.getValue(); pareto.add(Data.mapOf("mode", e.getKey(), "count", e.getValue(), "shareBp", total == 0 ? 0 : e.getValue() * 10_000 / total, "cumulativeBp", total == 0 ? 0 : run * 10_000 / total)); }
        List<Map<String, Object>> monthly = new ArrayList<>();
        monthClaims.forEach((k, v) -> monthly.add(Data.mapOf("month", k, "claims", v, "costByCurrency", monthCost.getOrDefault(k, Map.of()))));
        return Data.mapOf("claims", total, "inWarranty", in, "outOfWarranty", out, "pareto", pareto, "monthly", monthly, "provider", cl.get("provider"),
                "note", "Counts and sums of the recorded claims. The failure mode is the one entered on the claim, else the theme words of its cluster; costs are the remedy costs entered on the claims, not an accrual (approval A-324).");
    }
}
