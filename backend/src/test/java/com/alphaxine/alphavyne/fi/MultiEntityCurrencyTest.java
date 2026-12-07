package com.alphaxine.alphavyne.fi;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.JournalLine;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.CompanyService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** FI-001 / FI-002: several company codes, per-company numbering, chain and chart; transaction, local and group currency. */
class MultiEntityCurrencyTest {
    private final FiEnv env = new FiEnv().company("1000", "INR", null, 2026).company("2000", "USD", "EUR", 2026).rate("USD", "EUR", "2026-04-01", "0.92");

    private static Draft d(String company, String date, List<Draft.DraftLine> lines) {
        return new Draft(company, LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "t", "", lines, null);
    }
    private static Draft.DraftLine l(String acc, Long dr, Long cr) { return new Draft.DraftLine(acc, dr, cr, ""); }
    private static Draft.DraftLine lc(String acc, Long dr, Long cr, String ccy) { return new Draft.DraftLine(acc, dr, cr, "", ccy, null, null); }

    // ---- multi-entity ------------------------------------------------------------------------------------------

    @Test void everyCompanyHasItsOwnNumberRangeSequenceAndHashChain() {
        JournalEntry a1 = env.ledger.post(d("1000", "2026-05-01", List.of(l("160200", 100L, null), l("310100", null, 100L))), "u");
        JournalEntry b1 = env.ledger.post(d("2000", "2026-05-01", List.of(l("160200", 100L, null), l("310100", null, 100L))), "u");
        JournalEntry a2 = env.ledger.post(d("1000", "2026-05-02", List.of(l("160200", 100L, null), l("310100", null, 100L))), "u");
        assertEquals("JV/26-27/000001", a1.number());
        assertEquals("JV/26-27/000001", b1.number());
        assertEquals("JV/26-27/000002", a2.number());
        assertEquals(List.of(1L, 2L), List.of(a1.seq(), a2.seq()));
        assertEquals(1L, b1.seq());
        assertEquals("GENESIS", b1.prevHash());                      // company 2000 starts its own chain
        assertEquals(a1.hash(), a2.prevHash());
        assertTrue(env.ledger.verifyChain("1000").ok());
        assertTrue(env.ledger.verifyChain("2000").ok());
        assertEquals(1, env.reports.trialBalance("2000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals("160200")).count());
        assertEquals(200, env.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).totalDebit());
        assertEquals(100, env.reports.trialBalance("2000", Ledger.IND_AS, null, null, false).totalDebit());
    }

    @Test void tamperingInOneCompanyDoesNotBreakAnother() {
        env.ledger.post(d("1000", "2026-05-01", List.of(l("160200", 100L, null), l("310100", null, 100L))), "u");
        env.ledger.post(d("2000", "2026-05-01", List.of(l("160200", 100L, null), l("310100", null, 100L))), "u");
        JournalEntry e = env.store.entries("2000").get(0);
        env.store.tamper("2000", 0, new JournalEntry(e.companyCode(), e.seq(), e.number(), e.date(), e.periodId(), e.fy(), e.type(), e.scope(), "changed",
                e.reference(), e.localCurrency(), e.groupCurrency(), e.lines(), e.postedBy(), e.postedAt(), null, e.prevHash(), e.hash(), e.hashVersion()));
        assertTrue(env.ledger.verifyChain("1000").ok());
        assertFalse(env.ledger.verifyChain("2000").ok());
    }

    @Test void chartOfAccountsIsAssignedPerCompanyAndPeriodsAreIndependent() {
        FiEnv e = new FiEnv().company("1000", "INR", null, 2026);
        e.org.companies.put("3000", "INR");
        e.companies.enable(new CompanyService.EnableRequest("3000", null, 4, 2026, "1000", null), "u");
        e.ledger.addAccount(new com.alphaxine.alphavyne.fi.internal.domain.NewAccount("110500", "Vehicles", "PPE", "G_PPE"), "1000", "u");
        assertTrue(e.store.assignedAccounts("1000").contains("110500"));
        assertFalse(e.store.assignedAccounts("3000").contains("110500"));
        LedgerException ex = assertThrows(LedgerException.class, () -> e.ledger.post(d("3000", "2026-05-01", List.of(l("110500", 5L, null), l("310100", null, 5L))), "u"));
        assertTrue(ex.getMessage().contains("not assigned"), ex.getMessage());
        e.ledger.assignAccounts("3000", List.of("110500"), "u");
        e.ledger.post(d("3000", "2026-05-01", List.of(l("110500", 5L, null), l("310100", null, 5L))), "u");
        e.ledger.setPeriodStatus("1000", "2026-05", com.alphaxine.alphavyne.fi.internal.domain.PeriodStatus.CLOSED, "u");
        e.ledger.post(d("3000", "2026-05-02", List.of(l("160200", 5L, null), l("310100", null, 5L))), "u");   // company 3000's May is still open
        assertThrows(LedgerException.class, () -> e.ledger.post(d("1000", "2026-05-02", List.of(l("160200", 5L, null), l("310100", null, 5L))), "u"));
    }

    @Test void companySetupRejectsUnknownCodesDuplicatesAndBadSettings() {
        FiEnv e = new FiEnv();
        e.org.companies.put("1000", "INR");
        assertTrue(assertThrows(LedgerException.class, () -> e.companies.enable(new CompanyService.EnableRequest("9", null, null, 2026, null, null), "u")).getMessage().contains("does not exist"));
        e.companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "u");
        assertTrue(assertThrows(LedgerException.class, () -> e.companies.enable(new CompanyService.EnableRequest("1000", null, null, 2026, null, null), "u")).getMessage().contains("already set up"));
        e.org.companies.put("2000", "INR");
        String m = assertThrows(LedgerException.class, () -> e.companies.enable(new CompanyService.EnableRequest("2000", "XXX", 13, 1800, null, "110100"), "u")).getMessage();
        assertTrue(m.contains("Group currency"), m);
        assertTrue(m.contains("1-12"), m);
        assertTrue(m.contains("first fiscal year"), m);
        assertTrue(m.contains("Retained-earnings"), m);
    }

    @Test void draftsMustNameAnExistingCompany() {
        assertTrue(assertThrows(LedgerException.class, () -> env.ledger.post(d("7777", "2026-05-01", List.of(l("160200", 1L, null), l("310100", null, 1L))), "u")).getMessage().contains("not set up"));
        assertTrue(assertThrows(LedgerException.class, () -> env.ledger.post(d(null, "2026-05-01", List.of(l("160200", 1L, null), l("310100", null, 1L))), "u")).getMessage().toLowerCase().contains("company"));
    }

    // ---- currencies --------------------------------------------------------------------------------------------

    @Test void foreignLinesAreConvertedToLocalAndGroupCurrencyAtStoredRates() {
        env.rate("USD", "INR", "2026-04-01", "83.25").rate("INR", "EUR", "2026-04-01", "0.011");
        JournalEntry e = env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 100_00L, null, "USD"), lc("310100", null, 100_00L, "USD"))), "u");
        JournalLine dr = e.lines().get(0);
        assertEquals("USD", dr.currency());
        assertEquals(100_00, dr.txnDebit());
        assertEquals(8_325_00, dr.debit());
        assertEquals(new BigDecimal("83.2500000000"), dr.rate());
        assertEquals(e.totalDebit(), e.totalCredit());
        assertEquals(e.totalGroupDebit(), e.totalGroupCredit());
        assertEquals("INR", e.localCurrency());
        assertEquals("INR", e.groupCurrency());                      // company 1000: group currency defaults to local
        assertEquals(2, e.hashVersion());
        assertTrue(env.ledger.verifyChain("1000").ok());
    }

    @Test void groupCurrencyAmountsAreConvertedFromLocalAndTotalsBalance() {
        JournalEntry e = env.ledger.post(d("2000", "2026-05-01", List.of(l("160200", 1_000_00L, null), l("310100", null, 1_000_00L))), "u");
        assertEquals("USD", e.localCurrency());
        assertEquals("EUR", e.groupCurrency());
        assertEquals(920_00, e.lines().get(0).groupDebit());
        assertEquals(920_00, e.lines().get(1).groupCredit());
        // reports can be run in group currency
        assertEquals(920_00, env.reports.trialBalance("2000", Ledger.IND_AS, null, null, true).totalDebit());
        assertEquals(1_000_00, env.reports.trialBalance("2000", Ledger.IND_AS, null, null, false).totalDebit());
    }

    @Test void missingRateIsAnErrorNeverAGuess() {
        LedgerException ex = assertThrows(LedgerException.class, () -> env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 5L, null, "USD"), lc("310100", null, 5L, "USD"))), "u"));
        assertTrue(ex.getMessage().contains("No exchange rate USD to INR"), ex.getMessage());
        assertEquals(0, env.store.entries("1000").size());
        // a rate valid only from a later date does not apply to an earlier posting date
        env.rate("USD", "INR", "2026-09-01", "80");
        assertThrows(LedgerException.class, () -> env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 5L, null, "USD"), lc("310100", null, 5L, "USD"))), "u"));
        env.ledger.post(d("1000", "2026-09-01", List.of(lc("160200", 5L, null, "USD"), lc("310100", null, 5L, "USD"))), "u");
    }

    @Test void theRateInForceOnThePostingDateIsUsed() {
        env.rate("USD", "INR", "2026-04-01", "80").rate("USD", "INR", "2026-06-01", "90");
        assertEquals(80_00, env.ledger.post(d("1000", "2026-05-31", List.of(lc("160200", 1_00L, null, "USD"), lc("310100", null, 1_00L, "USD"))), "u").lines().get(0).debit());
        assertEquals(90_00, env.ledger.post(d("1000", "2026-06-01", List.of(lc("160200", 1_00L, null, "USD"), lc("310100", null, 1_00L, "USD"))), "u").lines().get(0).debit());
    }

    @Test void inverseRatesAreDerivedWhenOnlyTheOppositeDirectionIsMaintained() {
        env.rate("INR", "USD", "2026-04-01", "0.0125");               // 1 INR = 0.0125 USD  => 1 USD = 80 INR
        JournalEntry e = env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 10_00L, null, "USD"), lc("310100", null, 10_00L, "USD"))), "u");
        assertEquals(800_00, e.lines().get(0).debit());
    }

    @Test void roundingIsHalfUpPerLineAndAResidualOfOneMinorUnitIsAbsorbedByTheLargestLine() {
        env.rate("USD", "INR", "2026-04-01", "83.333333");
        // 0.01 USD -> 0.83333333 INR -> 0.83 => 83 paise... use minor units: 1 cent -> 0.83333 INR = 83 paise
        JournalEntry e = env.ledger.post(d("1000", "2026-05-01", List.of(
                lc("160200", 1L, null, "USD"), lc("160200", 1L, null, "USD"), lc("160200", 1L, null, "USD"), lc("310100", null, 3L, "USD"))), "u");
        assertEquals(e.totalDebit(), e.totalCredit());
        assertEquals(250, e.totalDebit());      // 3 x round(83.33) = 249, the credit rounds to 250: the missing unit goes to a debit line
        assertTrue(e.lines().stream().limit(3).allMatch(x -> x.debit() == 83 || x.debit() == 84));
        assertEquals(1, e.lines().stream().limit(3).filter(x -> x.debit() == 84).count());
        // an entry that is out of balance by more than rounding is refused
        env.rate("EUR", "INR", "2026-04-01", "90");
        LedgerException ex = assertThrows(LedgerException.class, () -> env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 100L, null, "USD"), lc("310100", null, 100L, "EUR"))), "u"));
        assertTrue(ex.getMessage().toLowerCase().contains("balance"), ex.getMessage());
    }

    @Test void unbalancedInTransactionCurrencyIsRefusedEvenIfLocalValuesWouldBalance() {
        env.rate("USD", "INR", "2026-04-01", "80");
        LedgerException ex = assertThrows(LedgerException.class, () -> env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 100L, null, "USD"), lc("310100", null, 99L, "USD"))), "u"));
        assertTrue(ex.getMessage().toLowerCase().contains("balance"), ex.getMessage());
    }

    @Test void explicitRateOverridesTheTableAndIsStoredOnTheLine() {
        env.rate("USD", "INR", "2026-04-01", "80");
        Draft.DraftLine a = new Draft.DraftLine("160200", 100L, null, "", "USD", new BigDecimal("82.5"), null);
        Draft.DraftLine b = new Draft.DraftLine("310100", null, 100L, "", "USD", new BigDecimal("82.5"), null);
        JournalEntry e = env.ledger.post(d("1000", "2026-05-01", List.of(a, b)), "u");
        assertEquals(8250, e.lines().get(0).debit());
        assertEquals(new BigDecimal("82.5000000000"), e.lines().get(0).rate());
    }

    @Test void unknownCurrenciesAndNonsenseRatesAreRejected() {
        assertTrue(assertThrows(LedgerException.class, () -> env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 1L, null, "ZZZ"), lc("310100", null, 1L, "ZZZ"))), "u")).getMessage().contains("ZZZ"));
        Draft.DraftLine a = new Draft.DraftLine("160200", 100L, null, "", "USD", new BigDecimal("-1"), null);
        Draft.DraftLine b = new Draft.DraftLine("310100", null, 100L, "", "USD", new BigDecimal("-1"), null);
        assertThrows(LedgerException.class, () -> env.ledger.post(d("1000", "2026-05-01", List.of(a, b)), "u"));
    }

    @Test void reversalCopiesTheOriginalConversionExactly() {
        env.rate("USD", "INR", "2026-04-01", "83.25");
        JournalEntry e = env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 33_33L, null, "USD"), lc("310100", null, 33_33L, "USD"))), "u");
        env.rate("USD", "INR", "2026-05-15", "90");
        JournalEntry r = env.ledger.reverse("1000", e.number(), LocalDate.parse("2026-05-20"), "undo", "u");
        assertEquals(e.lines().get(0).debit(), r.lines().get(0).credit());
        assertEquals(e.lines().get(0).rate(), r.lines().get(0).rate());          // not re-priced at today's rate
        assertEquals(0, env.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().mapToLong(x -> x.debit() - x.credit()).sum());
        assertEquals(e.lines().get(0).groupDebit(), r.lines().get(0).groupCredit());
        assertTrue(env.ledger.verifyChain("1000").ok());
    }

    @Test void hashesCoverCurrencyAndRateFields() {
        env.rate("USD", "INR", "2026-04-01", "83.25");
        JournalEntry e = env.ledger.post(d("1000", "2026-05-01", List.of(lc("160200", 100L, null, "USD"), lc("310100", null, 100L, "USD"))), "u");
        JournalLine f = e.lines().get(0);
        JournalLine changed = new JournalLine(f.account(), f.debit(), f.credit(), f.memo(), f.currency(), f.txnDebit(), f.txnCredit(), new BigDecimal("83.2600000000"),
                f.groupDebit(), f.groupCredit(), f.partner());
        List<JournalLine> lines = new java.util.ArrayList<>(e.lines());
        lines.set(0, changed);
        env.store.tamper("1000", 0, new JournalEntry(e.companyCode(), e.seq(), e.number(), e.date(), e.periodId(), e.fy(), e.type(), e.scope(), e.narration(), e.reference(),
                e.localCurrency(), e.groupCurrency(), lines, e.postedBy(), e.postedAt(), null, e.prevHash(), e.hash(), e.hashVersion()));
        assertFalse(env.ledger.verifyChain("1000").ok());
    }

    @Test void legacyVersion1EntriesStillVerify() {
        // A Phase-0 entry (hash version 1) as it would sit in an upgraded database.
        JournalEntry base = env.ledger.post(d("1000", "2026-05-01", List.of(l("160200", 100L, null), l("310100", null, 100L))), "u");
        env.store.tamper("1000", 0, base);   // no-op, keeps the API in use
        JournalEntry v1 = new JournalEntry("1000", 1, base.number(), base.date(), base.periodId(), base.fy(), base.type(), base.scope(), base.narration(),
                base.reference(), "INR", "INR", base.lines(), base.postedBy(), base.postedAt(), null, "GENESIS", "", 1);
        String h = com.alphaxine.alphavyne.fi.internal.domain.Hashing.hashOf(v1);
        env.store.tamper("1000", 0, new JournalEntry("1000", 1, base.number(), base.date(), base.periodId(), base.fy(), base.type(), base.scope(), base.narration(),
                base.reference(), "INR", "INR", base.lines(), base.postedBy(), base.postedAt(), null, "GENESIS", h, 1));
        assertTrue(env.ledger.verifyChain("1000").ok());
        assertFalse(h.equals(base.hash()));
    }
}
