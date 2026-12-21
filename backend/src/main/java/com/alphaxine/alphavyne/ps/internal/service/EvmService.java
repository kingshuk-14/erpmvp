package com.alphaxine.alphavyne.ps.internal.service;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.config.PsModuleConfig;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Earned value management (PS-004) at WBS element and project level. Per leaf element: BAC = budget; BCWS (planned value) = BAC times the elapsed share of the element's planned start to
 * finish, LINEAR in time (the element dates, else the project dates); BCWP (earned value) = BAC times the latest physical percent complete reported on or before the date; ACWP = posted
 * cost bookings up to the date. Parents are sums of their leaves. CV = BCWP - ACWP, SV = BCWP - BCWS, CPI = BCWP / ACWP, SPI = BCWP / BCWS; EAC by config {@code ps.evm.eac_method}:
 * CPI (BAC / CPI) or BUDGET (ACWP + BAC - BCWP); ETC = EAC - ACWP; VAC = BAC - EAC. Money is exact minor units; ratios are doubles for display.
 */
@Service
public class EvmService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final Clock clock;

    public EvmService(RecordStores stores, ConfigApi config, Clock clock) { this.stores = stores; this.config = config; this.clock = clock; }

    private RecordStore store() { return stores.of("ps"); }

    public Doc progressBeforeSave(Doc d) {
        Doc prj = store().find(PsDocTypes.PROJECT, Data.str(d.data(), "project")).orElseThrow(() -> new PlatformException.Invalid("Project not found."));
        Map<String, Map<String, Object>> el = new HashMap<>();
        for (Map<String, Object> l : Data.lines(prj.data())) el.put(Data.str(l, "wbs"), l);
        List<String> errors = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<Map<String, Object>> lines = Data.lines(d.data());
        if (lines.isEmpty()) errors.add("Report progress on at least one WBS element.");
        for (Map<String, Object> l : lines) {
            String w = Data.str(l, "wbs");
            if (!el.containsKey(w)) errors.add("WBS element " + w + " is not in project " + prj.number() + ".");
            else if (!Data.bool(el.get(w), "leaf")) errors.add("WBS element " + w + " has children; report progress on leaf elements.");
            if (!seen.add(w)) errors.add("WBS element " + w + " is listed twice.");
            long bp = Data.lng(l, "percentBp");
            if (bp < 0 || bp > 10000) errors.add("WBS element " + w + ": percent complete must be between 0 and 10000 basis points.");
        }
        if (LocalDate.parse(Data.str(d.data(), "asOf")).isAfter(LocalDate.now(clock))) errors.add("The progress date is in the future.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** PS-012: with ps.plan.evm_planned_value on, the active cost plan (period to amount) per leaf element; empty otherwise, so planned value stays linear. */
    private Map<String, Map<String, Long>> planByElement(String project) {
        Map<String, Map<String, Long>> out = new HashMap<>();
        if (!config.bool(com.alphaxine.alphavyne.ps.internal.config.PsA1Config.PLAN_FOR_EVM, null)) return out;
        for (Doc pl : store().list(RecordStore.Query.of(com.alphaxine.alphavyne.ps.api.PsA1Types.PLAN).data("project", project).status("ACTIVE").limit(100))) {
            if (!"PLAN".equals(Data.str(pl.data(), "purpose"))) continue;
            for (Map<String, Object> l : Data.lines(pl.data())) if ("COST".equals(Data.str(l, "kind")) && Data.str(l, "wbs") != null) out.computeIfAbsent(Data.str(l, "wbs"), k -> new java.util.TreeMap<>()).merge(Data.str(l, "period"), Data.lng(l, "amount"), Long::sum);
        }
        return out;
    }

    /** Plan cost up to the date: every earlier month in full, the month of the date pro rata to the days elapsed. */
    static long plannedValue(Map<String, Long> periods, LocalDate asOf) {
        long sum = 0;
        String cur = asOf.toString().substring(0, 7);
        for (Map.Entry<String, Long> e : periods.entrySet()) {
            int c = e.getKey().compareTo(cur);
            if (c < 0) sum += e.getValue();
            else if (c == 0) sum += pct(e.getValue(), (double) asOf.getDayOfMonth() / asOf.lengthOfMonth());
        }
        return sum;
    }

    private static long pct(long amount, double fraction) { return BigDecimal.valueOf(amount).multiply(BigDecimal.valueOf(fraction)).setScale(0, RoundingMode.HALF_UP).longValueExact(); }

    private static Double ratio(long a, long b) { return b == 0 ? null : Math.round((double) a / b * 10000) / 10000.0; }

    public Map<String, Object> report(String project, LocalDate asOfIn) {
        Doc prj = store().find(PsDocTypes.PROJECT, project).orElseThrow(() -> new PlatformException.NotFound("Project " + project + " does not exist."));
        LocalDate asOf = asOfIn == null ? LocalDate.now(clock) : asOfIn;
        LocalDate pStart = LocalDate.parse(Data.str(prj.data(), "startDate")), pEnd = LocalDate.parse(Data.str(prj.data(), "endDate"));
        Map<String, Long> pct = new HashMap<>();
        List<Doc> reports = new ArrayList<>(store().list(RecordStore.Query.of(PsDocTypes.PROGRESS).data("project", project).limit(10000)));
        reports.sort(Comparator.comparing((Doc r) -> Data.str(r.data(), "asOf")).thenComparing(Doc::number));
        String lastReport = null;
        for (Doc r : reports) {
            if (LocalDate.parse(Data.str(r.data(), "asOf")).isAfter(asOf)) continue;
            lastReport = Data.str(r.data(), "asOf");
            for (Map<String, Object> l : Data.lines(r.data())) pct.put(Data.str(l, "wbs"), Data.lng(l, "percentBp"));
        }
        Map<String, Long> acwp = new HashMap<>();
        for (Doc c : store().list(RecordStore.Query.of(PsDocTypes.COST).data("project", project).limit(100000)))
            if ("POSTED".equals(c.status()) && !c.docDate().isAfter(asOf)) acwp.merge(Data.str(c.data(), "wbs"), c.amount(), Long::sum);
        List<Map<String, Object>> lines = Data.lines(prj.data());
        Map<String, Map<String, Long>> plannedFromPlan = planByElement(project);
        Map<String, Map<String, Object>> byCode = new LinkedHashMap<>();
        for (Map<String, Object> l : lines) byCode.put(Data.str(l, "wbs"), l);
        Map<String, long[]> v = new LinkedHashMap<>();   // bac, bcws, bcwp, acwp
        for (Map<String, Object> l : lines) v.put(Data.str(l, "wbs"), new long[4]);
        for (Map<String, Object> l : lines) {
            if (!Data.bool(l, "leaf")) continue;
            String w = Data.str(l, "wbs");
            long bac = l.get("budget") == null ? 0 : Data.lng(l, "budget");
            LocalDate s = Data.str(l, "start") == null ? pStart : LocalDate.parse(Data.str(l, "start")), f = Data.str(l, "finish") == null ? pEnd : LocalDate.parse(Data.str(l, "finish"));
            double frac = asOf.isBefore(s) ? 0 : !asOf.isBefore(f) ? 1 : (double) (ChronoUnit.DAYS.between(s, asOf) + 1) / (ChronoUnit.DAYS.between(s, f) + 1);
            Long fromPlan = plannedFromPlan.get(w) == null ? null : plannedValue(plannedFromPlan.get(w), asOf);
            long[] x = {bac, fromPlan != null ? fromPlan : pct(bac, frac), pct(bac, pct.getOrDefault(w, 0L) / 10000.0), acwp.getOrDefault(w, 0L)};
            for (String p = w; p != null; p = Data.str(byCode.get(p), "parent")) for (int i = 0; i < 4; i++) v.get(p)[i] += x[i];
        }
        boolean cpiMethod = !"BUDGET".equalsIgnoreCase(config.string(PsModuleConfig.Keys.EAC_METHOD, null));
        List<Map<String, Object>> rows = new ArrayList<>();
        long[] tot = new long[4];
        for (Map<String, Object> l : lines) {
            long[] x = v.get(Data.str(l, "wbs"));
            if (Data.str(l, "parent") == null) for (int i = 0; i < 4; i++) tot[i] += x[i];
            rows.add(row(Data.str(l, "wbs"), Data.str(l, "name"), Data.str(l, "parent"), Data.bool(l, "leaf"), x, cpiMethod));
        }
        Map<String, Object> total = row("PROJECT", Data.str(prj.data(), "name"), null, false, tot, cpiMethod);
        return Data.mapOf("project", project, "asOf", asOf.toString(), "lastProgressReport", lastReport, "eacMethod", cpiMethod ? "CPI" : "BUDGET", "currency", prj.currency(), "rows", rows, "total", total,
                "assumption", "Planned value is linear in time between the planned start and finish of each leaf element; earned value is budget times reported physical percent complete.");
    }

    private Map<String, Object> row(String wbs, String name, String parent, boolean leaf, long[] x, boolean cpiMethod) {
        long bac = x[0], bcws = x[1], bcwp = x[2], ac = x[3];
        Double cpi = ratio(bcwp, ac), spi = ratio(bcwp, bcws);
        Long eac;
        if (!cpiMethod) eac = ac + bac - bcwp;
        else if (ac == 0) eac = bac;
        else if (bcwp == 0) eac = null;   // cost without any earned value: no meaningful estimate
        else eac = BigDecimal.valueOf(bac).multiply(BigDecimal.valueOf(ac)).divide(BigDecimal.valueOf(bcwp), 0, RoundingMode.HALF_UP).longValueExact();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("wbs", wbs); r.put("name", name); r.put("parent", parent == null ? "" : parent); r.put("leaf", leaf);
        r.put("bac", bac); r.put("bcws", bcws); r.put("bcwp", bcwp); r.put("acwp", ac); r.put("cv", bcwp - ac); r.put("sv", bcwp - bcws); r.put("cpi", cpi); r.put("spi", spi);
        r.put("eac", eac); r.put("etc", eac == null ? null : eac - ac); r.put("vac", eac == null ? null : bac - eac); r.put("percentComplete", bac == 0 ? 0.0 : Math.round((double) bcwp / bac * 10000) / 100.0);
        return r;
    }
}
