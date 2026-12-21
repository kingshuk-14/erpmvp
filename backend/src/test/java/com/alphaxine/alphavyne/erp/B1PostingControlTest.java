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
import com.alphaxine.alphavyne.fi.internal.service.PostingControlService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B1 posting controls over the real ledger (in-memory stores): FI-005 posting window per account type, FI-014 reconciliation accounts, FI-145 limits, FI-006 field status. All off by default. */
class B1PostingControlTest {
    static final class Fix {
        final B1Env e = B1Env.inMemory();

        Fix() { e.fiEnv.controls.delegate = new PostingControlService(e.p.config(), e.p.records()); }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> m) { e.refs.create("fi", kind, new Change(code, true, m), e.user); }

        String head() { return e.ledgerHead.get(); }

        Draft draft(String date, String ref, DraftLine... l) { return new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "test entry", ref, List.of(l), null); }

        void post(String date, String ref, DraftLine... l) { e.fiEnv.ledger.post(draft(date, ref, l), "clerk"); }

        String reject(String date, String ref, DraftLine... l) { return assertThrows(LedgerException.class, () -> e.fiEnv.ledger.post(draft(date, ref, l), "clerk")).getMessage(); }
    }

    static DraftLine dr(String a, long x) { return new DraftLine(a, x, 0L, null); }
    static DraftLine cr(String a, long x) { return new DraftLine(a, 0L, x, null); }

    @Test void everythingOffPostsLikeBefore() {
        Fix f = new Fix();
        // rules exist but no switch is on: nothing is read
        f.ref(FiB1.RECON_ACCOUNT, "110400", Map.of("reconType", "ASSET"));
        f.ref(FiB1.POSTING_LIMIT, "LIM-1", Map.of("maxAmount", 100L));
        f.post("2026-11-19", "", dr("110400", 5000), cr("310100", 5000));
        assertEquals(1, f.e.fiEnv.store.entries("1000").size());
    }

    @Test void postingWindowPerAccountTypeAppliesOnTopOfThePeriod() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_PERIOD_RULES, true);
        f.ref(FiB1.POSTING_PERIOD_RULE, "ASSET", Map.of("openFrom", "2026-11-01", "openTo", "2026-11-30"));
        f.post("2026-11-19", "", dr("110400", 100), cr("310100", 100));
        String head = f.head();
        assertTrue(f.reject("2026-10-15", "", dr("110400", 100), cr("310100", 100)).contains("outside the open posting window of account type ASSET"));
        f.post("2026-10-15", "", dr("550100", 100), cr("310100", 100));   // expenses have no rule: the fiscal period alone decides
        assertTrue(!head.equals(f.head()), "the allowed entry was posted");
        assertThrows(PlatformException.class, () -> f.ref(FiB1.POSTING_PERIOD_RULE, "NOPE", Map.of("openFrom", "2026-11-01")));
        assertThrows(PlatformException.class, () -> f.ref(FiB1.POSTING_PERIOD_RULE, "LIABILITY", Map.of("openFrom", "2026-12-01", "openTo", "2026-11-01")));
    }

    @Test void manualJournalCannotPostToReconciliationAccountsButModulesCan() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_RECON_BLOCK, true);
        f.ref(FiB1.RECON_ACCOUNT, "110400", Map.of("reconType", "ASSET"));
        assertTrue(f.reject("2026-11-19", "", dr("110400", 100), cr("310100", 100)).contains("reconciliation account (ASSET)"));
        f.e.fiEnv.ledger.postFromModule(f.draft("2026-11-19", "", dr("110400", 100), cr("310100", 100)), "asset-module");
        assertThrows(PlatformException.class, () -> f.ref(FiB1.RECON_ACCOUNT, "999999", Map.of("reconType", "ASSET")));
    }

    @Test void limitsCapManualEntriesPerUserAndDefaultAndAllMustHold() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_LIMITS, true);
        f.ref(FiB1.POSTING_LIMIT, "LIM-CLERK", Map.of("user", "clerk", "accountFrom", "550000", "accountTo", "559999", "maxAmount", 10_000L));
        f.post("2026-11-19", "", dr("550100", 10_000), cr("310100", 10_000));   // at the limit
        assertTrue(f.reject("2026-11-19", "", dr("550100", 10_001), cr("310100", 10_001)).contains("Posting limit LIM-CLERK for clerk"));
        f.post("2026-11-19", "", dr("110400", 50_000), cr("310100", 50_000));   // outside the range
        f.e.fiEnv.ledger.post(f.draft("2026-11-19", "", dr("550100", 20_000), cr("310100", 20_000)), "controller");   // another user: no limit names them
        f.cfg(FiB1.CFG_LIMIT_DEFAULT, 5_000L);
        assertTrue(assertThrows(LedgerException.class, () -> f.e.fiEnv.ledger.post(f.draft("2026-11-19", "", dr("550100", 20_000), cr("310100", 20_000)), "controller")).getMessage().contains("default manual posting limit"));
        f.e.fiEnv.ledger.postFromModule(f.draft("2026-11-19", "", dr("550100", 90_000), cr("310100", 90_000)), "module");   // module postings are not manual
        assertThrows(PlatformException.class, () -> f.ref(FiB1.POSTING_LIMIT, "LIM-BAD", Map.of("maxAmount", 0L)));
    }

    @Test void fieldStatusRequiresAndForbidsFieldsPerAccount() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_FIELD_STATUS, true);
        f.ref(FiB1.FIELD_STATUS, "550100", Map.of("memo", "REQUIRED", "reference", "REQUIRED"));
        f.ref(FiB1.FIELD_STATUS, "310100", Map.of("memo", "FORBIDDEN"));
        String msg = f.reject("2026-11-19", "", dr("550100", 100), cr("310100", 100));
        assertTrue(msg.contains("a memo is required on account 550100") && msg.contains("A reference is required"), msg);
        assertTrue(f.reject("2026-11-19", "R1", new DraftLine("550100", 100L, 0L, "rent"), new DraftLine("310100", 0L, 100L, "oops")).contains("a memo is not allowed on account 310100"));
        f.post("2026-11-19", "R1", new DraftLine("550100", 100L, 0L, "rent"), cr("310100", 100));
    }

    @Test void overviewListsTheControlsInForce() {
        Fix f = new Fix();
        f.cfg(FiB1.CFG_LIMITS, true);
        f.ref(FiB1.POSTING_LIMIT, "LIM-1", Map.of("maxAmount", 1000L));
        Map<String, Object> o = new PostingControlService(f.e.p.config(), f.e.p.records()).overview("1000");
        assertEquals(true, o.get("limitsEnabled"));
        assertEquals(false, o.get("periodRulesEnabled"));
        assertEquals(1, ((List<?>) o.get(FiB1.POSTING_LIMIT)).size());
    }
}
