package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-003: dunning blocks per customer and per invoice, and the customer account statement (in-memory stores, real services, real order-to-cash flow). */
class ArStatementTest {
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> list(Doc d, String key) { return (List<Map<String, Object>>) (List<?>) d.data().get(key); }

    private static long n(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    private static void levels(O2cScenarioTest.Fixture f) {
        f.e.refs.create("fi", "DUNNING_PROCEDURE", new ReferenceService.Change("STD", true, Map.of("name", "Standard")), f.e.user);
        f.e.refs.create("fi", "DUNNING_LEVEL", new ReferenceService.Change("L1", true, Map.of("name", "Reminder", "procedure", "STD", "level", 1L, "daysOverdue", 5L)), f.e.user);
    }

    private static Doc run(O2cScenarioTest.Fixture f, String date) {
        Doc r = f.e.create("fi", "DUNNINGRUN", ErpEnv.m("companyCode", "1000", "procedure", "STD", "runDate", date), null);
        return f.e.act("fi", "DUNNINGRUN", r.number(), "propose", f.e.user);
    }

    private static String fiNumber(Doc billing) { return String.valueOf(billing.data().get("fiNumber")); }

    @Test
    void aCustomerBlockKeepsTheCustomerOutOfTheDunningRunAndIsReportedWithItsReason() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        levels(f);
        f.billed(f.delivered(f.confirmed(10L)), null);   // 90,000 due 2026-12-19
        assertEquals(1, list(run(f, "2027-01-15"), "notices").size());
        f.e.refs.create("fi", FiDocTypes.DUNNING_BLOCK, new ReferenceService.Change(f.customer, true, Map.of("reason", "Payment promised for 20 January")), f.e.user);
        Doc blocked = run(f, "2027-01-15");
        assertTrue(list(blocked, "notices").isEmpty(), "a blocked customer gets no notice");
        assertEquals(1, list(blocked, "blockedCustomers").size());
        Map<String, Object> b = list(blocked, "blockedCustomers").get(0);
        assertEquals(f.customer, b.get("customer"));
        assertEquals(90_000L, n(b, "overdueAmount"));
        assertEquals("Payment promised for 20 January", b.get("reason"));
        assertEquals(0L, blocked.amount(), "a blocked customer is not counted in the proposal total");
        // switching the block off restores the notice
        f.e.refs.update("fi", FiDocTypes.DUNNING_BLOCK, f.customer, new ReferenceService.Change(f.customer, false, Map.of("reason", "Payment promised for 20 January")), f.e.user);
        assertEquals(1, list(run(f, "2027-01-15"), "notices").size());
    }

    @Test
    void aBlockWithAnEndDateLapsesByItself() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        levels(f);
        f.billed(f.delivered(f.confirmed(10L)), null);
        f.e.refs.create("fi", FiDocTypes.DUNNING_BLOCK, new ReferenceService.Change(f.customer, true, Map.of("reason", "Dispute", "blockedUntil", "2027-01-20")), f.e.user);
        assertTrue(list(run(f, "2027-01-20"), "notices").isEmpty(), "blocked through the end date");
        assertEquals(1, list(run(f, "2027-01-21"), "notices").size(), "the day after the end date the block no longer applies");
    }

    @Test
    void anInvoiceBlockExcludesOnlyThatInvoiceAndTheOthersAreStillDunned() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        levels(f);
        Doc b1 = f.billed(f.delivered(f.confirmed(10L)), null);
        Doc b2 = f.billed(f.delivered(f.confirmed(20L)), null);
        String key = fiNumber(b1).replace('/', '-');
        f.e.refs.create("fi", FiDocTypes.DUNNING_ITEM_BLOCK, new ReferenceService.Change(key, true, Map.of("reason", "Invoice disputed: short delivery")), f.e.user);
        Doc p = run(f, "2027-01-15");
        Map<String, Object> notice = list(p, "notices").get(0);
        assertEquals(b2.amount(), n(notice, "overdueAmount"), "only the undisputed invoice is dunned");
        assertEquals(List.of(fiNumber(b2)), notice.get("documents"));
        assertEquals(1, list(p, "blockedItems").size());
        Map<String, Object> bi = list(p, "blockedItems").get(0);
        assertEquals(fiNumber(b1), bi.get("document"));
        assertEquals(b1.amount(), n(bi, "amount"));
        assertEquals(b2.amount(), p.amount());
        // block the second one too: the customer drops out completely
        f.e.refs.create("fi", FiDocTypes.DUNNING_ITEM_BLOCK, new ReferenceService.Change(fiNumber(b2).replace('/', '-'), true, Map.of("reason", "Disputed too")), f.e.user);
        Doc none = run(f, "2027-01-15");
        assertTrue(list(none, "notices").isEmpty());
        assertEquals(2, list(none, "blockedItems").size());
    }

    @Test
    void theStatementShowsBalanceForwardOpenItemsDaysOverdueAndBlocks() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        Doc b1 = f.billed(f.delivered(f.confirmed(10L)), null);   // 90,000 on 2026-11-19, due 2026-12-19
        Doc b2 = f.billed(f.delivered(f.confirmed(20L)), null);   // 180,000
        long a1 = b1.amount(), a2 = b2.amount();
        Doc rc = f.e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-25", "currency", "INR", "amount", a1, "bankReference", "NEFT " + fiNumber(b1)), null);
        f.e.act("fi", "CUSTRECEIPT", rc.number(), "post", f.e.user);
        f.e.engine.transition("fi", "CUSTRECEIPT", rc.number(), "apply", Map.of("documents", fiNumber(b1)), f.e.user);
        LocalDate today = LocalDate.now();
        Map<String, Object> s = f.e.statements.statement("1000", f.customer, null, today);
        assertEquals(0L, n(s, "openingBalance"));
        assertEquals(a1 + a2, n(s, "totalDebits"));
        assertEquals(-a1, n(s, "totalCredits"));
        assertEquals(a2, n(s, "closingBalance"));
        assertEquals(Boolean.TRUE, s.get("reconciled"), "balance equals the sum of the open items residuals");
        assertEquals(a2, n(s, "openItemsTotal"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) s.get("lines");
        assertEquals(3, lines.size());
        assertEquals(a1, n(lines.get(0), "balance"), "running balance after the first invoice");
        assertEquals(a1 + a2, n(lines.get(1), "balance"));
        assertEquals(a2, n(lines.get(2), "balance"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> open = (List<Map<String, Object>>) s.get("openItems");
        assertEquals(1, open.size(), "the cleared invoice and the cleared receipt are not open items");
        assertEquals(fiNumber(b2), open.get(0).get("document"));
        assertEquals("2026-12-19", open.get(0).get("dueDate"));
        long over = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse("2026-12-19"), today);
        assertEquals(Math.max(over, 0), n(open.get(0), "daysOverdue"));
        assertEquals(over > 0 ? a2 : 0L, n(s, "overdueAmount"));
        assertEquals(a2, ((List<?>) s.get("bucketAmounts")).stream().mapToLong(x -> ((Number) x).longValue()).sum(), "ageing buckets add up to the open debit items");
        assertEquals(Boolean.FALSE, open.get(0).get("dunningBlocked"));
        assertNull(s.get("customerDunningBlock"));

        // balance forward: a period starting after the first receipt carries the earlier items into the opening balance
        Map<String, Object> fwd = f.e.statements.statement("1000", f.customer, LocalDate.parse("2026-11-25"), today);
        assertEquals(a1 + a2, n(fwd, "openingBalance"), "invoices before the period, receipt on the first day is inside it");
        assertEquals(1, ((List<?>) fwd.get("lines")).size());
        assertEquals(n(fwd, "openingBalance") + n(fwd, "totalDebits") + n(fwd, "totalCredits"), n(fwd, "closingBalance"));
        assertEquals(a2, n(fwd, "closingBalance"));
        // as of a date before the second invoice only the first invoice exists (items after the statement date are left out)
        assertEquals(a1, n(f.e.statements.statement("1000", f.customer, null, LocalDate.parse("2026-11-19")), "closingBalance") - a2, "both invoices carry the posting date 2026-11-19");

        // blocks show on the statement
        f.e.refs.create("fi", FiDocTypes.DUNNING_ITEM_BLOCK, new ReferenceService.Change(fiNumber(b2).replace('/', '-'), true, Map.of("reason", "Disputed")), f.e.user);
        Map<String, Object> blocked = f.e.statements.statement("1000", f.customer, null, today);
        @SuppressWarnings("unchecked") Map<String, Object> o = ((List<Map<String, Object>>) blocked.get("openItems")).get(0);
        assertEquals(Boolean.TRUE, o.get("dunningBlocked"));
        assertEquals("Disputed", o.get("blockReason"));
        assertEquals(a2, n(blocked, "dunningBlockedAmount"));
        f.e.refs.create("fi", FiDocTypes.DUNNING_BLOCK, new ReferenceService.Change(f.customer, true, Map.of("reason", "Customer on hold")), f.e.user);
        assertEquals("Customer on hold", f.e.statements.statement("1000", f.customer, null, today).get("customerDunningBlock"));
    }

    @Test
    void anOnAccountReceiptShowsAsACreditAndStatementInputIsValidated() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        Doc b1 = f.billed(f.delivered(f.confirmed(10L)), null);
        Doc rc = f.e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-25", "currency", "INR", "amount", 5_000L), null);
        f.e.act("fi", "CUSTRECEIPT", rc.number(), "post", f.e.user);
        Map<String, Object> s = f.e.statements.statement("1000", f.customer, null, LocalDate.now());
        assertEquals(b1.amount() - 5_000L, n(s, "closingBalance"));
        assertEquals(-5_000L, n(s, "unappliedCredits"));
        assertEquals(b1.amount(), n(s, "openItemsTotal") - n(s, "unappliedCredits"));
        assertEquals(Boolean.TRUE, s.get("reconciled"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.statements.statement("1000", "", null, LocalDate.now()));
        assertThrows(PlatformException.Invalid.class, () -> f.e.statements.statement("1000", f.customer, LocalDate.parse("2027-01-02"), LocalDate.parse("2027-01-01")));
        assertThrows(PlatformException.Invalid.class, () -> f.e.statements.statement("9999", f.customer, null, LocalDate.now()));
        assertFalse(((List<?>) f.e.statements.statement("1000", "NOBODY", null, LocalDate.now()).get("lines")).size() > 0);
    }
}
