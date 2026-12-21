package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoA1;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * CO-012: cost-centre line items with the document each came from, and the period report (cost elements by month) of a year, optionally against an approved plan version. Read-only. A saved report
 * variant (reference REPORT_VARIANT) supplies the selection; anything given explicitly overrides it.
 */
@Service
public class CostCentreReportService {
    private final RecordStores stores;
    private final PlanningService planning;

    public CostCentreReportService(RecordStores stores, PlanningService planning) { this.stores = stores; this.planning = planning; }

    private RecordStore store() { return stores.of("co"); }

    private Doc variant(String code, String report) {
        if (code == null || code.isBlank()) return null;
        Doc v = store().find("ref." + CoA1.REPORT_VARIANT, code.trim().toUpperCase()).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("Report variant " + code + " does not exist or is inactive."));
        if (!report.equals(Data.str(v.data(), "report"))) throw new PlatformException.Invalid("Variant " + code + " is saved for " + Data.str(v.data(), "report") + ", not " + report + ".");
        return v;
    }

    private static String pick(String given, Doc v, String key) { return given != null && !given.isBlank() ? given : v == null ? null : Data.str(v.data(), key); }

    private static boolean inRange(String element, String from, String to) { return element != null && (from == null || element.compareTo(from) >= 0) && (to == null || element.compareTo(to) <= 0); }

    /** Where a posting came from: the allocation run, reposting or order settlement document, or the manual posting itself. */
    static Map<String, Object> origin(Doc a) {
        String src = Data.str(a.data(), "source");
        String type, doc;
        if (src == null || "manual".equals(src)) { type = CoDocTypes.ACTUAL; doc = a.number(); }
        else if (src.startsWith("co:")) { type = src.substring(3).startsWith("ABC") ? CoDocTypes.ABCRUN : CoDocTypes.RUN; doc = src.substring(3); }
        else if (src.startsWith("repost:")) { type = CoA1.REPOST; doc = src.substring(7); }
        else if (src.startsWith("settlement")) { type = CoDocTypes.INTORDER; doc = Data.str(a.data(), "internalOrder") != null ? Data.str(a.data(), "internalOrder") : Data.str(a.data(), "settledFromOrder"); }
        else { type = "SOURCE"; doc = src; }
        return Data.mapOf("kind", type, "number", doc);
    }

    public Map<String, Object> lineItems(String company, String costCentre, String from, String to, String elementFrom, String elementTo, String variantCode, int limit) {
        Doc v = variant(variantCode, "LINE_ITEMS");
        String cc = pick(costCentre, v, "costCentre"), ef = pick(elementFrom, v, "elementFrom"), et = pick(elementTo, v, "elementTo");
        LocalDate f = from == null ? null : LocalDate.parse(from), t = to == null ? null : LocalDate.parse(to);
        int cap = Math.max(1, Math.min(limit <= 0 ? 500 : limit, 5000));
        List<Map<String, Object>> rows = new ArrayList<>();
        long total = 0; boolean truncated = false;
        List<Doc> all = new ArrayList<>(store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(200_000)));
        all.sort(java.util.Comparator.comparing(Doc::docDate).thenComparing(Doc::number));
        for (Doc a : all) {
            if ((f != null && a.docDate().isBefore(f)) || (t != null && a.docDate().isAfter(t))) continue;
            if (cc != null && !cc.equals(Data.str(a.data(), "costCentre"))) continue;
            if ((ef != null || et != null) && !inRange(Data.str(a.data(), "costElement"), ef, et)) continue;
            total += a.amount();
            if (rows.size() >= cap) { truncated = true; continue; }
            rows.add(Data.mapOf("number", a.number(), "date", a.docDate().toString(), "costCentre", Data.str(a.data(), "costCentre"), "costElement", Data.str(a.data(), "costElement"), "amount", a.amount(), "text", Data.str(a.data(), "description"),
                    "order", Data.str(a.data(), "internalOrder"), "profitCentre", Data.str(a.data(), "profitCentre"), "origin", origin(a)));
        }
        return Data.mapOf("companyCode", company, "rows", rows, "total", total, "truncated", truncated, "variant", variantCode);
    }

    /** Cost elements by month of one year for a cost centre (or all), with the totals; with a plan number the plan of the same cells and the variance. */
    public Map<String, Object> periodReport(String company, int year, String costCentre, String elementFrom, String elementTo, String variantCode, String planNumber) {
        Doc v = variant(variantCode, "PERIOD_REPORT");
        String cc = pick(costCentre, v, "costCentre"), ef = pick(elementFrom, v, "elementFrom"), et = pick(elementTo, v, "elementTo");
        Map<String, long[]> cells = new TreeMap<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(200_000))) {
            if (a.docDate().getYear() != year) continue;
            if (cc != null && !cc.equals(Data.str(a.data(), "costCentre"))) continue;
            String el = Data.str(a.data(), "costElement");
            if ((ef != null || et != null) && !inRange(el, ef, et)) continue;
            cells.computeIfAbsent((cc == null ? Data.str(a.data(), "costCentre") : cc) + "\u0000" + el, k -> new long[13])[a.docDate().getMonthValue()] += a.amount();
        }
        Map<String, long[]> plan = new TreeMap<>();
        if (planNumber != null && !planNumber.isBlank()) {
            Doc p = store().find(CoDocTypes.PLAN, planNumber).orElseThrow(() -> new PlatformException.NotFound("Plan " + planNumber + " does not exist."));
            if (!p.companyCode().equals(company) || !Data.str(p.data(), "year").equals(String.valueOf(year))) throw new PlatformException.Invalid("Plan " + planNumber + " is not the plan of " + company + " for " + year + ".");
            for (Map<String, Object> l : Data.lines(p.data())) {
                String lc = Data.str(l, "costCentre"), el = Data.str(l, "costElement");
                if ((cc != null && !cc.equals(lc)) || ((ef != null || et != null) && !inRange(el, ef, et))) continue;
                long[] arr = plan.computeIfAbsent(lc + "\u0000" + el, k -> new long[13]);
                if (l.get("months") instanceof List<?> ms) for (int m = 1; m <= 12; m++) arr[m] += Data.lng(Map.of("v", ms.get(m - 1)), "v");
            }
        }
        java.util.Set<String> keys = new java.util.TreeSet<>(cells.keySet()); keys.addAll(plan.keySet());
        List<Map<String, Object>> rows = new ArrayList<>();
        long[] totA = new long[13], totP = new long[13];
        for (String k : keys) {
            String[] p = k.split("\u0000", 2);
            long[] a = cells.getOrDefault(k, new long[13]), pl = plan.getOrDefault(k, new long[13]);
            List<Long> months = new ArrayList<>(), plans = new ArrayList<>();
            long ta = 0, tp = 0;
            for (int m = 1; m <= 12; m++) { months.add(a[m]); plans.add(pl[m]); ta += a[m]; tp += pl[m]; totA[m] += a[m]; totP[m] += pl[m]; }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("costCentre", p[0]); row.put("costElement", p[1]); row.put("months", months); row.put("total", ta);
            if (planNumber != null && !planNumber.isBlank()) { row.put("planMonths", plans); row.put("planTotal", tp); row.put("variance", ta - tp); }
            rows.add(row);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("companyCode", company); out.put("year", (long) year); out.put("rows", rows);
        List<Long> tm = new ArrayList<>(); long all = 0, allP = 0;
        for (int m = 1; m <= 12; m++) { tm.add(totA[m]); all += totA[m]; allP += totP[m]; }
        out.put("totalMonths", tm); out.put("total", all);
        if (planNumber != null && !planNumber.isBlank()) { out.put("planTotal", allP); out.put("variance", all - allP); out.put("plan", planNumber); }
        return out;
    }
}
