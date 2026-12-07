package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.domain.Account;
import com.alphaxine.alphavyne.fi.internal.domain.ChartOfAccounts;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.FiscalCalendar;
import com.alphaxine.alphavyne.fi.internal.domain.Frameworks;
import com.alphaxine.alphavyne.fi.internal.domain.Hashing;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.domain.NewAccount;
import com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus;
import com.alphaxine.alphavyne.fi.internal.service.DemoData;
import com.alphaxine.alphavyne.fi.internal.service.IntegrityResult;
import com.alphaxine.alphavyne.fi.internal.service.LedgerService;
import com.alphaxine.alphavyne.fi.internal.service.ReportService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class LedgerServiceTest {

    private static final String C = "1000";
    private final FiEnv env = new FiEnv().company(C, "INR", null, 2026);
    private final InMemoryLedgerStore store = env.store;
    private final LedgerService svc = env.ledger;
    private final ReportService reports = env.reports;

    private LedgerServiceTest init() { return this; }

    private LedgerServiceTest withDemo() {
        DemoData.entries(C, env.partner("CUSTOMER"), env.partner("VENDOR")).forEach(d -> svc.postFromModule(d, "demo"));
        return this;
    }

    /** Copy of an entry with some fields replaced (to simulate tampering). */
    private static JournalEntry rebuild(JournalEntry e, String narration, String reference, List<JournalLine> lines, String reversalOf, String hash) {
        return new JournalEntry(e.companyCode(), e.seq(), e.number(), e.date(), e.periodId(), e.fy(), e.type(), e.scope(), narration, reference,
                e.localCurrency(), e.groupCurrency(), lines, e.postedBy(), e.postedAt(), reversalOf, e.prevHash(), hash, e.hashVersion());
    }

    private static JournalLine amounts(JournalLine l, long debit, long credit) {
        return new JournalLine(l.account(), debit, credit, l.memo(), l.currency(), l.txnDebit(), l.txnCredit(), l.rate(), l.groupDebit(), l.groupCredit(), l.partner());
    }

    private static Draft.DraftLine dl(String acc, Long d, Long c) { return new Draft.DraftLine(acc, d, c, ""); }

    private static Draft draft(Draft.DraftLine... lines) {
        return new Draft(C, LocalDate.parse("2026-05-01"), EntryType.STANDARD, EntryScope.ALL, "Test", "", List.of(lines), null);
    }

    private static Draft balanced() { return draft(dl("160200", 1000L, 0L), dl("310100", 0L, 1000L)); }

    private void rejects(Draft d, String fragment) {
        LedgerException ex = assertThrows(LedgerException.class, () -> svc.post(d, "u"));
        assertTrue(ex.getMessage().toLowerCase().contains(fragment.toLowerCase()),
                "expected '" + fragment + "' in: " + ex.getMessage());
    }

    // ---- posting rules ------------------------------------------------------------------

    @Test void acceptsBalancedEntryAndNumbersIt() {
        init();
        JournalEntry e = svc.post(balanced(), "u");
        assertEquals("JV/26-27/000001", e.number());
        assertEquals(1L, e.seq());
        assertEquals("2026-05", e.periodId());
    }

    @Test void rejectsUnbalancedOneSidedZeroAndShortEntries() {
        init();
        rejects(draft(dl("160200", 1000L, 0L), dl("310100", 0L, 999L)), "out of balance");
        rejects(draft(dl("160200", 1000L, 1000L), dl("310100", 0L, 0L)), "both a debit and a credit");
        rejects(draft(dl("160200", 0L, 0L), dl("310100", null, null)), "zero");
        rejects(draft(dl("160200", 1000L, 0L)), "at least two");
    }

    @Test void rejectsNegativeAndOversizedAmounts() {
        init();
        rejects(draft(dl("160200", -5L, 0L), dl("310100", 0L, -5L)), "non-negative");
        rejects(draft(dl("160200", Long.MAX_VALUE, 0L), dl("310100", 0L, Long.MAX_VALUE)), "maximum");
    }

    @Test void rejectsGroupUnknownAndInactiveAccountsAndBlankNarration() {
        init();
        rejects(draft(dl("110000", 1000L, 0L), dl("310100", 0L, 1000L)), "group account");
        rejects(draft(dl("999999", 1000L, 0L), dl("310100", 0L, 1000L)), "does not exist");
        store.insertAccount(new Account("160300", "Old FD", com.alphaxine.alphavyne.fi.internal.domain.AccountType.ASSET,
                false, "160000", false, "OTHER_BANK", "G_OTHER_CA"));
        store.assignAccount(C, "160300");
        rejects(draft(dl("160300", 10L, 0L), dl("310100", 0L, 10L)), "inactive");
        Draft blank = new Draft(C, LocalDate.parse("2026-05-01"), EntryType.STANDARD, EntryScope.ALL, "  ", "",
                balanced().lines(), null);
        rejects(blank, "narration");
    }

    @Test void rejectsClosedMissingPeriodsAndExternalReversalType() {
        init();
        svc.setPeriodStatus(C, "2026-05", PeriodStatus.CLOSED, "u");
        rejects(balanced(), "closed");
        Draft far = new Draft(C, LocalDate.parse("2030-01-01"), EntryType.STANDARD, EntryScope.ALL, "x", "", balanced().lines(), null);
        rejects(far, "No fiscal period");
        Draft rev = new Draft(C, LocalDate.parse("2026-06-01"), EntryType.REVERSAL, EntryScope.ALL, "x", "", balanced().lines(), null);
        rejects(rev, "type is invalid");
        Draft nullDate = new Draft(C, null, EntryType.STANDARD, EntryScope.ALL, "x", "", balanced().lines(), null);
        rejects(nullDate, "date");
    }

    @Test void failedPostLeavesNoTrace() {
        init();
        try { svc.post(draft(dl("160200", 1L, 0L), dl("310100", 0L, 2L)), "u"); } catch (LedgerException ignored) { }
        assertEquals(0, store.entries(C).size());
        assertEquals("JV/26-27/000001", svc.post(balanced(), "u").number());
    }

    // ---- numbering, chain, tamper detection -----------------------------------------------

    @Test void numbersPerTypeAndFiscalYearAndChainsHashes() {
        init();
        svc.post(balanced(), "u");
        svc.post(balanced(), "u");
        Draft adj = new Draft(C, LocalDate.parse("2026-05-01"), EntryType.ADJUSTING, EntryScope.ALL, "Test", "", balanced().lines(), null);
        svc.post(adj, "u");
        List<String> numbers = store.entries(C).stream().map(JournalEntry::number).toList();
        assertEquals(List.of("JV/26-27/000001", "JV/26-27/000002", "AJ/26-27/000001"), numbers);
        assertEquals(store.entries(C).get(0).hash(), store.entries(C).get(1).prevHash());
        assertEquals("GENESIS", store.entries(C).get(0).prevHash());
        assertTrue(svc.verifyChain(C).ok());
    }

    @Test void hashIsSha256AndSensitiveToEveryField() {
        withDemo();
        JournalEntry e = store.entries(C).get(3);
        assertEquals(64, e.hash().length());
        assertEquals(e.hash(), Hashing.hashOf(e));
        JournalEntry changed = rebuild(e, e.narration() + "!", e.reference(), e.lines(), e.reversalOf(), e.hash());
        assertNotEquals(e.hash(), Hashing.hashOf(changed));
    }

    @Test void hashEncodingHasNoDelimiterAmbiguity() {
        withDemo();
        JournalEntry e = store.entries(C).get(0);
        JournalEntry a = rebuild(e, "ab", "c", e.lines(), null, "");
        JournalEntry b = rebuild(e, "a", "bc", e.lines(), null, "");
        assertNotEquals(Hashing.hashOf(a), Hashing.hashOf(b));
    }

    @Test void detectsTamperingEvenWhenStillBalanced() {
        withDemo();
        JournalEntry e = store.entries(C).get(3);
        List<JournalLine> lines = new ArrayList<>(e.lines());
        JournalLine first = lines.get(0);
        JournalLine second = lines.get(1);
        lines.set(0, amounts(first, first.debit() + 1, first.credit()));
        lines.set(1, amounts(second, second.debit(), second.credit() + 1));
        store.tamper(C, 3, rebuild(e, e.narration(), e.reference(), lines, e.reversalOf(), e.hash()));
        IntegrityResult r = svc.verifyChain(C);
        assertFalse(r.ok());
        assertEquals(e.number(), r.brokenAt());
    }

    @Test void detectsUnbalancedTamperingAndEmptyLedgerIsValid() {
        assertTrue(svc.verifyChain(C).ok());
        withDemo();
        JournalEntry e = store.entries(C).get(0);
        List<JournalLine> lines = new ArrayList<>(e.lines());
        lines.set(0, amounts(lines.get(0), lines.get(0).debit() + 5, 0));
        store.tamper(C, 0, rebuild(e, e.narration(), e.reference(), lines, null, e.hash()));
        assertFalse(svc.verifyChain(C).ok());
    }

    // ---- reversal -------------------------------------------------------------------------

    @Test void reversalNetsToZeroAndCannotBeRepeated() {
        withDemo();
        String target = store.entries(C).get(3).number();
        JournalEntry rev = svc.reverse(C, target, null, "wrong customer", "u");
        assertEquals(EntryType.REVERSAL, rev.type());
        assertTrue(rev.number().startsWith("RV/"));
        assertEquals(target, rev.reversalOf());
        assertTrue(reports.trialBalance(C, Ledger.IND_AS, null, null, false).balanced());
        long net = reports.generalLedger(C, Ledger.IND_AS, "150100", null, null).rows().stream()
                .filter(r -> r.number().equals(target) || r.number().equals(rev.number()))
                .mapToLong(r -> r.debit() - r.credit()).sum();
        assertEquals(0L, net);
        assertTrue(assertThrows(LedgerException.class, () -> svc.reverse(C, target, null, "again", "u"))
                .getMessage().contains("already reversed"));
        assertTrue(assertThrows(LedgerException.class, () -> svc.reverse(C, rev.number(), null, "x", "u"))
                .getMessage().contains("cannot itself be reversed"));
        assertTrue(svc.verifyChain(C).ok());
    }

    @Test void reversalNeedsReasonAndExistingEntryAndOpenPeriod() {
        withDemo();
        String first = store.entries(C).get(0).number();
        assertTrue(assertThrows(LedgerException.class, () -> svc.reverse(C, first, null, " ", "u")).getMessage().contains("reason"));
        assertTrue(assertThrows(LedgerException.class, () -> svc.reverse(C, "JV/99-00/000001", null, "x", "u")).getMessage().contains("not found"));
        svc.setPeriodStatus(C, "2026-04", PeriodStatus.CLOSED, "u");
        assertTrue(assertThrows(LedgerException.class, () -> svc.reverse(C, first, null, "x", "u")).getMessage().contains("closed"));
        assertEquals("RV/26-27/000001", svc.reverse(C, first, LocalDate.parse("2026-05-02"), "x", "u").number());
    }

    // ---- dual framework reporting --------------------------------------------------------------

    @Test void trialBalancesBalanceInBothLedgers() {
        withDemo();
        for (Ledger l : Ledger.values()) {
            ReportService.TrialBalance tb = reports.trialBalance(C, l, null, null, false);
            assertTrue(tb.balanced());
            assertTrue(tb.totalDebit() > 0);
        }
    }

    @Test void balanceSheetBalancesInBothFrameworksAtEveryMonthEnd() {
        withDemo();
        for (Ledger l : Ledger.values()) {
            for (String asOf : List.of("2026-04-30", "2026-06-30", "2026-09-30", "2026-11-30", "2027-03-31")) {
                ReportService.BalanceSheet bs = reports.balanceSheet(C, l, LocalDate.parse(asOf));
                assertEquals(0L, bs.difference(), l + " " + asOf);
            }
        }
    }

    @Test void indAsProfitExceedsUsGaapProfitByCapitalisedDevelopmentCost() {
        withDemo();
        LocalDate from = LocalDate.parse("2026-04-01");
        LocalDate to = LocalDate.parse("2027-03-31");
        long ind = reports.incomeStatement(C, Ledger.IND_AS, from, to).profit();
        long gaap = reports.incomeStatement(C, Ledger.US_GAAP, from, to).profit();
        assertEquals(50_000_000L, ind - gaap);
        // sales 15,00,000 − purchases 4,00,000 − salaries 3,00,000 − depreciation 1,25,000 − R&D 5,00,000
        assertEquals(17_500_000L, gaap);
    }

    @Test void capitalisedDevelopmentCostAppearsOnlyUnderIndAs() {
        withDemo();
        LocalDate asOf = LocalDate.parse("2027-03-31");
        long ind = reports.balanceSheet(C, Ledger.IND_AS, asOf).assets().stream().flatMap(b -> b.lines().stream())
                .filter(l -> l.key().equals("INTANG_UD")).findFirst().orElseThrow().amount();
        long gaap = reports.balanceSheet(C, Ledger.US_GAAP, asOf).assets().stream().flatMap(b -> b.lines().stream())
                .filter(l -> l.key().equals("G_INTANG")).findFirst().orElseThrow().amount();
        assertEquals(50_000_000L, ind);
        assertEquals(0L, gaap);
    }

    @Test void generalLedgerRunningBalanceReconcilesToTrialBalance() {
        withDemo();
        ReportService.GeneralLedger gl = reports.generalLedger(C, Ledger.IND_AS, "160200", null, null);
        ReportService.TrialBalanceRow row = reports.trialBalance(C, Ledger.IND_AS, null, null, false).rows().stream()
                .filter(r -> r.code().equals("160200")).findFirst().orElseThrow();
        assertEquals(row.debit() - row.credit(), gl.closing());
        // opening balance for a later start date equals the sum of prior postings
        ReportService.GeneralLedger later = reports.generalLedger(C, Ledger.IND_AS, "160200", LocalDate.parse("2026-08-01"), null);
        assertEquals(gl.closing(), later.closing());
        assertTrue(later.opening() != 0);
    }

    @Test void incomeStatementRowsCarryCalculations() {
        withDemo();
        ReportService.IncomeStatement is = reports.incomeStatement(C, Ledger.IND_AS, LocalDate.parse("2026-04-01"), LocalDate.parse("2027-03-31"));
        assertEquals(150_000_000L, is.values().get("REV_OPS").longValue());
        assertEquals(is.profit(), is.values().get("PROFIT").longValue());
        assertTrue(is.rows().stream().anyMatch(r -> r.t().equals("c") && r.id().equals("PBT") && r.total()));
    }

    // ---- chart of accounts / master data ------------------------------------------------------------

    @Test void everyPostableAccountMapsToValidTypeCompatibleLinesInBothFrameworks() {
        for (Account a : ChartOfAccounts.defaults()) {
            if (a.group()) continue;
            for (Ledger l : Ledger.values()) {
                String key = a.lineFor(l);
                assertTrue(Frameworks.hasLine(l, key), a.code() + " " + l + " " + key);
                assertTrue(Frameworks.keyMatchesType(l, key, a.type()), a.code() + " " + l + " " + key + " vs " + a.type());
            }
        }
    }

    @Test void everyFrameworkLineIsReachableByAtLeastOneAccount() {
        for (Ledger l : Ledger.values()) {
            Set<String> used = ChartOfAccounts.defaults().stream().filter(a -> !a.group())
                    .map(a -> a.lineFor(l)).collect(Collectors.toSet());
            Frameworks.Definition fw = Frameworks.of(l);
            List<String> keys = new ArrayList<>();
            fw.assets().forEach(b -> b.lines().forEach(x -> keys.add(x.key())));
            fw.equityLiab().forEach(b -> b.lines().forEach(x -> keys.add(x.key())));
            fw.incomeStatement().stream().filter(r -> r.t().equals("l")).forEach(r -> keys.add(r.key()));
            keys.removeAll(used);
            assertTrue(keys.isEmpty(), l + " has lines no account maps to: " + keys);
        }
    }

    @Test void addAccountValidatesMappingTypeUniquenessAndCode() {
        init();
        Account ok = svc.addAccount(new NewAccount("110500", "Vehicles", "PPE", "G_PPE"), C, "u");
        assertEquals("PPE", ok.indAsLine());
        assertTrue(store.accounts().stream().anyMatch(a -> a.code().equals("110500")));
        assertTrue(assertThrows(LedgerException.class, () -> svc.addAccount(new NewAccount("110100", "dup", "PPE", "G_PPE"), C, "u")).getMessage().contains("exists"));
        assertTrue(assertThrows(LedgerException.class, () -> svc.addAccount(new NewAccount("110501", "x", "REV_OPS", "G_PPE"), C, "u")).getMessage().contains("does not fit"));
        assertTrue(assertThrows(LedgerException.class, () -> svc.addAccount(new NewAccount("12345", "x", null, null), C, "u")).getMessage().contains("6 digits"));
        assertTrue(assertThrows(LedgerException.class, () -> svc.addAccount(new NewAccount("110502", "x", null, "G_PPE"), C, "u")).getMessage().contains("Select a Ind AS"));
    }

    @Test void fiscalYearsAndPeriods() {
        init();
        assertEquals(12, store.periods(C).size());
        assertEquals("2026-04", store.periods(C).get(0).id());
        assertEquals("2027-03", store.periods(C).get(11).id());
        svc.addFiscalYear(C, 2027, "u");
        assertEquals(24, store.periods(C).size());
        assertTrue(assertThrows(LedgerException.class, () -> svc.addFiscalYear(C, 2027, "u")).getMessage().contains("already exists"));
        assertTrue(assertThrows(LedgerException.class, () -> svc.setPeriodStatus(C, "1999-01", PeriodStatus.CLOSED, "u")).getMessage().contains("does not exist"));
        assertEquals(2026, FiscalCalendar.fiscalYearOf(LocalDate.parse("2027-03-31")) );
        assertEquals(2027, FiscalCalendar.fiscalYearOf(LocalDate.parse("2027-04-01")));
        assertEquals("26-27", FiscalCalendar.fyShort(2026));
        assertEquals("99-00", FiscalCalendar.fyShort(2099));
    }

    @Test void bootstrapIsIdempotent() {
        FiEnv fresh = new FiEnv();           // the constructor already bootstrapped once
        int n = fresh.store.accounts().size();
        assertFalse(fresh.ledger.bootstrapIfEmpty());
        assertEquals(n, fresh.store.accounts().size());
        assertTrue(n > 50, "accounts: " + n);
    }

    @Test void postedAtIsTruncatedToMicrosecondsSoItSurvivesPostgres() {
        init();
        Instant at = svc.post(balanced(), "u").postedAt();
        assertEquals(Instant.parse("2026-11-19T09:30:00.123456Z"), at);
    }
}
