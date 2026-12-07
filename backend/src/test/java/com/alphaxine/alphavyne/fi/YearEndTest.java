package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.service.DemoData;
import com.alphaxine.alphavyne.fi.internal.store.LedgerStore;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** FI-004: year-end close (P&L to retained earnings, carry-forward) per company code. */
class YearEndTest {
    private static final String C = "1000";
    private final FiEnv env = new FiEnv().company(C, "INR", null, 2026);

    private void post(String date, EntryScope scope, String dr, String cr, long amt) {
        env.ledger.post(new Draft(C, LocalDate.parse(date), EntryType.STANDARD, scope, "t", "",
                List.of(new Draft.DraftLine(dr, amt, null, ""), new Draft.DraftLine(cr, null, amt, "")), null), "u");
    }

    private long net(String account, Ledger l) {
        return env.reports.trialBalance(C, l, null, null, false).rows().stream().filter(r -> r.code().equals(account)).mapToLong(r -> r.debit() - r.credit()).sum();
    }

    private void seedYear() {
        post("2026-04-10", EntryScope.ALL, "160200", "320100", 1_000_000);     // capital
        post("2026-06-10", EntryScope.ALL, "160200", "410100", 300_000);       // revenue
        post("2026-09-10", EntryScope.ALL, "520100", "160200", 120_000);       // salaries
        post("2027-01-10", EntryScope.ALL, "540100", "110900", 20_000);        // depreciation
    }

    @Test void closesProfitAndLossIntoRetainedEarningsInBothLedgers() {
        seedYear();
        var pre = env.yearEnd.preview(C, 2026);
        assertTrue(pre.blockers().isEmpty(), String.valueOf(pre.blockers()));
        assertEquals(1, pre.plans().size());
        assertEquals(160_000, pre.plans().get(0).profit());
        var res = env.yearEnd.close(C, 2026, "fin");
        assertEquals(1, res.closingEntries().size());
        assertTrue(res.closingEntries().get(0).startsWith("YE/"), res.closingEntries().get(0));
        for (Ledger l : Ledger.values()) {
            assertEquals(0, net("410100", l));
            assertEquals(0, net("520100", l));
            assertEquals(0, net("540100", l));
            assertEquals(-160_000, net("320200", l), "profit credited to retained earnings in " + l);
        }
        assertTrue(env.ledger.verifyChain(C).ok());
        assertTrue(env.reports.trialBalance(C, Ledger.IND_AS, null, null, false).balanced());
    }

    @Test void closingEntriesAreDatedTheLastDayAndTheYearsPeriodsAreClosedForGood() {
        seedYear();
        var res = env.yearEnd.close(C, 2026, "fin");
        var e = env.store.findEntry(C, res.closingEntries().get(0)).orElseThrow();
        assertEquals(LocalDate.parse("2027-03-31"), e.date());
        assertEquals(EntryType.CLOSING, e.type());
        assertTrue(env.store.periods(C).stream().allMatch(p -> p.status() == PeriodStatus.CLOSED));
        assertTrue(assertThrows(LedgerException.class, () -> env.ledger.setPeriodStatus(C, "2026-05", PeriodStatus.OPEN, "u")).getMessage().contains("closed for good"));
        assertThrows(LedgerException.class, () -> env.ledger.post(new Draft(C, LocalDate.parse("2026-05-01"), EntryType.STANDARD, EntryScope.ALL, "late", "",
                List.of(new Draft.DraftLine("160200", 1L, null, ""), new Draft.DraftLine("310100", null, 1L, "")), null), "u"));
        // closing entries cannot be reversed
        assertTrue(assertThrows(LedgerException.class, () -> env.ledger.reverse(C, e.number(), null, "undo", "u")).getMessage().contains("closing entry cannot be reversed"));
        // closing twice is refused
        assertTrue(assertThrows(LedgerException.class, () -> env.yearEnd.close(C, 2026, "fin")).getMessage().contains("already closed"));
    }

    @Test void incomeStatementOfTheClosedYearStillShowsTheYearButTheBalanceSheetShowsRetainedEarnings() {
        seedYear();
        long before = env.reports.incomeStatement(C, Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")).profit();
        env.yearEnd.close(C, 2026, "fin");
        long after = env.reports.incomeStatement(C, Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31")).profit();
        assertEquals(160_000, before);
        assertEquals(before, after, "closing entries are excluded from the income statement");
        var bs = env.reports.balanceSheet(C, Ledger.IND_AS, LocalDate.parse("2027-03-31"));
        assertEquals(0, bs.difference());
        assertEquals(bs.totalAssets(), bs.totalEquityLiab());
    }

    @Test void carryForwardKeepsBalanceSheetAccountsOnlyAndBalances() {
        seedYear();
        env.yearEnd.close(C, 2026, "fin");
        for (Ledger l : Ledger.values()) {
            List<LedgerStore.CarryRow> rows = env.yearEnd.carryForward(C, 2026, l);
            assertFalse(rows.isEmpty());
            assertEquals(rows.stream().mapToLong(LedgerStore.CarryRow::debit).sum(), rows.stream().mapToLong(LedgerStore.CarryRow::credit).sum(), "carry-forward balances in " + l);
            assertTrue(rows.stream().noneMatch(r -> r.account().startsWith("4") || r.account().startsWith("5")));
            assertTrue(rows.stream().anyMatch(r -> r.account().equals("320200") && r.credit() == 160_000));
        }
        assertEquals(1, env.yearEnd.closes(C).size());
    }

    @Test void frameworkSpecificEntriesCloseSeparatelyPerLedger() {
        post("2026-06-10", EntryScope.ALL, "160200", "410100", 300_000);
        post("2026-07-10", EntryScope.IND_AS, "140100", "420100", 50_000);       // only in Ind AS
        post("2026-07-11", EntryScope.US_GAAP, "520100", "160200", 10_000);       // only in US GAAP
        var pre = env.yearEnd.preview(C, 2026);
        assertEquals(3, pre.plans().size());
        var res = env.yearEnd.close(C, 2026, "fin");
        assertEquals(3, res.closingEntries().size());
        assertEquals(0, net("420100", Ledger.IND_AS));
        assertEquals(0, net("520100", Ledger.US_GAAP));
        assertEquals(-350_000, net("320200", Ledger.IND_AS));
        assertEquals(-290_000, net("320200", Ledger.US_GAAP));
        assertTrue(env.ledger.verifyChain(C).ok());
    }

    @Test void aLossIsDebitedToRetainedEarnings() {
        post("2026-09-10", EntryScope.ALL, "520100", "160200", 40_000);
        var res = env.yearEnd.close(C, 2026, "fin");
        assertEquals(-40_000, res.plans().get(0).profit());
        assertEquals(40_000, net("320200", Ledger.IND_AS));
    }

    @Test void blockersAreExplainedBeforeAnythingIsPosted() {
        seedYear();
        env.ledger.setPeriodStatus(C, "2027-03", PeriodStatus.CLOSED, "u");
        var pre = env.yearEnd.preview(C, 2026);
        assertTrue(pre.blockers().stream().anyMatch(b -> b.contains("last period 2027-03 must be open")), String.valueOf(pre.blockers()));
        assertTrue(assertThrows(LedgerException.class, () -> env.yearEnd.close(C, 2026, "fin")).getMessage().contains("must be open"));
        assertTrue(env.yearEnd.preview(C, 2031).blockers().get(0).contains("does not exist"));
        // the next year cannot be closed before the previous one
        env.ledger.setPeriodStatus(C, "2027-03", PeriodStatus.OPEN, "u");
        env.ledger.addFiscalYear(C, 2027, "u");
        assertTrue(env.yearEnd.preview(C, 2027).blockers().stream().anyMatch(b -> b.contains("Close fiscal year 26-27 first")));
        assertEquals(0, env.store.entries(C).stream().filter(x -> x.type() == EntryType.CLOSING).count());
    }

    @Test void secondYearOpensWithCarriedForwardResultAndClosesToo() {
        seedYear();
        env.yearEnd.close(C, 2026, "fin");
        env.ledger.addFiscalYear(C, 2027, "u");
        post("2027-05-10", EntryScope.ALL, "160200", "410100", 77_000);
        var res = env.yearEnd.close(C, 2027, "fin");
        assertEquals(77_000, res.plans().get(0).profit());
        assertEquals(-237_000, net("320200", Ledger.IND_AS));
        assertEquals(2, env.yearEnd.closes(C).size());
        assertTrue(env.ledger.verifyChain(C).ok());
        // opening balance of a P&L-free account in year 2 is the carried balance
        assertEquals(net("160200", Ledger.IND_AS), 1_000_000 + 300_000 - 120_000 + 77_000);
    }

    @Test void aCompanyWithoutProfitAndLossActivityClosesWithoutEntries() {
        post("2026-04-10", EntryScope.ALL, "160200", "320100", 1_000);
        var res = env.yearEnd.close(C, 2026, "fin");
        assertTrue(res.closingEntries().isEmpty());
        assertEquals(1, env.yearEnd.closes(C).size());
    }

    @Test void retainedEarningsSettingMustBeAPostableAssignedEquityAccount() {
        assertTrue(assertThrows(LedgerException.class, () -> env.companies.setRetainedEarnings(C, "160200", "u")).getMessage().contains("equity"));
        assertTrue(assertThrows(LedgerException.class, () -> env.companies.setRetainedEarnings(C, "999999", "u")).getMessage().contains("equity"));
        env.companies.setRetainedEarnings(C, "320100", "u");
        assertEquals("320100", env.store.company(C).orElseThrow().retainedEarningsAccount());
        env.yearEnd.close(C, 2026, "fin");
        assertTrue(assertThrows(LedgerException.class, () -> env.companies.setRetainedEarnings(C, "320200", "u")).getMessage().contains("already closed"));
    }

    @Test void demoJournalClosesAndStillBalances() {
        DemoData.entries(C, env.partner("CUSTOMER"), env.partner("VENDOR")).forEach(d -> env.ledger.postFromModule(d, "demo"));
        var res = env.yearEnd.close(C, 2026, "fin");
        assertFalse(res.closingEntries().isEmpty());
        for (Ledger l : Ledger.values()) {
            assertTrue(env.reports.trialBalance(C, l, null, null, false).balanced());
            assertEquals(0, env.reports.balanceSheet(C, l, LocalDate.parse("2027-03-31")).difference());
        }
        assertTrue(env.ledger.verifyChain(C).ok());
        assertTrue(env.subledger.reconciliation(C).stream().allMatch(r -> r.difference() == 0));
    }
}
