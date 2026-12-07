package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Portfolio and programme roll-up (PS-002, PS-011, and the portfolio level of PS-004): one row per project the caller may read (the list comes from the document engine, so company scope applies),
 * with earned value, budget, billing and gate position and a health colour from configurable CPI/SPI thresholds; optional grouping by site, manager, status or company with subtotals. Totals are
 * kept per currency because projects are budgeted in their company currency. Each row links to the project, whose page drills down to WBS elements.
 */
@Service
public class PortfolioService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final EvmService evm;
    private final StageGateService gates;

    public PortfolioService(RecordStores stores, ConfigApi config, EvmService evm, StageGateService gates) { this.stores = stores; this.config = config; this.evm = evm; this.gates = gates; }

    private RecordStore store() { return stores.of("ps"); }

    private static long l(Object o) { return o instanceof Number n ? n.longValue() : 0; }

    private String health(Double cpi, Double spi) {
        if (cpi == null && spi == null) return "NO_DATA";
        long amber = config.number(PsModuleConfig.Keys.AMBER_BP, null), red = config.number(PsModuleConfig.Keys.RED_BP, null);
        double worst = Math.min(cpi == null ? 9.9 : cpi, spi == null ? 9.9 : spi) * 10000;
        return worst < red ? "RED" : worst < amber ? "AMBER" : "GREEN";
    }

    /** @param projects what the caller may read; filters are applied here. */
    public Map<String, Object> rollup(List<Doc> projects, String site, String manager, String groupBy, LocalDate asOf) {
        if (groupBy != null && !groupBy.isBlank() && !List.of("site", "manager", "status", "company").contains(groupBy)) throw new PlatformException.Invalid("Group by site, manager, status or company.");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc p : projects) {
            if ("CANCELLED".equals(p.status())) continue;
            if (site != null && !site.isBlank() && !site.equalsIgnoreCase(Data.str(p.data(), "site"))) continue;
            if (manager != null && !manager.isBlank() && !manager.equalsIgnoreCase(Data.str(p.data(), "manager"))) continue;
            @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) evm.report(p.number(), asOf).get("total");
            long contract = 0, invoiced = 0, retention = 0;
            for (Doc bp : store().list(RecordStore.Query.of(PsDocTypes.BILLPLAN).data("project", p.number()).limit(10))) {
                if ("CANCELLED".equals(bp.status())) continue;
                contract += Data.lng(bp.data(), "contractValue"); retention += Data.lng(bp.data(), "retentionHeld") - Data.lng(bp.data(), "retentionReleased");
                if (bp.data().get("invoices") instanceof List<?> inv) for (Object o : inv) if (o instanceof Map<?, ?> i && "POSTED".equals(i.get("status"))) invoiced += l(i.get("net"));
            }
            @SuppressWarnings("unchecked") List<Map<String, Object>> gs = (List<Map<String, Object>>) gates.status(p.number()).get("gates");
            long passed = gs.stream().filter(g -> "PASSED".equals(g.get("state"))).count();
            Double cpi = t.get("cpi") instanceof Number n ? n.doubleValue() : null, spi = t.get("spi") instanceof Number n ? n.doubleValue() : null;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("project", p.number()); r.put("name", Data.str(p.data(), "name")); r.put("status", p.status()); r.put("company", p.companyCode()); r.put("site", Data.str(p.data(), "site")); r.put("manager", Data.str(p.data(), "manager"));
            r.put("currency", p.currency()); r.put("start", Data.str(p.data(), "startDate")); r.put("end", Data.str(p.data(), "endDate")); r.put("baselines", p.data().get("baselines") instanceof List<?> b ? (long) b.size() : 1L);
            r.put("bac", l(t.get("bac"))); r.put("bcws", l(t.get("bcws"))); r.put("bcwp", l(t.get("bcwp"))); r.put("acwp", l(t.get("acwp"))); r.put("cpi", cpi); r.put("spi", spi); r.put("eac", t.get("eac")); r.put("vac", t.get("vac"));
            r.put("contractValue", contract); r.put("invoiced", invoiced); r.put("retentionHeld", retention); r.put("gatesPassed", passed); r.put("gatesTotal", (long) gs.size()); r.put("health", health(cpi, spi));
            rows.add(r);
        }
        rows.sort(Comparator.comparing((Map<String, Object> r) -> String.valueOf(r.get("project"))));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("asOf", (asOf == null ? LocalDate.now() : asOf).toString()); out.put("rows", rows); out.put("totalsByCurrency", totals(rows, "currency"));
        if (groupBy != null && !groupBy.isBlank()) {
            String key = "company".equals(groupBy) ? "company" : groupBy;
            Map<String, List<Map<String, Object>>> g = new TreeMap<>();
            for (Map<String, Object> r : rows) g.computeIfAbsent(r.get(key) == null ? "(none)" : String.valueOf(r.get(key)), k -> new ArrayList<>()).add(r);
            List<Map<String, Object>> groups = new ArrayList<>();
            for (var e : g.entrySet()) groups.add(Data.mapOf("group", e.getKey(), "projects", (long) e.getValue().size(), "totalsByCurrency", totals(e.getValue(), "currency")));
            out.put("groupBy", groupBy); out.put("groups", groups);
        }
        return out;
    }

    private List<Map<String, Object>> totals(List<Map<String, Object>> rows, String by) {
        Map<String, long[]> sums = new TreeMap<>();   // bac, bcws, bcwp, acwp, eac, noEstimate, contract, invoiced, projects, red, amber
        for (Map<String, Object> r : rows) {
            long[] s = sums.computeIfAbsent(String.valueOf(r.get(by)), k -> new long[12]);
            s[0] += l(r.get("bac")); s[1] += l(r.get("bcws")); s[2] += l(r.get("bcwp")); s[3] += l(r.get("acwp"));
            if (r.get("eac") == null) s[5]++; else { s[4] += l(r.get("eac")); s[11] += l(r.get("acwp")); }
            s[6] += l(r.get("contractValue")); s[7] += l(r.get("invoiced")); s[8]++;
            if ("RED".equals(r.get("health"))) s[9]++; else if ("AMBER".equals(r.get("health"))) s[10]++;
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (var e : sums.entrySet()) {
            long[] s = e.getValue();
            out.add(Data.mapOf("currency", e.getKey(), "projects", s[8], "bac", s[0], "bcws", s[1], "bcwp", s[2], "acwp", s[3], "cpi", s[3] == 0 ? null : Math.round((double) s[2] / s[3] * 10000) / 10000.0, "spi", s[1] == 0 ? null : Math.round((double) s[2] / s[1] * 10000) / 10000.0,
                    "eac", s[4], "etc", s[4] - s[11], "projectsWithoutEstimate", s[5], "contractValue", s[6], "invoiced", s[7], "red", s[9], "amber", s[10]));
        }
        return out;
    }
}
