package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoCommitmentSource;
import com.alphaxine.alphavyne.co.api.CoW1;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Plan against actual against commitment (CO-047, CO-025, CO-024): per cost centre the approved plan of a year, the actual posted in the year, the open purchase order commitments (when co.availability.include_commitments
 * is on) and what is left; per internal order the budget, the collected cost and what is left. A level (OK, WARN, OVER) comes from the configured basis-point thresholds. The report labels and blocks nothing; it posts nothing.
 * The year end estimate is actual plus commitments plus the plan of the months after the as-of month (the plan, not a prediction).
 */
@Service
public class CoAvailabilityService {
    private final RecordStores stores;
    private final ConfigApi config;
    private final CostCentreReportService reports;
    private final InternalOrderService orders;
    private final List<CoCommitmentSource> commitments;

    public CoAvailabilityService(RecordStores stores, ConfigApi config, CostCentreReportService reports, InternalOrderService orders, List<CoCommitmentSource> commitments) {
        this.stores = stores; this.config = config; this.reports = reports; this.orders = orders; this.commitments = commitments == null ? List.of() : commitments;
    }

    private RecordStore store() { return stores.of("co"); }

    /** OK, WARN or OVER for a used share in basis points; 0 thresholds mean no WARN level and OVER above 100 percent. */
    String level(long usedBp, String company) {
        long warn = config.number(CoW1.CFG_AVAIL_WARN_BP, company), over = config.number(CoW1.CFG_AVAIL_ERROR_BP, company);
        if (over <= 0) over = 10000;
        if (usedBp > over) return "OVER";
        if (warn > 0 && usedBp >= warn) return "WARN";
        return "OK";
    }

    private static long bp(long used, long limit) { return limit <= 0 ? (used > 0 ? Long.MAX_VALUE : 0) : java.math.BigDecimal.valueOf(used).multiply(java.math.BigDecimal.valueOf(10000)).divide(java.math.BigDecimal.valueOf(limit), 0, java.math.RoundingMode.HALF_UP).longValue(); }

    @SuppressWarnings("unchecked")
    public Map<String, Object> costCentres(String company, int year, String planNumber, int asOfMonth, String costCentre) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (planNumber == null || planNumber.isBlank()) throw new PlatformException.Invalid("Give the approved plan version to compare with.");
        if (asOfMonth < 1 || asOfMonth > 12) throw new PlatformException.Invalid("The as-of month is 1 to 12.");
        Doc plan = store().find(CoDocTypes.PLAN, planNumber).orElseThrow(() -> new PlatformException.NotFound("Plan " + planNumber + " does not exist."));
        if (!"APPROVED".equals(plan.status())) throw new PlatformException.Invalid("Plan " + planNumber + " is " + plan.status() + "; compare with an approved plan.");
        Map<String, Object> rep = reports.periodReport(company, year, costCentre, null, null, null, planNumber);
        Map<String, long[]> byCc = new TreeMap<>();   // {plan year, plan after as-of month, actual, committed}
        for (Map<String, Object> r : (List<Map<String, Object>>) rep.get("rows")) {
            long[] a = byCc.computeIfAbsent(String.valueOf(r.get("costCentre")), k -> new long[4]);
            a[0] += Data.lng(r, "planTotal"); a[2] += Data.lng(r, "total");
            List<?> pm = (List<?>) r.get("planMonths");
            for (int m = asOfMonth + 1; m <= 12; m++) a[1] += Data.lng(Map.of("v", pm.get(m - 1)), "v");
        }
        boolean on = config.bool(CoW1.CFG_AVAIL_COMMITMENTS, company);
        int committedLines = 0;
        if (on) for (CoCommitmentSource api : commitments) for (CoCommitmentSource.Commitment c : api.openFor(company)) {
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(c.costCentre())) continue;
            byCc.computeIfAbsent(c.costCentre(), k -> new long[4])[3] += c.openValue(); committedLines++;
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long tp = 0, ta = 0, tc = 0; int warn = 0, over = 0;
        for (var e : byCc.entrySet()) {
            long[] v = e.getValue();
            long used = v[2] + v[3], usedBp = bp(used, v[0]);
            String lv = v[0] == 0 && used == 0 ? "OK" : level(usedBp, company);
            if ("WARN".equals(lv)) warn++; else if ("OVER".equals(lv)) over++;
            tp += v[0]; ta += v[2]; tc += v[3];
            rows.add(Data.mapOf("costCentre", e.getKey(), "plan", v[0], "actual", v[2], "committed", v[3], "available", v[0] - used, "usedBp", usedBp == Long.MAX_VALUE ? null : usedBp, "level", lv, "yearEndEstimate", v[2] + v[3] + v[1]));
        }
        return Data.mapOf("companyCode", company, "year", (long) year, "plan", planNumber, "asOfMonth", (long) asOfMonth, "commitmentsCounted", on, "committedLines", (long) committedLines, "rows", rows,
                "totalPlan", tp, "totalActual", ta, "totalCommitted", tc, "totalAvailable", tp - ta - tc, "warn", (long) warn, "over", (long) over,
                "note", on ? "Committed = open purchase order lines that name the cost centre (ordered minus received, at the order price, net of tax). A cost centre with commitments but no plan is OVER." : "co.availability.include_commitments is off: committed is 0 and only plan and actual are compared.");
    }

    /** The internal orders of the company with budget, collected cost and the level; same thresholds. Orders have no purchase-order link yet, so commitments are not counted for them. */
    public Map<String, Object> orders(String company) {
        List<Map<String, Object>> rows = new ArrayList<>();
        int warn = 0, over = 0;
        for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.INTORDER).company(company).limit(20000))) {
            if ("PLANNED".equals(o.status()) || "CLOSED".equals(o.status())) continue;
            Map<String, Object> pos = orders.position(o);
            long budget = (Long) pos.get("budget"), collected = (Long) pos.get("collected"), usedBp = bp(collected, budget);
            String lv = budget == 0 && collected == 0 ? "OK" : level(usedBp, company);
            if ("WARN".equals(lv)) warn++; else if ("OVER".equals(lv)) over++;
            rows.add(Data.mapOf("order", o.number(), "name", Data.str(o.data(), "name"), "status", o.status(), "budget", budget, "collected", collected, "available", budget - collected, "usedBp", usedBp == Long.MAX_VALUE ? null : usedBp, "level", lv));
        }
        rows.sort((a, b) -> String.valueOf(a.get("order")).compareTo(String.valueOf(b.get("order"))));
        return Data.mapOf("companyCode", company, "rows", rows, "warn", (long) warn, "over", (long) over, "note", "Released and technically complete orders. The level labels only; the hard stop is co.order.block_overrun.");
    }

    @SuppressWarnings("unchecked")
    public String csv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("costCentre,plan,actual,committed,available,usedBp,level,yearEndEstimate\n");
        for (Map<String, Object> x : (List<Map<String, Object>>) r.get("rows"))
            sb.append(CoB2Service.csv(x.get("costCentre"))).append(',').append(x.get("plan")).append(',').append(x.get("actual")).append(',').append(x.get("committed")).append(',').append(x.get("available")).append(',').append(x.get("usedBp") == null ? "" : x.get("usedBp")).append(',').append(x.get("level")).append(',').append(x.get("yearEndEstimate")).append('\n');
        return sb.toString();
    }

    private static String m(Object v) { return com.alphaxine.alphavyne.platform.common.pdf.IndianMoney.group(v instanceof Number n ? n.longValue() : 0, 2); }

    /** The plan against actual variance report of a year as PDF (CO-079): one row per cost centre and cost element, with the totals. The figures are those of the period report. */
    @SuppressWarnings("unchecked")
    public byte[] variancePdf(String company, int year, String planNumber, String costCentre, String name, String footer) {
        if (planNumber == null || planNumber.isBlank()) throw new PlatformException.Invalid("Give the plan version to compare with.");
        Map<String, Object> rep = reports.periodReport(company, year, costCentre, null, null, null, planNumber);
        com.alphaxine.alphavyne.platform.common.pdf.TablePdf pdf = new com.alphaxine.alphavyne.platform.common.pdf.TablePdf(name, "Cost-centre variance report", "Company code " + company + "  |  year " + year + "  |  plan " + planNumber + "  |  amounts in company currency", footer);
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> r : (List<Map<String, Object>>) rep.get("rows")) rows.add(List.of(String.valueOf(r.get("costCentre")), String.valueOf(r.get("costElement")), m(r.get("planTotal")), m(r.get("total")), m(r.get("variance"))));
        rows.add(List.of("Total", "", m(rep.get("planTotal")), m(rep.get("total")), m(rep.get("variance"))));
        pdf.table(List.of("Cost centre", "Cost element", "Plan", "Actual", "Variance"), new double[] {2, 2, 2, 2, 2}, new boolean[] {false, false, true, true, true}, rows);
        pdf.note("Variance is actual minus plan: a positive figure is a cost above the plan. Management information, not a statutory statement.");
        return pdf.build();
    }
}
