package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-076 customer invoice without sales order and FI-088 interest on overdue receivables. */
class FiArW2Test {
    @Test void aCustomerInvoiceWithoutASalesOrderPostsOnlyWhenSwitchedOnAndNeverCarriesTax() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        String c = e.fiEnv.partner("CUSTOMER");
        e.refs.create("fi", FiW2.INCOME_CATEGORY, new Change("REIMB", true, m("name", "Reimbursement")), e.user);
        Map<String, Object> h = m("companyCode", "1000", "customer", c, "docDate", "2026-11-20", "currency", "INR", "taxTreatment", "OUT_OF_SCOPE");
        assertThrows(PlatformException.Conflict.class, () -> e.create("fi", FiW2.CUSTINVOICE, h, List.of(m("category", "REIMB", "net", 25_000L))), "switched off");
        e.p.config().values.put(FiW2.CFG_MANUAL_INVOICE, true);
        assertThrows(PlatformException.Invalid.class, () -> e.create("fi", FiW2.CUSTINVOICE, h, List.of(m("category", "REIMB", "net", 0L))));
        Doc d = e.create("fi", FiW2.CUSTINVOICE, h, List.of(m("category", "REIMB", "net", 25_000L), m("category", "REIMB", "net", 5_000L)));
        assertEquals(30_000L, d.amount());
        long before = e.ledgerBalance.applyAsLong("150100");
        Doc posted = e.act("fi", FiW2.CUSTINVOICE, d.number(), "post", e.user);
        assertTrue(posted.data().get("fiNumber") != null);
        assertEquals(before + 30_000L, e.ledgerBalance.applyAsLong("150100"), "the receivable");
        assertEquals(-30_000L, e.ledgerBalance.applyAsLong("410100"), "the income, by determination");
        e.engine.transition("fi", FiW2.CUSTINVOICE, d.number(), "reverse", m("reason", "wrong customer"), e.user);
        assertEquals(before, e.ledgerBalance.applyAsLong("150100"));
    }

    @Test @SuppressWarnings("unchecked") void interestOnOverdueItemsNeedsTheRateAndCreatesOnlyDraftInvoices() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        String cust = e.fiEnv.partner("CUSTOMER");
        FiPaymentDifferenceW2Test.invoice(e, cust, "B-9", 1_000_000L);
        e.p.config().values.put("fi.ar.payment_terms_days", 30L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.arW2.overdueInterest("1000", LocalDate.parse("2026-12-05"), cust)).getMessage().contains("not set"));
        e.p.config().values.put(FiW2.CFG_OVERDUE_BP, 1_200L);      // 12 % a year
        e.p.config().values.put(FiW2.CFG_OVERDUE_BASIS, 365L);
        // invoice dated 2026-11-05, due 2026-12-05
        assertEquals(0L, e.arW2.overdueInterest("1000", LocalDate.parse("2026-12-05"), cust).get("total"), "not overdue on the due date");
        Map<String, Object> r = e.arW2.overdueInterest("1000", LocalDate.parse("2027-01-04"), cust);   // 30 days overdue
        assertEquals(9_863L, ((Number) r.get("total")).longValue(), "1,000,000 x 12% x 30 / 365 rounded half up");
        e.p.config().values.put(FiW2.CFG_OVERDUE_GRACE, 10L);
        assertEquals(6_575L, ((Number) e.arW2.overdueInterest("1000", LocalDate.parse("2027-01-04"), cust).get("total")).longValue(), "20 days after the grace days");
        e.refs.create("fi", FiW2.INCOME_CATEGORY, new Change("INTEREST", true, m("name", "Interest")), e.user);
        assertThrows(PlatformException.Conflict.class, () -> e.arW2.createInterestInvoices("1000", LocalDate.parse("2027-01-04"), cust, "INTEREST", e.engine, e.user), "needs the manual invoice switch through the document hook");
        e.p.config().values.put(FiW2.CFG_MANUAL_INVOICE, true);
        long before = e.ledgerNet.getAsLong();
        List<String> created = e.arW2.createInterestInvoices("1000", LocalDate.parse("2027-01-04"), cust, "INTEREST", e.engine, e.user);
        assertEquals(1, created.size());
        assertEquals("DRAFT", e.engine.get("fi", FiW2.CUSTINVOICE, created.get(0), e.user).status());
        assertEquals(before, e.ledgerNet.getAsLong(), "a draft posts nothing");
    }

    @Test @SuppressWarnings("unchecked") void theProvisionMatrixDrivesTheAllowanceAndThePostingIsATrueUpOnly() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        String cust = e.fiEnv.partner("CUSTOMER");
        FiPaymentDifferenceW2Test.invoice(e, cust, "B-1", 1_000_000L);   // dated 2026-11-05, due after 30 days: 2026-12-05
        e.p.config().values.put("fi.ar.payment_terms_days", 30L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.arW2.ecl("1000", LocalDate.parse("2026-12-20"))).getMessage().contains("no provision matrix"));
        e.refs.create("fi", FiW2.ECL_RATE, new Change("R1", true, m("companyCode", "1000", "daysFrom", 0L, "daysTo", 30L, "rateBp", 100L)), e.user);
        assertThrows(PlatformException.class, () -> e.refs.create("fi", FiW2.ECL_RATE, new Change("R2", true, m("companyCode", "1000", "daysFrom", 20L, "daysTo", 60L, "rateBp", 300L)), e.user), "overlap");
        Map<String, Object> r = e.arW2.ecl("1000", LocalDate.parse("2026-12-20"));   // 15 days past due
        assertEquals(10_000L, r.get("provisionRequired"));
        e.refs.create("fi", FiW2.ECL_RATE, new Change("R2", true, m("companyCode", "1000", "daysFrom", 31L, "daysTo", 99_999L, "rateBp", 500L)), e.user);
        assertEquals(50_000L, e.arW2.ecl("1000", LocalDate.parse("2027-02-01")).get("provisionRequired"));
        assertThrows(PlatformException.Conflict.class, () -> e.arW2.postEcl("1000", LocalDate.parse("2026-12-20"), "u"), "off");
        e.p.config().values.put(FiW2.CFG_ECL_ENABLED, true);
        assertThrows(PlatformException.Invalid.class, () -> e.arW2.postEcl("1000", LocalDate.parse("2026-12-20"), "u"), "accounts not set");
        e.p.config().values.put(FiW2.CFG_ECL_EXPENSE, "550800");
        e.p.config().values.put(FiW2.CFG_ECL_ALLOWANCE, "170600");
        String j = e.arW2.postEcl("1000", LocalDate.parse("2026-12-20"), "u");
        assertTrue(j != null);
        assertEquals(10_000L, e.ledgerBalance.applyAsLong("550800"));
        assertEquals(0L, ((Number) e.arW2.ecl("1000", LocalDate.parse("2026-12-20")).get("trueUp")).longValue());
        assertThrows(PlatformException.Conflict.class, () -> e.arW2.postEcl("1000", LocalDate.parse("2026-12-20"), "u"), "nothing to post twice");
    }
}
