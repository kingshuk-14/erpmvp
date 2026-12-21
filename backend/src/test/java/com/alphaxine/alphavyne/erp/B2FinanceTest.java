package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiB2;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.fi.internal.domain.Ledger;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 Finance over the real services (in-memory stores): balance by period (FI-066), G/L budget against actual (FI-136), regrouping (FI-046), cheques (FI-098), journal templates (FI-032). */
class B2FinanceTest {
    static final class Fix {
        final B2Env e = B2Env.inMemory();
        final String c1 = e.fiEnv.partner("CUSTOMER"), c2 = e.fiEnv.partner("CUSTOMER");

        Fix() { e.p.config().values.put("fi.ar.payment_terms_days", 30L); }

        void bill(String cust, String id, String date, long amt) {
            e.fiEnv.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse(date), "INR", "sd", "SD_BILLING", id, cust, null, null, Map.of(), List.of(new PostingRequest.Item("GROSS", amt), new PostingRequest.Item("NET", amt)), List.of(), "sd"));
        }

        void receipt(String cust, String id, String date, long amt) {
            e.fiEnv.posting.post(new PostingRequest(BusinessEvents.CUSTOMER_RECEIPT, "1000", LocalDate.parse(date), "INR", "sd", "SD_RECEIPT", id, cust, null, null, Map.of(), List.of(new PostingRequest.Item("AMOUNT", amt)), List.of(), "sd"));
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }
    }

    @Test @SuppressWarnings("unchecked") void balanceByPeriodShowsOpeningMovementAndClosingPerMonth() {
        Fix f = new Fix();
        f.bill(f.c1, "B-0", "2026-10-10", 50_000L);
        f.bill(f.c1, "B-1", "2027-02-10", 100_000L);
        f.receipt(f.c1, "R-1", "2027-03-05", 60_000L);
        Map<String, Object> r = f.e.fiB2.balanceByPeriod("1000", "AR", 2027, f.c1);
        assertEquals(50_000L, r.get("openingTotal"));
        assertEquals(100_000L, r.get("increaseTotal"));
        assertEquals(60_000L, r.get("decreaseTotal"));
        assertEquals(90_000L, r.get("closingTotal"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        Map<String, Object> feb = rows.stream().filter(x -> "2027-02".equals(x.get("month"))).findFirst().orElseThrow();
        assertEquals(50_000L, feb.get("opening")); assertEquals(150_000L, feb.get("closing"));
        assertTrue(f.e.fiB2.balanceCsv(r).startsWith("company,type,partner,month,opening"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.fiB2.balanceByPeriod("1000", "XX", 2026, null));
    }

    @Test @SuppressWarnings("unchecked") void glBudgetIsReadOnlyWhenSwitchedOnAndComparedWithTheLedger() {
        Fix f = new Fix();
        f.bill(f.c1, "B-1", "2026-05-10", 100_000L);
        f.e.refs.create("fi", FiB2.GL_BUDGET, new Change("1000-2026-410100", true, m("companyCode", "1000", "year", 2026L, "account", "410100", "m1", 40_000L, "m2", 90_000L)), f.e.user);
        Map<String, Object> off = f.e.fiB2.budgetVsActual("1000", Ledger.IND_AS, 2026, 1, 12);
        assertEquals(false, off.get("budgetEnabled"));
        Map<String, Object> offRow = ((List<Map<String, Object>>) off.get("rows")).stream().filter(x -> "410100".equals(x.get("account"))).findFirst().orElseThrow();
        assertEquals(0L, offRow.get("budget"), "switch off: the budget is not read");
        assertEquals(100_000L, offRow.get("actual"));
        f.cfg(FiB2.CFG_BUDGET, true);
        Map<String, Object> on = f.e.fiB2.budgetVsActual("1000", Ledger.IND_AS, 2026, 1, 12);
        Map<String, Object> row = ((List<Map<String, Object>>) on.get("rows")).stream().filter(x -> "410100".equals(x.get("account"))).findFirst().orElseThrow();
        assertEquals(130_000L, row.get("budget"));
        assertEquals(-30_000L, row.get("variance"));
        assertEquals(7692L, row.get("percentUsedBp"));
        Map<String, Object> q1 = f.e.fiB2.budgetVsActual("1000", Ledger.IND_AS, 2026, 1, 1);
        assertEquals(40_000L, ((List<Map<String, Object>>) q1.get("rows")).stream().filter(x -> "410100".equals(x.get("account"))).findFirst().orElseThrow().get("budget"), "fiscal month 1 only (April)");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", FiB2.GL_BUDGET, new Change("X-1", true, m("companyCode", "1000", "year", 2026L, "account", "999999")), f.e.user)).getMessage().contains("does not exist"));
        assertTrue(f.e.fiB2.budgetCsv(on).contains("410100"));
    }

    @Test @SuppressWarnings("unchecked") void regroupingListsCreditBalancesOfCustomersAndSplitsCurrentFromNonCurrentOnlyWhenConfigured() {
        Fix f = new Fix();
        f.bill(f.c1, "B-1", "2026-10-01", 100_000L);
        f.receipt(f.c2, "R-2", "2026-10-05", 25_000L);   // paid on account: a credit balance
        Map<String, Object> r = f.e.fiB2.regrouping("1000", LocalDate.parse("2026-11-19"));
        assertEquals(100_000L, r.get("arGross"));
        assertEquals(-25_000L, r.get("arReclass"));
        assertEquals(75_000L, r.get("arNet"));
        assertNull(r.get("arCurrent"), "no days configured: no split");
        assertEquals(f.c2, ((List<Map<String, Object>>) r.get("arPartners")).get(0).get("partner"));
        f.cfg(FiB2.CFG_REGROUP_CURRENT_DAYS, 5L);
        Map<String, Object> s = f.e.fiB2.regrouping("1000", LocalDate.parse("2026-11-19"));
        assertEquals(0L, s.get("arNonCurrent"), "due 2026-10-31 is before the key date");
        assertEquals(100_000L, s.get("arCurrent"));
        assertTrue(f.e.fiB2.regroupCsv(s).contains("OTHER_LIABILITIES"));
    }

    @Test void chequesAreNumberedFromTheLotNeverReusedAndRegistered() {
        Fix f = new Fix();
        f.e.refs.create("fi", FiB2.CHEQUE_LOT, new Change("LOT-A", true, m("companyCode", "1000", "bankAccount", "HDFC-1", "prefix", "C", "firstNumber", 100L, "lastNumber", 102L)), f.e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.refs.create("fi", FiB2.CHEQUE_LOT, new Change("LOT-B", true, m("companyCode", "1000", "bankAccount", "HDFC-1", "prefix", "C", "firstNumber", 102L, "lastNumber", 110L)), f.e.user)).getMessage().contains("overlap"));
        Map<String, Object> h = m("companyCode", "1000", "lot", "LOT-A", "chequeDate", "2026-11-19", "payee", "Vendor Co", "amount", 12_500L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("fi", FiB2.CHEQUE, h, null)).getMessage().contains("not switched on"));
        f.cfg(FiB2.CFG_CHEQUES, true);
        Doc c1 = f.e.create("fi", FiB2.CHEQUE, h, null);
        assertEquals("C100", c1.data().get("chequeNumber"));
        Doc c2 = f.e.create("fi", FiB2.CHEQUE, h, null);
        assertEquals("C101", c2.data().get("chequeNumber"));
        f.e.engine.transition("fi", FiB2.CHEQUE, c1.number(), "void", Map.of("reason", "misprint"), f.e.user);
        Doc c3 = f.e.create("fi", FiB2.CHEQUE, h, null);
        assertEquals("C102", c3.data().get("chequeNumber"), "a voided leaf is not reused");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("fi", FiB2.CHEQUE, h, null), "the lot is used up");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("fi", FiB2.CHEQUE, m("companyCode", "1000", "lot", "LOT-A", "chequeNumber", "C101", "chequeDate", "2026-11-19", "payee", "x", "amount", 1L), null));
        f.e.engine.transition("fi", FiB2.CHEQUE, c2.number(), "present", Map.of("on", "2026-11-25"), f.e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> lots = (List<Map<String, Object>>) f.e.fiB2.chequeRegister("1000", null).get("lots");
        assertEquals(0L, lots.get(0).get("left"));
        assertEquals(1, ((List<?>) f.e.fiB2.chequeRegister("1000", "ISSUED").get("rows")).size());
        assertTrue(f.e.fiB2.chequeCsv(f.e.fiB2.chequeRegister("1000", "PRESENTED")).contains("C101"));
    }

    @Test void journalTemplatesMustBalanceAndGiveADraftWithoutPosting() {
        Fix f = new Fix();
        long entries = f.e.fiEnv.store.entries("1000").size();
        List<Map<String, Object>> lines = List.of(m("account", "550100", "debit", 10_000L), m("account", "240100", "credit", 10_000L));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("fi", FiB2.JOURNAL_TEMPLATE, m("companyCode", "1000", "name", "Rent"), lines)).getMessage().contains("not switched on"));
        f.cfg(FiB2.CFG_TEMPLATES, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("fi", FiB2.JOURNAL_TEMPLATE, m("companyCode", "1000", "name", "Bad"), List.of(m("account", "550100", "debit", 10_000L), m("account", "240100", "credit", 9_000L)))).getMessage().contains("does not balance"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("fi", FiB2.JOURNAL_TEMPLATE, m("companyCode", "1000", "name", "Bad2"), List.of(m("account", "999999", "debit", 5L), m("account", "240100", "credit", 5L))));
        Doc t = f.e.create("fi", FiB2.JOURNAL_TEMPLATE, m("companyCode", "1000", "name", "Rent", "memo", "Monthly rent"), lines);
        Map<String, Object> draft = f.e.fiB2.templateDraft(t.number(), LocalDate.parse("2026-11-30"));
        assertEquals(2, ((List<?>) draft.get("lines")).size());
        assertEquals(entries, f.e.fiEnv.store.entries("1000").size(), "nothing was posted");
    }
}
