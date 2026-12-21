package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiB1;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.ReversalService;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B1 reversal reason codes (FI-027) and mass reversal (FI-028) over the real ledger. */
class B1ReversalTest {
    static final class Fix {
        final B1Env e = B1Env.inMemory();
        final ReversalService rev = new ReversalService(e.fiEnv.ledger, e.fiEnv.store, e.p.config(), e.p.records(), e.p.clock());

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        String post(String date, String ref, long amt) {
            return e.fiEnv.ledger.post(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "entry " + ref, ref, List.of(new DraftLine("550100", amt, 0L, null), new DraftLine("310100", 0L, amt, null)), null), "clerk").number();
        }

        void reason(String code, Map<String, Object> m) { e.refs.create("fi", FiB1.REVERSAL_REASON, new Change(code, true, m), e.user); }
    }

    @Test void withTheSwitchesOffReversalIsTheOldOne() {
        Fix f = new Fix();
        String n = f.post("2026-11-10", "A", 100);
        assertTrue(f.rev.reverse("1000", n, null, null, "typo", "clerk").narration().contains("typo"));
        assertThrows(LedgerException.class, () -> f.rev.mass(new ReversalService.MassRequest("1000", List.of(n), null, null, null, null, null, "x", false), "clerk"));   // mass reversal is off
    }

    @Test void reasonCodesAreRequiredAndTheirDateRuleApplies() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_REVERSAL_REASONS, true);
        f.reason("ERR", Map.of("name", "Posted in error", "dateRule", "ORIGINAL"));
        f.reason("CUT", Map.of("name", "Cut-off", "dateRule", "TODAY"));
        String n = f.post("2026-11-10", "A", 100);
        assertTrue(assertThrows(LedgerException.class, () -> f.rev.reverse("1000", n, null, null, "typo", "clerk")).getMessage().contains("reason code is required"));
        assertTrue(assertThrows(LedgerException.class, () -> f.rev.reverse("1000", n, null, "NOPE", "typo", "clerk")).getMessage().contains("does not exist"));
        assertTrue(assertThrows(LedgerException.class, () -> f.rev.reverse("1000", n, LocalDate.parse("2026-11-12"), "ERR", "x", "clerk")).getMessage().contains("posting date of the original"));
        assertTrue(assertThrows(LedgerException.class, () -> f.rev.reverse("1000", n, LocalDate.parse("2026-11-12"), "CUT", "x", "clerk")).getMessage().contains("current date"));
        var r = f.rev.reverse("1000", n, LocalDate.parse("2026-11-10"), "ERR", "typo", "clerk");
        assertTrue(r.narration().contains("ERR Posted in error: typo"), r.narration());
    }

    @Test void massReversalReportsEveryEntryAndOneRefusalDoesNotStopTheRest() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_REVERSAL_MASS, true);
        String a = f.post("2026-11-10", "BATCH-1", 100), b = f.post("2026-11-11", "BATCH-1", 200), c = f.post("2026-11-12", "OTHER", 300);
        f.rev.reverse("1000", b, null, null, "earlier", "clerk");   // already reversed
        long before = f.e.fiEnv.store.entries("1000").size();
        var dry = f.rev.mass(new ReversalService.MassRequest("1000", null, null, null, "batch-1", null, null, "wrong batch", true), "clerk");
        assertEquals(1, dry.selected(), "the selection skips what is already reversed");
        assertEquals("WOULD_REVERSE", dry.rows().get(0).status());
        assertEquals(before, f.e.fiEnv.store.entries("1000").size(), "a dry run writes nothing");
        var res = f.rev.mass(new ReversalService.MassRequest("1000", List.of(a, b, c, "JV/26-27/999999"), null, null, null, null, null, "wrong batch", false), "clerk");
        assertEquals(4, res.selected());
        assertEquals(2, res.reversed());
        assertEquals(2, res.skipped());
        assertTrue(res.rows().get(1).message().contains("already reversed"));
        assertTrue(res.rows().get(3).message().contains("not found"));
        assertEquals(0L, f.e.ledgerNet.getAsLong(), "the ledger still balances");
        assertThrows(LedgerException.class, () -> f.rev.mass(new ReversalService.MassRequest("1000", null, null, null, null, null, null, "x", false), "clerk"));   // no selection at all
        f.cfg(FiB1.CFG_REVERSAL_MASS_MAX, 1L);
        assertTrue(assertThrows(LedgerException.class, () -> f.rev.mass(new ReversalService.MassRequest("1000", List.of(a, c), null, null, null, null, null, "x", false), "clerk")).getMessage().contains("at most 1"));
    }

    @Test void changeOfAPostedEntryKeepsTheLedgerAndLogsOldAndNew() {
        Fix f = new Fix();
        String n = f.post("2026-11-10", "INV-1", 100);
        var chain0 = f.e.ledgerChain.get();
        assertTrue(assertThrows(com.alphaxine.alphavyne.platform.common.PlatformException.Invalid.class, () -> f.e.create("fi", FiB1.ENTRY_CHANGE, ErpEnv.m("companyCode", "1000", "entryNumber", n, "field", "REFERENCE", "newValue", "INV-2", "reason", "typo"), null)).getMessage().contains("not switched on"));
        f.cfg(FiB1.CFG_ENTRY_CHANGE, true);
        var ec = f.e.create("fi", FiB1.ENTRY_CHANGE, ErpEnv.m("companyCode", "1000", "entryNumber", n, "field", "REFERENCE", "newValue", "INV-2", "reason", "typo"), null);
        assertEquals("INV-1", ec.data().get("oldValue"));
        assertThrows(com.alphaxine.alphavyne.platform.common.PlatformException.Forbidden.class, () -> f.e.act("fi", FiB1.ENTRY_CHANGE, ec.number(), "apply", f.e.user));
        assertEquals("INV-1", f.e.entryChange.effective("1000", n).get("reference"), "nothing changes before it is applied");
        f.e.act("fi", FiB1.ENTRY_CHANGE, ec.number(), "apply", f.e.approver);
        var eff = f.e.entryChange.effective("1000", n);
        assertEquals("INV-2", eff.get("reference"));
        assertEquals("INV-1", eff.get("originalReference"));
        assertEquals(1, ((List<?>) eff.get("changes")).size());
        assertEquals(chain0, f.e.ledgerChain.get(), "the hash chain is untouched");
        f.cfg(FiB1.CFG_ENTRY_CHANGE_FIELDS, List.of("NARRATION"));
        assertThrows(com.alphaxine.alphavyne.platform.common.PlatformException.Invalid.class, () -> f.e.create("fi", FiB1.ENTRY_CHANGE, ErpEnv.m("companyCode", "1000", "entryNumber", n, "field", "REFERENCE", "newValue", "INV-3", "reason", "x"), null));
        assertThrows(com.alphaxine.alphavyne.platform.common.PlatformException.Invalid.class, () -> f.e.create("fi", FiB1.ENTRY_CHANGE, ErpEnv.m("companyCode", "1000", "entryNumber", "JV/NOPE", "field", "NARRATION", "newValue", "x", "reason", "x"), null));
    }
}
