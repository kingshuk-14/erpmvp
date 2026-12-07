package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.CloseService;
import com.alphaxine.alphavyne.fi.internal.service.FiCloseHook;
import com.alphaxine.alphavyne.fi.internal.service.FiJournalHook;
import com.alphaxine.alphavyne.fi.internal.service.JournalRequestService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-007: period-end close checklist with automatic checks, accrual and deferral journals with auto-reversal, sign-off, closing the period and analytics. */
class PeriodCloseTest {
    private final FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
    private final ErpEnv.Parts parts = ErpEnv.inMemoryParts(fi);
    private final CloseService close = new CloseService(parts.records(), fi.ledger, fi.store, fi.subledger, fi.revaluation, fi.reports, fi.clock);
    private final ErpEnv e = new ErpEnv(parts) {
        @Override protected void extendHooks(List<DocHook> hooks) {
            hooks.add(new FiCloseHook(close));
            hooks.add(new FiJournalHook(new JournalRequestService(fi.ledger, parts.config(), fi.org)));
        }
    };

    private Doc run(String period) { return e.create("fi", FiDocTypes.CLOSERUN, ErpEnv.m("companyCode", "1000", "period", period), null); }

    private Doc act(Doc d, String action, Map<String, Object> params) { return e.engine.transition("fi", FiDocTypes.CLOSERUN, d.number(), action, params, e.user); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> tasks(Doc d) { return (List<Map<String, Object>>) d.data().get("tasks"); }

    private long balance(String account) {
        return fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(account)).mapToLong(r -> r.debit() - r.credit()).sum();
    }

    @Test void defaultChecklistRunsChecksNeedsTheManualSignOffAndThenClosesThePeriod() {
        Doc d = act(run("2026-10"), "start", Map.of());
        assertEquals(4, tasks(d).size());
        assertEquals("IN_PROGRESS", d.status());
        d = act(d, "checks", Map.of());
        assertEquals(3, tasks(d).stream().filter(t -> "DONE".equals(t.get("status"))).count());
        final Doc open = d;
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> act(open, "close", Map.of())).getMessage().contains("Review accruals"));
        d = act(d, "signoff", Map.of("task", 4));
        d = act(d, "close", Map.of());
        assertEquals("CLOSED", d.status());
        assertTrue(d.data().containsKey("durationMinutes"));
        // the period is closed in the ledger: posting into it is refused
        assertThrows(LedgerException.class, () -> fi.ledger.post(new Draft("1000", LocalDate.parse("2026-10-15"), EntryType.STANDARD, EntryScope.ALL, "late", "",
                List.of(new Draft.DraftLine("550100", 1L, null, ""), new Draft.DraftLine("160200", null, 1L, "")), null), "u"));
        CloseService.Analytics a = close.analytics("1000");
        assertEquals(1, a.closedRuns());
        assertEquals(4, a.tasks().size());
    }

    @Test void aFailingCheckBlocksTheCloseUntilItIsFixedAndOnlyOneChecklistExistsPerPeriod() {
        Doc park = e.create("fi", FiDocTypes.PARKJV, ErpEnv.m("companyCode", "1000", "postingDate", "2026-10-20", "narration", "Waiting", "linesText", "550100,100,,x\n240100,,100,x"), null);
        Doc d = act(act(run("2026-10"), "start", Map.of()), "checks", Map.of());
        assertEquals("FAILED", tasks(d).stream().filter(t -> "NO_PARKED_JOURNALS".equals(t.get("check"))).findFirst().orElseThrow().get("status"));
        assertThrows(PlatformException.Conflict.class, () -> run("2026-10"), "one checklist per company and period");
        e.engine.transition("fi", FiDocTypes.PARKJV, park.number(), "cancel", Map.of(), e.user);
        d = act(d, "checks", Map.of());
        assertTrue(tasks(d).stream().filter(t -> "AUTO".equals(t.get("kind"))).allMatch(t -> "DONE".equals(t.get("status"))));
    }

    @Test void accrualsPostOnPeriodEndAndReverseOnTheFirstDayOfTheNextPeriodOnce() {
        e.refs.create("fi", FiDocTypes.ACCRUAL_TEMPLATE, new ReferenceService.Change("RENT", true, Map.of("name", "Rent accrual (demo)", "kind", "ACCRUAL", "debitAccount", "550100", "creditAccount", "240100", "amount", 5000L, "autoReverse", "YES")), e.user);
        e.refs.create("fi", FiDocTypes.ACCRUAL_TEMPLATE, new ReferenceService.Change("SUB", true, Map.of("name", "Subscription deferral (demo)", "kind", "RECURRING", "debitAccount", "550200", "creditAccount", "240100", "amount", 700L, "autoReverse", "NO")), e.user);
        Doc d = act(run("2026-10"), "start", Map.of());
        d = act(d, "accruals", Map.of());
        List<?> done = (List<?>) d.data().get("accruals");
        assertEquals(2, done.size());
        assertEquals(0, balance("550100"), "the rent accrual was reversed on 2026-11-01");
        assertEquals(700, balance("550200"), "the recurring journal stays");
        Map<?, ?> rent = done.stream().map(x -> (Map<?, ?>) x).filter(x -> "RENT".equals(x.get("template"))).findFirst().orElseThrow();
        assertTrue(String.valueOf(rent.get("reversal")).startsWith("RV/"), String.valueOf(rent));
        final Doc posted = d;
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> act(posted, "accruals", Map.of())).getMessage().contains("already posted"));
    }

    @Test void aSkippedTaskNeedsAReasonAndAnOwnedTaskBelongsToItsOwner() {
        e.refs.create("fi", FiDocTypes.CLOSE_TASK, new ReferenceService.Change("T1", true, Map.of("name", "Controller reviews P&L", "kind", "MANUAL", "sequence", 1L, "owner", "someone.else")), e.user);
        Doc d = act(run("2026-10"), "start", Map.of());
        assertEquals(1, tasks(d).size());
        final Doc started = d;
        assertEquals("approver", e.approver.username());
        assertThrows(PlatformException.Invalid.class, () -> act(started, "signoff", Map.of("task", 1, "result", "SKIPPED")), "skip needs a note");
        d = act(d, "signoff", Map.of("task", 1, "result", "SKIPPED", "note", "Not needed this month (test)"));   // the test user holds the override permission
        assertEquals("SKIPPED", tasks(d).get(0).get("status"));
        assertEquals("CLOSED", act(d, "close", Map.of()).status());
        assertEquals(1, Data.lng(Map.of("n", close.analytics("1000").tasks().get(0).skipped()), "n"));
    }
}
