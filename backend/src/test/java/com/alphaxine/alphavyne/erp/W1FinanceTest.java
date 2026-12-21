package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.api.FiW1;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 1 Finance over the real services (in-memory stores): FI-095 clearing of bank statement lines against G/L items. */
class W1FinanceTest {
    static final class F {
        final W1Env e = W1Env.inMemory();

        F() { e.p.config().values.put("fi.bank.match_days", 3L); }

        String journal(String date, String narration, long bankMinor) {   // bankMinor < 0: money out of the bank account
            long a = Math.abs(bankMinor);
            Draft.DraftLine bank = bankMinor < 0 ? new Draft.DraftLine("160200", null, a, "") : new Draft.DraftLine("160200", a, null, ""), other = bankMinor < 0 ? new Draft.DraftLine("550100", a, null, "") : new Draft.DraftLine("550100", null, a, "");
            return e.fiEnv.ledger.post(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, narration, "", List.of(bank, other), null), "u").number();
        }

        Doc statement(String date, long opening, long closing, String text) {
            return e.create("fi", FiDocTypes.BANKSTMT, m("companyCode", "1000", "bankAccount", "160200", "statementDate", date, "currency", "INR", "openingBalance", opening, "closingBalance", closing, "statementText", text), null);
        }

        Doc act(Doc s, String action, Map<String, Object> params) { return e.engine.transition("fi", FiDocTypes.BANKSTMT, s.number(), action, params, e.user); }

        @SuppressWarnings("unchecked") Map<String, Object> line(Doc s, int n) { return ((List<Map<String, Object>>) s.data().get("stmtLines")).get(n - 1); }
    }

    @Test void statementLinesClearAgainstGlItemsOnlyWhenSwitchedOnAndNothingIsPosted() {
        F f = new F();
        String charge = f.journal("2026-12-19", "Bank charges December", -11_800L);
        Doc s = f.act(f.statement("2026-12-20", 100_000L, 88_200L, "2026-12-19,CHG-1,Bank charges,-118.00"), "import", Map.of());
        // off (default): the line stays open, exactly as before
        Doc off = f.act(s, "automatch", Map.of());
        assertEquals("OPEN", f.line(off, 1).get("status"));
        assertTrue(f.e.bankW1.glOutstanding("1000", "160200").isEmpty(), "the item list is empty while the switch is off");
        long head = f.e.ledgerBalance.applyAsLong("550100");
        f.e.p.config().values.put(FiW1.CFG_BANK_GL_ITEMS, true);
        assertEquals(1, f.e.bankW1.glOutstanding("1000", "160200").size());
        Doc on = f.act(off, "automatch", Map.of());
        assertEquals("MATCHED", f.line(on, 1).get("status"));
        assertEquals("GL_REFERENCE", f.line(on, 1).get("rule"), "the word charges is in both texts");
        assertTrue(String.valueOf(f.line(on, 1).get("item")).startsWith("GL:" + charge + "#"));
        assertEquals(head, f.e.ledgerBalance.applyAsLong("550100"), "matching posts nothing");
        assertTrue(f.e.bankW1.glOutstanding("1000", "160200").isEmpty(), "a matched item is no longer outstanding");
        assertEquals("RECONCILED", f.act(on, "reconcile", Map.of()).status());
    }

    @Test void twoPostingsOfTheSameAmountAreAmbiguousAndALumpSumClearsAgainstSeveralItems() {
        F f = new F();
        f.e.p.config().values.put(FiW1.CFG_BANK_GL_ITEMS, true);
        String a = f.journal("2026-12-10", "Salary advance A", -50_000L), b = f.journal("2026-12-10", "Salary advance B", -50_000L);
        Doc s = f.act(f.statement("2026-12-11", 500_000L, 400_000L, "2026-12-10,BATCH,Payroll batch,-1000.00"), "import", Map.of());
        // no single posting is the line; a group the text does not name is never guessed
        Doc auto = f.act(s, "automatch", Map.of());
        assertEquals("OPEN", f.line(auto, 1).get("status"));
        // by hand: both items clear the line; a wrong sum is refused
        PlatformException bad = assertThrows(PlatformException.Invalid.class, () -> f.act(auto, "clear", Map.of("line", 1L, "items", "GL:" + a + "#1")));
        assertTrue(bad.getMessage().contains("add up"), bad.getMessage());
        Doc cleared = f.act(auto, "clear", Map.of("line", 1L, "items", "GL:" + a + "#1,GL:" + b + "#1"));
        assertEquals("MATCHED", f.line(cleared, 1).get("status")); assertEquals("MANUAL_GROUP", f.line(cleared, 1).get("rule"));
        assertTrue(f.e.bankW1.glOutstanding("1000", "160200").isEmpty());
        // a second statement cannot reuse an item that is cleared
        Doc s2 = f.act(f.statement("2026-12-12", 400_000L, 350_000L, "2026-12-10,X,Again,-500.00"), "import", Map.of());
        assertThrows(PlatformException.Conflict.class, () -> f.act(s2, "match", Map.of("line", 1L, "item", "GL:" + a + "#1")));
        Doc undone = f.act(cleared, "unmatch", Map.of("line", 1L));
        assertEquals(2, f.e.bankW1.glOutstanding("1000", "160200").size(), "undoing frees every cleared item");
    }

    @Test void aGroupTheLineTextNamesIsMatchedAutomaticallyAndAnOpenReceiptIsNotCountedTwice() {
        F f = new F();
        f.e.p.config().values.put(FiW1.CFG_BANK_GL_ITEMS, true);
        String a = f.journal("2026-12-10", "Advance one", -30_000L), b = f.journal("2026-12-10", "Advance two", -20_000L), c = f.journal("2026-12-10", "Other", -20_000L);
        Doc s = f.act(f.statement("2026-12-11", 500_000L, 450_000L, "2026-12-10,PAY," + a + " " + b + ",-500.00"), "import", Map.of());
        Doc auto = f.act(s, "automatch", Map.of());
        assertEquals("MATCHED", f.line(auto, 1).get("status")); assertEquals("GL_GROUP", f.line(auto, 1).get("rule"));
        assertEquals(1, f.e.bankW1.glOutstanding("1000", "160200").size(), "the unrelated posting stays outstanding");
        assertEquals(List.of("GL:" + a + "#1", "GL:" + b + "#1"), f.line(auto, 1).get("items"));
    }

    @SuppressWarnings("unchecked")
    @Test void aCopyOrMirrorOfAPostedJournalIsAnUnpostedDraftOnlyWhenSwitchedOn() {
        F f = new F();
        String n = f.journal("2026-11-10", "Rent November", -50_000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.journalCopy.draft("1000", n, LocalDate.parse("2026-12-10"), false)).getMessage().contains("switched off"));
        f.e.p.config().values.put(FiW1.CFG_JOURNAL_COPY, true);
        String head = f.e.ledgerHead.get();
        Map<String, Object> copy = f.e.journalCopy.draft("1000", n, LocalDate.parse("2026-12-10"), false);
        assertEquals("COPY", copy.get("mode"));
        assertEquals("Copy of " + n + ": Rent November", copy.get("narration"));
        List<Map<String, Object>> lines = (List<Map<String, Object>>) copy.get("lines");
        assertEquals(2, lines.size());
        assertEquals(50_000L, lines.stream().filter(l -> "550100".equals(l.get("account"))).findFirst().orElseThrow().get("debit"));
        Map<String, Object> mirror = f.e.journalCopy.draft("1000", n, LocalDate.parse("2026-12-10"), true);
        assertEquals(50_000L, ((List<Map<String, Object>>) mirror.get("lines")).stream().filter(l -> "550100".equals(l.get("account"))).findFirst().orElseThrow().get("credit"));
        assertEquals(head, f.e.ledgerHead.get(), "a draft posts nothing");
        assertThrows(PlatformException.NotFound.class, () -> f.e.journalCopy.draft("1000", "JV-NOPE", LocalDate.parse("2026-12-10"), false));
        assertThrows(PlatformException.Invalid.class, () -> f.e.journalCopy.draft("1000", n, null, false));
    }

    @SuppressWarnings("unchecked")
    @Test void cashApplicationRulesCanBeChosenAndAToleranceRuleOnlyProposes() {
        F f = new F();
        String c = f.e.fiEnv.partner("CUSTOMER");
        f.e.fiEnv.posting.post(new com.alphaxine.alphavyne.fi.api.PostingRequest(com.alphaxine.alphavyne.fi.api.BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-11-05"), "INR", "sd", "SD_BILLING", "B-9", c, null, null, Map.of(),
                List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("GROSS", 100_000L), new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("NET", 100_000L)), List.of(), "sd"));
        List<Map<String, Object>> base = f.e.cash.suggest("1000", c, 99_500L, "");
        assertTrue(base.stream().noneMatch(x -> "WITHIN_TOLERANCE".equals(x.get("rule"))), "off by default: only the rules of today");
        f.e.p.config().values.put(FiW1.CFG_CASH_TOLERANCE, 1_000L);
        List<Map<String, Object>> tol = f.e.cash.suggest("1000", c, 99_500L, "");
        Map<String, Object> t = tol.stream().filter(x -> "WITHIN_TOLERANCE".equals(x.get("rule"))).findFirst().orElseThrow();
        assertEquals("medium", t.get("confidence"));
        assertEquals(500L, t.get("difference"));
        assertTrue(f.e.cash.suggest("1000", c, 90_000L, "").stream().noneMatch(x -> "WITHIN_TOLERANCE".equals(x.get("rule"))), "a difference above the tolerance is not proposed");
        f.e.p.config().values.put(FiW1.CFG_CASH_RULES, List.of("OLDEST_FIRST"));
        assertTrue(f.e.cash.suggest("1000", c, 99_500L, "").stream().allMatch(x -> "OLDEST_FIRST".equals(x.get("rule"))), "only the chosen rule proposes");
        assertTrue(f.e.cash.suggest("1000", c, 100_000L, "").stream().noneMatch(x -> "EXACT_AMOUNT".equals(x.get("rule"))));
    }

    @Test void theComparativeTrialBalanceShowsTheBalanceBesideTheSameDateOfTheYearBefore() {
        F f = new F();
        f.journal("2026-11-10", "Rent November", -50_000L);
        String csv = new String(f.e.scheduledReports.render("TB_PRIOR_YEAR", "1000", java.time.YearMonth.parse("2026-11")).content());
        assertTrue(csv.startsWith("company,account,name,type,balance 2026-11-30,balance 2025-11-30,change\n"), csv);
        assertTrue(csv.contains("1000,550100,"), csv);
        assertTrue(csv.lines().anyMatch(l -> l.startsWith("1000,550100,") && l.endsWith(",50000,0,50000")), csv);
    }

    @SuppressWarnings("unchecked")
    @Test void theVarianceToolRanksTheLargestDifferencesAndStatesOnlyFacts() {
        F f = new F();
        f.journal("2026-05-10", "Consulting", -70_000L);
        f.e.refs.create("fi", com.alphaxine.alphavyne.fi.api.FiB2.GL_BUDGET, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("1000-2026-550100", true, m("companyCode", "1000", "year", 2026L, "account", "550100", "m1", 20_000L, "m2", 20_000L, "m3", 20_000L, "m4", 20_000L, "m5", 20_000L, "m6", 20_000L)), f.e.user);
        var tool = new com.alphaxine.alphavyne.fi.internal.config.FiVarianceAiTool(f.e.fiB2, f.e.fiEnv.companies);
        assertEquals("fi.glbudgetreport.read", tool.requiredPermission());
        Map<String, Object> off = (Map<String, Object>) tool.execute(Map.of("companyCode", "1000", "year", 2026), f.e.user);
        assertEquals(false, off.get("available"), "budgets are switched off");
        f.e.p.config().values.put(com.alphaxine.alphavyne.fi.api.FiB2.CFG_BUDGET, true);
        Map<String, Object> on = (Map<String, Object>) tool.execute(Map.of("companyCode", "1000", "year", 2026, "top", 3), f.e.user);
        Map<String, Object> first = ((List<Map<String, Object>>) on.get("accounts")).get(0);
        assertEquals("550100", first.get("account"));
        assertEquals(70_000L - 120_000L, ((Number) first.get("variance")).longValue());
        assertTrue(String.valueOf(first.get("statement")).contains("below the budget"), String.valueOf(first.get("statement")));
        assertThrows(PlatformException.Invalid.class, () -> tool.execute(Map.of("companyCode", "1000"), f.e.user));
    }

    @SuppressWarnings("unchecked")
    @Test void anAccountBlockedForPostingRefusesPostingsOnlyWhileTheSwitchIsOnAndTheAccountGroupReportListsOutliers() {
        F f = new F();
        f.e.fiEnv.controls.delegate = new com.alphaxine.alphavyne.fi.internal.service.PostingControlService(f.e.p.config(), f.e.p.records());
        f.e.refs.create("fi", FiW1.ACCOUNT_CONTROL, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("AC1", true, m("account", "550100", "status", "BLOCKED_FOR_POSTING", "reason", "closed cost account")), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", FiW1.ACCOUNT_CONTROL, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("AC2", true, m("account", "999999", "status", "BLOCKED_FOR_POSTING", "reason", "x")), f.e.user));
        f.journal("2026-11-10", "Before the switch", -1_000L);   // switch off: the record is only data
        f.e.p.config().values.put(FiW1.CFG_ACCOUNT_CONTROL, true);
        RuntimeException x = assertThrows(com.alphaxine.alphavyne.fi.internal.domain.LedgerException.class, () -> f.journal("2026-11-11", "After the switch", -1_000L));
        assertTrue(x.getMessage().contains("550100") && x.getMessage().contains("blocked for posting") && x.getMessage().contains("closed cost account"), x.getMessage());
        // groups
        assertEquals(true, f.e.accountGroups.check().get("ok"));
        f.e.refs.create("fi", FiW1.ACCOUNT_GROUP, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("G-EXP", true, m("name", "Expenses", "numberFrom", "500000", "numberTo", "599999", "accountType", "EXPENSE")), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", FiW1.ACCOUNT_GROUP, new com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change("G-BAD", true, m("name", "Bad", "numberFrom", "9", "numberTo", "1")), f.e.user));
        Map<String, Object> rep = f.e.accountGroups.check();
        assertEquals(false, rep.get("ok"));
        List<Map<String, Object>> fs = (List<Map<String, Object>>) rep.get("findings");
        assertTrue(fs.stream().anyMatch(a -> "NO_GROUP".equals(a.get("finding")) && "160200".equals(a.get("account"))), "the bank account is in no group: " + fs);
        assertTrue(fs.stream().noneMatch(a -> "550100".equals(a.get("account"))), "the expense account is in its group with the right type");
    }
}
