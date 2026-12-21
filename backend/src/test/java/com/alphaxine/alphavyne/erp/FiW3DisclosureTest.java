package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Report;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-134 statement of changes in equity, FI-165/166 registers and extracts, FI-147 archive manifest. Account choices are the test's own. */
class FiW3DisclosureTest {
    static void post(FiW3Env e, String date, DraftLine... l) { e.fiEnv.ledger.post(new Draft("1000", LocalDate.parse(date), EntryType.STANDARD, EntryScope.ALL, "t", "", List.of(l), null), "t"); }
    static DraftLine dr(String a, long x) { return new DraftLine(a, x, 0L, null); }
    static DraftLine cr(String a, long x) { return new DraftLine(a, 0L, x, null); }

    @Test void aRegisterListsOnlyTheLinesOfItsAccountsAndShowsTheOpeningAndRefusesAnOpenDefinition() {
        FiW3Env e = FiW3AssetsTest.env();
        post(e, "2026-04-10", dr("160200", 1000), cr("310100", 1000));
        post(e, "2026-06-10", dr("550100", 300), cr("160200", 300));
        post(e, "2026-07-10", dr("550100", 200), cr("160200", 200));
        e.ref(FiW3Report.REGISTER, "R1", m("title", "Expense register", "clause", "test clause", "accounts", "550100"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.disclosure.register("1000", "R1", LocalDate.parse("2026-07-01"), LocalDate.parse("2026-09-30"))).getMessage().contains("switched off"));
        e.on(FiW3Report.CFG_REPORTS);
        Map<String, Object> r = e.disclosure.register("1000", "R1", LocalDate.parse("2026-07-01"), LocalDate.parse("2026-09-30"));
        assertEquals(300L, Data.lng(r, "openingDebit")); assertEquals(200L, Data.lng(r, "totalDebit")); assertEquals(500L, Data.lng(r, "closingDebit")); assertEquals(1, ((List<?>) r.get("rows")).size());
        assertThrows(PlatformException.class, () -> e.ref(FiW3Report.REGISTER, "R0", m("title", "Everything")));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Report.REGISTER, "R2", m("title", "x", "accounts", "55")));
    }

    @Test void theEquityStatementTakesProfitOnTheRetainedComponentAndNeedsExactlyOne() {
        FiW3Env e = FiW3AssetsTest.env(); e.on(FiW3Report.CFG_REPORTS);
        e.ref(FiW3Report.EQUITY_COMPONENT, "CAP", m("name", "Share capital", "kind", "CAPITAL", "accounts", "310100", "sort", 1L));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.disclosure.equityStatement("1000", 2026)).getMessage().contains("RETAINED"));
        e.ref(FiW3Report.EQUITY_COMPONENT, "RET", m("name", "Retained earnings", "kind", "RETAINED", "accounts", "320100", "sort", 2L));
        post(e, "2026-04-10", dr("160200", 10_000), cr("310100", 10_000));
        post(e, "2026-06-10", dr("160200", 5_000), cr("410100", 5_000));
        post(e, "2026-07-10", dr("550100", 2_000), cr("160200", 2_000));
        post(e, "2026-08-10", dr("160200", 1_000), cr("310100", 1_000));
        Map<String, Object> r = e.disclosure.equityStatement("1000", 2026);
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(11_000L, Data.lng(rows.get(0), "closing")); assertEquals(11_000L, Data.lng(rows.get(0), "movements"));
        assertEquals(3_000L, Data.lng(rows.get(1), "profitForTheYear")); assertEquals(3_000L, Data.lng(rows.get(1), "closing"));
        assertEquals(14_000L, Data.lng(r, "totalClosing"));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Report.EQUITY_COMPONENT, "BAD", m("name", "x", "kind", "RESERVE", "accounts", "410100")));
    }

    @Test void theArchiveManifestIsWrittenOnceForAFinishedYearAndDetectsALedgerThatNoLongerMatches() {
        FiW3Env e = FiW3AssetsTest.env(); e.on(FiW3Report.CFG_ARCHIVE);
        post(e, "2026-06-10", dr("160200", 5_000), cr("410100", 5_000));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.disclosure.createManifest("1000", 2026, e.user)).getMessage().contains("only after it is over"));
        assertThrows(PlatformException.Invalid.class, () -> e.disclosure.createManifest("1000", 2025, e.user));
        e.fiEnv.ledger.addFiscalYear("1000", 2025, "t");
        post(e, "2025-10-10", dr("160200", 7_000), cr("410100", 7_000));
        Doc m = e.disclosure.createManifest("1000", 2025, e.user);
        assertEquals(1L, Data.lng(m.data(), "entries")); assertEquals(64, Data.str(m.data(), "digest").length());
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.disclosure.createManifest("1000", 2025, e.user)).getMessage().contains("never overwritten"));
        assertEquals(true, e.disclosure.verifyManifest("1000", 2025).get("ok"));
        post(e, "2025-11-10", dr("160200", 1), cr("410100", 1));   // a later posting into the year (period still open in the test ledger) no longer matches the manifest
        assertEquals(false, e.disclosure.verifyManifest("1000", 2025).get("ok"));
        e.p.config().values.put(FiW3Report.CFG_RETENTION_YEARS, 5L);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.disclosure.createManifest("1000", 2025, e.user)).getMessage().contains("configured years"));
    }

    @Test void aFinanceRecordIsMailedFromATemplateByAPersonAndOnlyWhenSwitchedOn() {
        FiW3Env e = FiW3BankTest.env(true);
        e.ref(FiW3Report.MAIL_TEMPLATE, "T1", m("name", "Payment advice", "documentKind", "PAYRUN", "subject", "Payment run {number}", "body", "Total {amount} {currency} on {date} for {company}."));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.mail3.send("PAYRUN", "PY-1", "T1", "ap@example.test", e.user)).getMessage().contains("switched off"));
        e.on(FiW3Report.CFG_MAIL);
        assertThrows(PlatformException.Invalid.class, () -> e.mail3.send("PAYRUN", "PY-1", "T1", "not-an-address", e.user));
        assertThrows(PlatformException.Invalid.class, () -> e.mail3.send("PAYRUN", "PY-1", "NOPE", "ap@example.test", e.user));
        Map<String, Object> r = e.mail3.send("PAYRUN", "PY-1", "T1", "ap@example.test", e.user);
        assertEquals(true, r.get("sent"));
        assertEquals("Payment run PY-1", e.sentMail.get(0).subject());
        assertEquals("Total 105050 INR on 2026-12-20 for 1000.", e.sentMail.get(0).body());
        assertEquals(com.alphaxine.alphavyne.platform.mail.api.MailRequest.Origin.PERSON, e.sentMail.get(0).origin());
    }
}
