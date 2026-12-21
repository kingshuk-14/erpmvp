package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * CO-058 multi-year view: the plans (budgets or forecasts) of several consecutive years side by side per cost centre, with the actual of each year. Plans stay one fiscal year each (approval A-404); this report
 * joins them. For a year the plan used is the approved plan of the chosen kind with the highest number (the newest approved version); a year with none shows a plan of zero and says so. Read only.
 */
@Service
public class CoMultiYearService {
    private final RecordStores stores;
    private final CostCentreReportService reports;

    public CoMultiYearService(RecordStores stores, CostCentreReportService reports) { this.stores = stores; this.reports = reports; }

    @SuppressWarnings("unchecked")
    public Map<String, Object> report(String company, int fromYear, int toYear, String kind, String costCentre) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (toYear < fromYear || toYear - fromYear > 9) throw new PlatformException.Invalid("Give a range of one to ten years.");
        String k = kind == null || kind.isBlank() ? "BUDGET" : kind.trim().toUpperCase();
        if (!k.equals("BUDGET") && !k.equals("FORECAST")) throw new PlatformException.Invalid("The kind is BUDGET or FORECAST.");
        List<Doc> plans = stores.of("co").list(RecordStore.Query.of(CoDocTypes.PLAN).company(company).status("APPROVED").limit(5000));
        Map<String, Map<Integer, long[]>> byCc = new TreeMap<>();   // cost centre -> year -> {plan, actual}
        List<Map<String, Object>> years = new ArrayList<>();
        for (int y = fromYear; y <= toYear; y++) {
            final int year = y;
            Doc plan = plans.stream().filter(p -> String.valueOf(year).equals(Data.str(p.data(), "year")) && k.equals(Data.str(p.data(), "planKind"))).max(Comparator.comparing(Doc::number)).orElse(null);
            years.add(Data.mapOf("year", (long) y, "plan", plan == null ? null : plan.number(), "note", plan == null ? "no approved " + k.toLowerCase() + " for the year" : ""));
            if (plan == null) continue;
            Map<String, Object> rep = reports.periodReport(company, y, costCentre, null, null, null, plan.number());
            for (Map<String, Object> r : (List<Map<String, Object>>) rep.get("rows")) {
                long[] a = byCc.computeIfAbsent(String.valueOf(r.get("costCentre")), c -> new LinkedHashMap<>()).computeIfAbsent(y, z -> new long[2]);
                a[0] += Data.lng(r, "planTotal"); a[1] += Data.lng(r, "total");
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long tp = 0, ta = 0;
        for (var e : byCc.entrySet()) {
            long p = 0, a = 0;
            List<Map<String, Object>> ys = new ArrayList<>();
            for (int y = fromYear; y <= toYear; y++) {
                long[] v = e.getValue().getOrDefault(y, new long[2]);
                ys.add(Data.mapOf("year", (long) y, "plan", v[0], "actual", v[1], "variance", v[1] - v[0]));
                p += v[0]; a += v[1];
            }
            rows.add(Data.mapOf("costCentre", e.getKey(), "years", ys, "planTotal", p, "actualTotal", a, "variance", a - p));
            tp += p; ta += a;
        }
        return Data.mapOf("companyCode", company, "kind", k, "fromYear", (long) fromYear, "toYear", (long) toYear, "plans", years, "rows", rows, "planTotal", tp, "actualTotal", ta, "variance", ta - tp,
                "note", "Plans are one fiscal year each; this report places them side by side. Variance is actual minus plan.");
    }
}
