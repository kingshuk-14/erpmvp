package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.FiEnv;
import com.alphaxine.alphavyne.fi.api.FiA1;
import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.fi.internal.service.AccrualEngine;
import com.alphaxine.alphavyne.fi.internal.service.CloseService;
import com.alphaxine.alphavyne.fi.internal.service.FiA1Validators;
import com.alphaxine.alphavyne.fi.internal.service.FiCloseHook;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.api.DocHook;
import com.alphaxine.alphavyne.platform.records.api.RefValidator;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/** FI-025 and FI-026: recurring entries, accruals and deferrals with interval, methods, object tags, a stand-alone run and a report by object. */
class A1AccrualTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    static final class F {
        final FiEnv fi = new FiEnv().company("1000", "INR", null, 2026);
        final ErpEnv.Parts parts = ErpEnv.inMemoryParts(fi);
        final AccrualEngine engine = new AccrualEngine(parts.records(), fi.ledger, fi.store, fi.reports, parts.config(), fi.clock);
        final CloseService close = new CloseService(parts.records(), fi.ledger, fi.store, fi.subledger, fi.revaluation, fi.reports, fi.clock, engine);
        final ErpEnv e = new ErpEnv(parts) {
            @Override protected void extendHooks(List<DocHook> hooks) { hooks.add(new FiCloseHook(close)); }
            @Override protected List<RefValidator> refValidators() { return new ArrayList<>(List.of(new FiA1Validators.AccrualTemplateValidator(fi.store))); }
        };

        void template(String code, Object... more) {
            Map<String, Object> f = m("name", "Template " + code, "kind", "ACCRUAL", "debitAccount", "550100", "creditAccount", "240100", "amount", 10_000L, "autoReverse", "NO");
            for (int i = 0; i + 1 < more.length; i += 2) f.put(String.valueOf(more[i]), more[i + 1]);
            e.refs.create("fi", FiDocTypes.ACCRUAL_TEMPLATE, new Change(code, true, f), e.user);
        }

        long balance(String account) { return fi.reports.trialBalance("1000", Ledger.IND_AS, null, null, false).rows().stream().filter(r -> r.code().equals(account)).mapToLong(r -> r.debit() - r.credit()).sum(); }

        Doc closeRun(String period) {
            Doc d = e.create("fi", FiDocTypes.CLOSERUN, m("companyCode", "1000", "period", period), null);
            e.engine.transition("fi", FiDocTypes.CLOSERUN, d.number(), "start", Map.of(), e.user);
            return e.engine.transition("fi", FiDocTypes.CLOSERUN, d.number(), "accruals", Map.of(), e.user);
        }
    }

    @Test void withTheEngineOffTheCloseBehavesAsBeforeAndWithItOnAMonthlyFixedTemplateGivesTheSameLedger() {
        F off = new F(), on = new F();
        for (F f : new F[] {off, on}) f.template("RENT", "autoReverse", "YES", "narration", "Rent accrual");
        on.parts.config().values.put(FiA1.CFG_ACCRUAL_ENGINE, true);
        off.closeRun("2026-10"); on.closeRun("2026-10");
        assertEquals(off.balance("550100"), on.balance("550100")); assertEquals(off.balance("240100"), on.balance("240100"));
        assertEquals(off.fi.store.entries("1000").stream().map(x -> x.type() + "|" + x.totalDebit() + "|" + x.date()).toList(), on.fi.store.entries("1000").stream().map(x -> x.type() + "|" + x.totalDebit() + "|" + x.date()).toList());
        assertEquals(0, off.parts.records().of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(AccrualEngine.POSTING)).size(), "the off path writes no posting record");
        assertEquals(1, on.parts.records().of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(AccrualEngine.POSTING)).size());
    }

    @Test void intervalsFirstAndLastPeriodAndTheMethodsDecideWhatIsDueAndTheAmount() {
        F f = new F();
        f.parts.config().values.put(FiA1.CFG_ACCRUAL_ENGINE, true);
        f.template("QTR", "interval", "QUARTERLY", "firstPeriod", "2026-04", "lastPeriod", "2027-03", "costObject", "CC-ADMIN");
        f.template("SPR", "method", "SPREAD", "totalAmount", 1_000_001L, "firstPeriod", "2026-04", "lastPeriod", "2026-06", "costObject", "PJ-7", "amount", null);
        f.e.refs.update("fi", FiDocTypes.ACCRUAL_TEMPLATE, "SPR", new Change("SPR", null, m("name", "Spread", "kind", "DEFERRAL", "debitAccount", "550100", "creditAccount", "240100", "autoReverse", "NO", "method", "SPREAD", "totalAmount", 1_000_001L, "firstPeriod", "2026-04", "lastPeriod", "2026-06", "costObject", "PJ-7")), f.e.user);
        f.template("PCT", "method", "PERCENT_OF_ACCOUNT", "basisAccount", "520100", "percentBp", 250L, "costObject", "CC-ADMIN");
        assertEquals(List.of("PCT", "QTR", "SPR"), f.engine.due("1000", YearMonth.parse("2026-04")).stream().map(AccrualEngine.Due::template).sorted().toList());
        assertEquals(List.of("PCT", "SPR"), f.engine.due("1000", YearMonth.parse("2026-05")).stream().map(AccrualEngine.Due::template).sorted().toList(), "the quarterly template skips May");
        assertEquals(List.of("PCT", "QTR"), f.engine.due("1000", YearMonth.parse("2026-07")).stream().map(AccrualEngine.Due::template).sorted().toList());
        // percent of the base account's movement: nothing in April, so it is skipped with the reason; 2.5% of 400,000 in May
        List<Map<String, Object>> april = f.engine.run("1000", YearMonth.parse("2026-04"), "ada", "RUN");
        assertEquals("SKIPPED", april.stream().filter(r -> "PCT".equals(r.get("template"))).findFirst().orElseThrow().get("status"));
        assertTrue(String.valueOf(april.stream().filter(r -> "PCT".equals(r.get("template"))).findFirst().orElseThrow().get("reason")).contains("no movement"));
        assertEquals(10_000L + 333_333L, f.balance("550100"), "the quarterly amount and the first third of the spread");
        f.fi.ledger.postFromModule(new Draft("1000", LocalDate.parse("2026-05-10"), EntryType.STANDARD, EntryScope.ALL, "Salaries", "S", List.of(new Draft.DraftLine("520100", 400_000L, null, ""), new Draft.DraftLine("160200", null, 400_000L, "")), null), "u");
        f.engine.run("1000", YearMonth.parse("2026-05"), "ada", "RUN");
        f.engine.run("1000", YearMonth.parse("2026-06"), "ada", "RUN");
        // the spread: 1,000,001 over three runs, the last carries the remainder
        long spread = f.engine.reportByObject("1000", null, null, "PJ-7").get("total") instanceof Long l ? l : -1;
        assertEquals(1_000_001L, spread);
        // a rerun of a period posts nothing again
        long before = f.balance("240100");
        assertTrue(f.engine.run("1000", YearMonth.parse("2026-05"), "ada", "RUN").stream().allMatch(r -> "ALREADY_POSTED".equals(r.get("status"))));
        assertEquals(before, f.balance("240100"));
        // report by object
        @SuppressWarnings("unchecked") List<Map<String, Object>> byObject = (List<Map<String, Object>>) f.engine.reportByObject("1000", YearMonth.parse("2026-04"), YearMonth.parse("2026-06"), null).get("byObject");
        assertEquals(20_000L, byObject.stream().filter(x -> "CC-ADMIN".equals(x.get("costObject"))).mapToLong(x -> Data.lng(x, "amount")).sum(), "the April quarter run plus 2.5% of the May salaries");
        assertTrue(byObject.stream().anyMatch(x -> "PJ-7".equals(x.get("costObject"))));
    }

    @Test void theTemplateValidatorRefusesWhatCannotPostAndTheCloseRefusesWhenNothingIsDue() {
        F f = new F();
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD1", "debitAccount", "999999"));
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD2", "creditAccount", "550100"));
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD3", "creditAccount", "220100"), "a reconciliation account is no accrual account");
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD4", "method", "PERCENT_OF_ACCOUNT"));
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD5", "method", "SPREAD", "totalAmount", 100L));
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD6", "firstPeriod", "2026-06", "lastPeriod", "2026-05"));
        assertThrows(PlatformException.Invalid.class, () -> f.template("BAD7", "amount", 0L));
        f.parts.config().values.put(FiA1.CFG_ACCRUAL_ENGINE, true);
        f.template("LATER", "firstPeriod", "2027-01");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.closeRun("2026-10")).getMessage().contains("No active accrual"));
        assertEquals(0L, f.balance("240100"));
    }
}
