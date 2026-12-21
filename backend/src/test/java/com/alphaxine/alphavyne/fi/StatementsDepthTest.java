package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Statements depth: comparative statements, indirect cash flow that reconciles to the cash line, drill-down to accounts. */
class StatementsDepthTest {
    private static final String C = "1000";
    private final FiEnv env = new FiEnv().company(C, "INR", null, 2026);
    private final LocalDate APR = LocalDate.parse("2026-04-01"), SEP = LocalDate.parse("2026-09-30"), OCT = LocalDate.parse("2026-10-01"), MAR = LocalDate.parse("2027-03-31");

    private void post(String date, String dr, String cr, long amt) {
        env.ledger.post(new Draft(C, LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "t", "", List.of(new Draft.DraftLine(dr, amt, null, ""), new Draft.DraftLine(cr, null, amt, "")), null), "u");
    }

    private void seed() {
        post("2026-04-10", "160200", "310100", 1_000_000);   // capital paid in
        post("2026-05-10", "110100", "160200", 400_000);     // equipment bought for cash
        post("2026-06-10", "170100", "410100", 500_000);     // revenue on credit
        post("2026-07-10", "160200", "170100", 300_000);     // customer pays part
        post("2026-08-10", "520100", "160200", 120_000);     // salaries
        post("2026-09-30", "540100", "110900", 40_000);      // depreciation
        post("2027-01-10", "160200", "410100", 100_000);     // cash sale in the later period
    }

    @Test void cashFlowIsIndirectAndReconcilesToTheCashLine() {
        seed();
        ReportService.CashFlow cf = env.reports.cashFlow(C, Ledger.IND_AS, APR, SEP);
        assertEquals(340_000, cf.profit());
        assertEquals(40_000, cf.rows().stream().filter(r -> r.key().equals("DEPRECIATION") && r.section().equals("OPERATING")).mapToLong(ReportService.CfRow::amount).sum());
        assertEquals(340_000 + 40_000 - 200_000, cf.operating(), "profit + depreciation - increase in other current assets");
        assertEquals(-400_000, cf.investing(), "equipment bought; depreciation is non-cash");
        assertEquals(1_000_000, cf.financing());
        assertEquals(780_000, cf.netChange());
        assertEquals(0, cf.openingCash());
        assertEquals(780_000, cf.closingCash());
        assertTrue(cf.reconciled());
        // a second period starts from the closing cash of the first and reconciles again
        ReportService.CashFlow cf2 = env.reports.cashFlow(C, Ledger.IND_AS, OCT, MAR);
        assertEquals(780_000, cf2.openingCash());
        assertEquals(100_000, cf2.netChange());
        assertEquals(100_000, cf2.profit());
        assertTrue(cf2.reconciled());
        assertTrue(env.reports.cashFlow(C, Ledger.US_GAAP, APR, SEP).reconciled(), "the US GAAP layout reconciles too");
    }

    @Test void cashFlowStaysReconciledAcrossYearEndClose() {
        seed();
        env.yearEnd.close(C, 2026, "fin");
        ReportService.CashFlow cf = env.reports.cashFlow(C, Ledger.IND_AS, APR, MAR);
        assertEquals(440_000, cf.profit());
        assertEquals(880_000, cf.closingCash());
        assertTrue(cf.reconciled());
    }

    @Test void comparativeIncomeStatementShowsChangeAndPercentage() {
        seed();
        ReportService.ComparativeIncomeStatement cmp = env.reports.comparativeIncomeStatement(C, Ledger.IND_AS, APR, SEP, OCT, MAR);
        ReportService.CmpRow rev = cmp.rows().stream().filter(r -> "REV_OPS".equals(r.key())).findFirst().orElseThrow();
        assertEquals(500_000, rev.amount());
        assertEquals(100_000, rev.prior());
        assertEquals(400_000, rev.change());
        assertEquals(40_000L, (long) rev.changeBp(), "+400% in basis points");
        ReportService.CmpRow tax = cmp.rows().stream().filter(r -> "CUR_TAX".equals(r.key())).findFirst().orElseThrow();
        assertTrue(tax.changeBp() == null, "no percentage when the prior amount is zero");
        assertEquals(340_000, cmp.profit());
        assertEquals(100_000, cmp.priorProfit());
    }

    @Test void comparativeBalanceSheetCarriesBothDatesAndStaysBalanced() {
        seed();
        ReportService.ComparativeBalanceSheet cmp = env.reports.comparativeBalanceSheet(C, Ledger.IND_AS, MAR, SEP);
        assertTrue(cmp.balanced());
        long cashNow = cmp.assets().stream().flatMap(b -> b.lines().stream()).filter(l -> l.key().equals("CASH")).mapToLong(ReportService.CmpBsLine::amount).sum();
        long cashThen = cmp.assets().stream().flatMap(b -> b.lines().stream()).filter(l -> l.key().equals("CASH")).mapToLong(ReportService.CmpBsLine::prior).sum();
        assertEquals(880_000, cashNow);
        assertEquals(780_000, cashThen);
        assertEquals(cmp.totalAssets(), cmp.totalEquityLiab());
        assertEquals(cmp.priorTotalAssets(), cmp.priorTotalEquityLiab());
    }

    @Test void drillDownListsTheAccountsBehindALineAndTotalsToTheStatement() {
        seed();
        ReportService.DrillDown rev = env.reports.drillDown(C, Ledger.IND_AS, "REV_OPS", APR, SEP);
        assertEquals("PERIOD", rev.basis());
        assertEquals(500_000, rev.total());
        assertEquals("410100", rev.rows().get(0).account());
        ReportService.DrillDown ppe = env.reports.drillDown(C, Ledger.IND_AS, "PPE", null, SEP);
        assertEquals("BALANCE", ppe.basis());
        assertEquals(360_000, ppe.total());
        assertEquals(2, ppe.rows().size(), "cost and accumulated depreciation");
        long onStatement = env.reports.balanceSheet(C, Ledger.IND_AS, SEP).assets().stream().flatMap(b -> b.lines().stream()).filter(l -> l.key().equals("PPE")).mapToLong(ReportService.BsLine::amount).sum();
        assertEquals(onStatement, ppe.total());
        assertThrows(LedgerException.class, () -> env.reports.drillDown(C, Ledger.IND_AS, "NOPE", APR, SEP));
    }

    private void postScoped(String date, String dr, String cr, long amt, EntryScope scope) {
        env.ledger.post(new Draft(C, LocalDate.parse(date), EntryType.ADJUSTING, scope, "adj " + scope, "", List.of(new Draft.DraftLine(dr, amt, null, ""), new Draft.DraftLine(cr, null, amt, "")), null), "u");
    }

    @Test void indAsAndUsGaapReconcileOverOnePostingSetAndTheExportCarriesTheCaSignOffBlock() {
        seed();
        postScoped("2026-09-15", "540100", "110900", 25_000, EntryScope.IND_AS);    // extra depreciation under Ind AS only
        postScoped("2026-09-16", "520100", "160200", 7_000, EntryScope.US_GAAP);    // a US GAAP only expense
        ReportService.LedgerReconciliation r = env.reports.ledgerReconciliation(C, APR, SEP);
        assertTrue(r.reconciled() && r.indAsBalanced() && r.usGaapBalanced() && r.agreesToTrialBalances(), "both ledgers balance and agree to their trial balances");
        ReportService.LedgerReconRow dep = r.rows().stream().filter(x -> x.code().equals("540100")).findFirst().orElseThrow();
        assertEquals(40_000, dep.common()); assertEquals(25_000, dep.indAsOnly()); assertEquals(0, dep.usGaapOnly()); assertEquals(65_000, dep.indAs()); assertEquals(40_000, dep.usGaap()); assertEquals(25_000, dep.difference());
        assertEquals(env.reports.incomeStatement(C, Ledger.IND_AS, APR, SEP).profit(), r.indAsProfit());
        assertEquals(-25_000 + 7_000, r.profitDifference(), "Ind AS profit is lower by the Ind AS only expense and higher by the US GAAP only expense");
        assertEquals(2, r.adjustments().size());
        String csv = env.reports.ledgerReconciliationCsv(r);
        assertTrue(csv.contains("RECONCILED") && csv.contains("Reviewed by chartered accountant") && csv.contains("not a statutory statement"), csv);
        assertTrue(csv.contains("540100,"), "an account row is in the export");
        assertThrows(LedgerException.class, () -> env.reports.ledgerReconciliation(C, SEP, APR));
    }
}
