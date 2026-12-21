package com.alphaxine.alphavyne.co.internal.service;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.fi.api.ExpenseMovementQueries;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.pdf.IndianMoney;
import com.alphaxine.alphavyne.platform.common.pdf.TablePdf;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave B2 Controlling reads: the internal order report across orders (CO-028), CSV of posted actuals and PDF of the cost report and the order report (CO-064, CO-079), and the reconciliation of the
 * profitability revenue with the ledger (CO-052). Read only; nothing is posted or settled.
 */
@Service
public class CoB2Service {
    private final RecordStores stores;
    private final ConfigApi config;
    private final InternalOrderService orders;
    private final List<ProfitabilitySource> sources;
    private final ExpenseMovementQueries ledger;
    private final OrgDirectory org;

    public CoB2Service(RecordStores stores, ConfigApi config, InternalOrderService orders, List<ProfitabilitySource> sources, ExpenseMovementQueries ledger, OrgDirectory org) {
        this.org = org; this.stores = stores; this.config = config; this.orders = orders; this.sources = sources; this.ledger = ledger;
    }

    private RecordStore store() { return stores.of("co"); }

    // ---- CO-028 order report -------------------------------------------------------------------------------------------------------------------

    /** Every internal order of the company with budget, collected cost, remaining budget, unsettled balance and the share of the budget used; over-budget orders are flagged. */
    public Map<String, Object> orderReport(String company, String status) {
        List<Map<String, Object>> rows = new ArrayList<>();
        long tb = 0, tc = 0, tu = 0; int over = 0;
        for (Doc o : store().list(RecordStore.Query.of(CoDocTypes.INTORDER).company(company).limit(20000))) {
            if (status != null && !status.isBlank() && !status.equals(o.status())) continue;
            Map<String, Object> pos = orders.position(o);
            long budget = (Long) pos.get("budget"), collected = (Long) pos.get("collected");
            boolean ov = budget > 0 && collected > budget;
            if (ov) over++;
            tb += budget; tc += collected; tu += (Long) pos.get("unsettled");
            rows.add(Data.mapOf("order", o.number(), "name", Data.str(o.data(), "name"), "status", o.status(), "responsible", Data.str(o.data(), "responsible"), "budget", budget, "collected", collected, "remainingBudget", budget - collected,
                    "unsettled", pos.get("unsettled"), "settled", pos.get("settled"), "usedBp", budget == 0 ? null : collected * 10000 / budget, "overBudget", ov));
        }
        rows.sort((a, b) -> String.valueOf(a.get("order")).compareTo(String.valueOf(b.get("order"))));
        return Data.mapOf("company", company, "rows", rows, "orders", (long) rows.size(), "totalBudget", tb, "totalCollected", tc, "totalUnsettled", tu, "overBudgetOrders", (long) over);
    }

    @SuppressWarnings("unchecked")
    public String orderCsv(Map<String, Object> r) {
        StringBuilder sb = new StringBuilder("order,name,status,responsible,budget,collected,remaining,unsettled,settled,overBudget\n");
        for (Map<String, Object> x : (List<Map<String, Object>>) r.get("rows"))
            sb.append(x.get("order")).append(',').append(csv(x.get("name"))).append(',').append(x.get("status")).append(',').append(csv(x.get("responsible"))).append(',').append(x.get("budget")).append(',').append(x.get("collected")).append(',')
                    .append(x.get("remainingBudget")).append(',').append(x.get("unsettled")).append(',').append(x.get("settled")).append(',').append(x.get("overBudget")).append('\n');
        return sb.toString();
    }

    static String csv(Object o) { String s = o == null ? "" : String.valueOf(o); return s.contains(",") || s.contains("\"") || s.contains("\n") ? "\"" + s.replace("\"", "\"\"") + "\"" : s; }

    @SuppressWarnings("unchecked")
    public byte[] orderPdf(Map<String, Object> r, String name, String footer) {
        TablePdf pdf = new TablePdf(name, "Internal order report", "Company code " + r.get("company") + "  |  " + r.get("orders") + " order(s)  |  amounts in company currency", footer);
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> x : (List<Map<String, Object>>) r.get("rows"))
            rows.add(List.of(String.valueOf(x.get("order")), String.valueOf(x.get("name")), String.valueOf(x.get("status")), m(x.get("budget")), m(x.get("collected")), m(x.get("remainingBudget")), m(x.get("unsettled"))));
        pdf.table(List.of("Order", "Name", "Status", "Budget", "Collected", "Remaining", "Unsettled"), new double[] {2, 3, 2, 2, 2, 2, 2}, new boolean[] {false, false, false, true, true, true, true}, rows);
        pdf.note("Totals: budget " + m(r.get("totalBudget")) + ", collected " + m(r.get("totalCollected")) + ", unsettled " + m(r.get("totalUnsettled")) + ". Orders over budget: " + r.get("overBudgetOrders") + ".");
        return pdf.build();
    }

    /** The cost report by element group (CO-009) as PDF; the report map comes from the existing report run. */
    @SuppressWarnings("unchecked")
    public byte[] costReportPdf(Map<String, Object> report, String name, String footer) {
        TablePdf pdf = new TablePdf(name, "Cost report by cost element group", "Company code " + report.get("company") + "  |  year " + report.get("year") + ", months " + report.get("fromMonth") + " to " + report.get("toMonth")
                + (report.get("costCentre") == null ? "" : "  |  cost centre " + report.get("costCentre")), footer);
        List<List<String>> rows = new ArrayList<>();
        for (Map<String, Object> x : (List<Map<String, Object>>) report.get("rows")) rows.add(List.of(String.valueOf(x.get("group")), m(x.get("plan")), m(x.get("actual")), m(x.get("variance"))));
        rows.add(List.of("Total", m(report.get("totalPlan")), m(report.get("totalActual")), m(report.get("totalVariance"))));
        pdf.table(List.of("Group", "Plan", "Actual", "Variance"), new double[] {3, 2, 2, 2}, new boolean[] {false, true, true, true}, rows);
        pdf.note((String) report.get("note"));
        return pdf.build();
    }

    private static String m(Object v) { return IndianMoney.group(v instanceof Number n ? n.longValue() : 0, 2); }

    // ---- CO-064 actuals export ---------------------------------------------------------------------------------------------------------------

    /** Posted actuals of a company between two dates (optionally of one cost centre) as CSV: date, number, cost centre, element, order, amount, text. */
    public String actualsCsv(String company, LocalDate from, LocalDate to, String costCentre) {
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from and to (to not before from).");
        StringBuilder sb = new StringBuilder("date,number,costCentre,costElement,internalOrder,amount,currency,text\n");
        List<Doc> docs = new ArrayList<>();
        for (Doc a : store().list(RecordStore.Query.of(CoDocTypes.ACTUAL).company(company).status("POSTED").limit(200000))) {
            LocalDate d = a.docDate();
            if (d == null || d.isBefore(from) || d.isAfter(to)) continue;
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(Data.str(a.data(), "costCentre"))) continue;
            docs.add(a);
        }
        docs.sort((a, b) -> a.docDate().compareTo(b.docDate()) != 0 ? a.docDate().compareTo(b.docDate()) : a.number().compareTo(b.number()));
        for (Doc a : docs)
            sb.append(a.docDate()).append(',').append(a.number()).append(',').append(csv(Data.str(a.data(), "costCentre"))).append(',').append(csv(Data.str(a.data(), "costElement"))).append(',').append(csv(Data.str(a.data(), "internalOrder"))).append(',')
                    .append(a.amount()).append(',').append(csv(a.currency())).append(',').append(csv(Data.str(a.data(), "text"))).append('\n');
        return sb.toString();
    }

    // ---- CO-052 profitability reconciliation ---------------------------------------------------------------------------------------------

    /**
     * Revenue of the profitability facts (company currency, positive revenue and negative credits) against the ledger movement of the sales revenue accounts (co.pa.revenue_accounts; blank = every income account), per
     * month and in total. Facts in another currency are counted and left out of the sum. A difference is shown, never adjusted.
     */
    public Map<String, Object> paReconciliation(String company, LocalDate from, LocalDate to) {
        if (company == null || company.isBlank()) throw new PlatformException.Invalid("Give the company code.");
        if (from == null || to == null || to.isBefore(from)) throw new PlatformException.Invalid("Give a period: from and to (to not before from).");
        long tolerance = config.number(CoB2.CFG_PA_TOLERANCE, company);
        String listed = config.string(CoB2.CFG_PA_REVENUE_ACCOUNTS, company);
        Set<String> accounts = new HashSet<>();
        if (listed != null) for (String a : listed.split(",")) if (!a.isBlank()) accounts.add(a.trim());
        Map<String, long[]> months = new TreeMap<>();   // month -> {ledger, profitability}
        long otherCurrency = 0, facts = 0;
        for (ProfitabilitySource src : sources) for (ProfitabilitySource.Fact f : src.facts(company, from, to)) {
            if (f.kind() != ProfitabilitySource.Kind.REVENUE) continue;
            facts++;
            String cur = f.currency();
            if (cur != null && !companyCurrency(company).equals(cur)) { otherCurrency++; continue; }
            months.computeIfAbsent(f.date().toString().substring(0, 7), k -> new long[2])[1] += f.amount();
        }
        Map<String, String> names = ledger.accountNames();
        Map<String, Long> byAccount = new TreeMap<>();
        for (java.time.YearMonth ym = java.time.YearMonth.from(from); !ym.isAfter(java.time.YearMonth.from(to)); ym = ym.plusMonths(1)) {
            LocalDate f = ym.atDay(1).isBefore(from) ? from : ym.atDay(1), t = ym.atEndOfMonth().isAfter(to) ? to : ym.atEndOfMonth();
            for (Map.Entry<String, Long> e : ledger.incomeMovement(company, f, t).entrySet()) {
                if (!accounts.isEmpty() && !accounts.contains(e.getKey())) continue;
                months.computeIfAbsent(ym.toString(), k -> new long[2])[0] += e.getValue();
                byAccount.merge(e.getKey(), e.getValue(), Long::sum);
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        long tl = 0, tp = 0;
        for (var e : months.entrySet()) { tl += e.getValue()[0]; tp += e.getValue()[1]; rows.add(Data.mapOf("period", e.getKey(), "ledger", e.getValue()[0], "profitability", e.getValue()[1], "difference", e.getValue()[0] - e.getValue()[1])); }
        List<Map<String, Object>> accts = new ArrayList<>();
        byAccount.forEach((k, v) -> accts.add(Data.mapOf("account", k, "name", names.get(k), "ledger", v)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("company", company); out.put("from", from.toString()); out.put("to", to.toString()); out.put("rows", rows); out.put("accounts", accts);
        out.put("ledgerTotal", tl); out.put("profitabilityTotal", tp); out.put("difference", tl - tp); out.put("tolerance", tolerance); out.put("matched", Math.abs(tl - tp) <= tolerance);
        out.put("revenueFacts", facts); out.put("factsInOtherCurrency", otherCurrency); out.put("accountsRule", accounts.isEmpty() ? "every income account" : String.join(",", accounts));
        out.put("note", "Profitability revenue comes from billing documents; the ledger movement is credit minus debit of the income accounts. Differences are shown, never adjusted. Set co.pa.revenue_accounts to compare only sales revenue.");
        return out;
    }

    private String companyCurrency(String company) { return org.companyCurrency(company).orElse("INR"); }
}
