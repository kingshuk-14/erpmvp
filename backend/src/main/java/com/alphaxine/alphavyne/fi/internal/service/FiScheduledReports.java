package com.alphaxine.alphavyne.fi.internal.service;

import com.alphaxine.alphavyne.fi.api.ScheduledReportSource;
import com.alphaxine.alphavyne.fi.internal.domain.Company;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** The Finance reports that can be downloaded as CSV and scheduled (FI-140): trial balance and G/L budget against actual, both for the month and the fiscal year to date. */
public final class FiScheduledReports {
    private FiScheduledReports() {}

    @Component
    public static class TrialBalance implements ScheduledReportSource {
        private final ReportService reports;
        public TrialBalance(ReportService reports) { this.reports = reports; }
        @Override public String id() { return "TRIAL_BALANCE"; }
        @Override public String title() { return "Trial balance at the end of the month (Ind AS ledger, company currency)"; }

        @Override
        public Output render(String company, YearMonth period) {
            ReportService.TrialBalance tb = reports.trialBalance(company, Ledger.IND_AS, null, period.atEndOfMonth(), false);
            StringBuilder sb = new StringBuilder("company,asOf,account,name,type,debit,credit\n");
            for (ReportService.TrialBalanceRow r : tb.rows())
                sb.append(ScheduledReportService.cell(company)).append(',').append(period.atEndOfMonth()).append(',').append(ScheduledReportService.cell(r.code())).append(',').append(ScheduledReportService.cell(r.name())).append(',').append(r.type() == null ? "" : r.type()).append(',').append(r.debit()).append(',').append(r.credit()).append('\n');
            sb.append(ScheduledReportService.cell(company)).append(',').append(period.atEndOfMonth()).append(",TOTAL,,,").append(tb.totalDebit()).append(',').append(tb.totalCredit()).append('\n');
            return new Output("trial-balance-" + company + "-" + period + ".csv", "text/csv", sb.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    @Component
    public static class BudgetVsActual implements ScheduledReportSource {
        private final FiB2Service b2;
        private final LedgerStore store;
        public BudgetVsActual(FiB2Service b2, LedgerStore store) { this.b2 = b2; this.store = store; }
        @Override public String id() { return "GL_BUDGET_VS_ACTUAL"; }
        @Override public String title() { return "G/L budget against actual, fiscal year to the end of the month"; }

        @Override
        public Output render(String company, YearMonth period) {
            Company co = store.company(company).orElseThrow(() -> new PlatformException.Invalid("Company code " + company + " is not set up in Finance."));
            int start = co.fyStartMonth(), year = period.getMonthValue() >= start ? period.getYear() : period.getYear() - 1, idx = (period.getMonthValue() - start + 12) % 12 + 1;
            Map<String, Object> r = b2.budgetVsActual(company, Ledger.IND_AS, year, 1, idx);
            return new Output("gl-budget-vs-actual-" + company + "-" + period + ".csv", "text/csv", b2.budgetCsv(r).getBytes(StandardCharsets.UTF_8));
        }
    }

    /** FI-157: the trial balance at the end of the month beside the same date a year earlier, per account: the comparatives of a statement, from the ledger (after the history has been loaded as opening balances and documents). */
    @Component
    public static class PriorYearComparative implements ScheduledReportSource {
        private final ReportService reports;
        public PriorYearComparative(ReportService reports) { this.reports = reports; }
        @Override public String id() { return "TB_PRIOR_YEAR"; }
        @Override public String title() { return "Trial balance with the same date of the year before (net balance per account, company currency)"; }

        @Override
        public Output render(String company, YearMonth period) {
            LocalDate now = period.atEndOfMonth(), before = period.minusYears(1).atEndOfMonth();
            Map<String, long[]> by = new java.util.TreeMap<>();
            Map<String, String[]> names = new java.util.HashMap<>();
            for (ReportService.TrialBalanceRow r : reports.trialBalance(company, Ledger.IND_AS, null, now, false).rows()) { by.computeIfAbsent(r.code(), k -> new long[2])[0] = r.debit() - r.credit(); names.put(r.code(), new String[] {r.name(), String.valueOf(r.type())}); }
            for (ReportService.TrialBalanceRow r : reports.trialBalance(company, Ledger.IND_AS, null, before, false).rows()) { by.computeIfAbsent(r.code(), k -> new long[2])[1] = r.debit() - r.credit(); names.putIfAbsent(r.code(), new String[] {r.name(), String.valueOf(r.type())}); }
            StringBuilder sb = new StringBuilder("company,account,name,type,balance " + now + ",balance " + before + ",change\n");
            long a = 0, b = 0;
            for (var e : by.entrySet()) {
                long c = e.getValue()[0], p = e.getValue()[1];
                a += c; b += p;
                sb.append(ScheduledReportService.cell(company)).append(',').append(ScheduledReportService.cell(e.getKey())).append(',').append(ScheduledReportService.cell(names.get(e.getKey())[0])).append(',').append(ScheduledReportService.cell(names.get(e.getKey())[1])).append(',').append(c).append(',').append(p).append(',').append(c - p).append('\n');
            }
            sb.append(ScheduledReportService.cell(company)).append(",TOTAL,,,").append(a).append(',').append(b).append(',').append(a - b).append('\n');
            return new Output("trial-balance-comparative-" + company + "-" + period + ".csv", "text/csv", sb.toString().getBytes(StandardCharsets.UTF_8));
        }
    }
}
