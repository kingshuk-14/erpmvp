package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-081: a customer pays an invoice short by a small difference or a bank charge. */
class FiPaymentDifferenceW2Test {
    static String invoice(FinCoW2Env e, String customer, String no, long gross) {
        return e.fiEnv.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-11-05"), "INR", "sd", "SD_BILLING", no, customer, null, null, Map.of(),
                List.of(new PostingRequest.Item("GROSS", gross), new PostingRequest.Item("NET", gross)), List.of(), "sd")).documentNumber();
    }

    static Doc receipt(FinCoW2Env e, String customer, long amount) {
        Doc r = e.create("fi", "CUSTRECEIPT", m("companyCode", "1000", "customer", customer, "postingDate", "2026-11-20", "currency", "INR", "amount", amount, "bankReference", "NEFT"), null);
        return e.act("fi", "CUSTRECEIPT", r.number(), "post", e.user);
    }

    static Doc diff(FinCoW2Env e, Doc r, String docs, String reason) { return e.engine.transition("fi", "CUSTRECEIPT", r.number(), "apply_difference", m("documents", docs, "reason", reason), e.user); }

    @Test void aShortPaymentIsWrittenOffOnlyWithinTheLimitsAndWhenSwitchedOn() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        String c = e.fiEnv.partner("CUSTOMER");
        String inv = invoice(e, c, "B-1", 100_000L);
        Doc r = receipt(e, c, 99_500L);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> diff(e, r, inv, "SMALL_DIFFERENCE")).getMessage().contains("switched off"));
        e.p.config().values.put(FiW2.CFG_PAYMENT_DIFFERENCES, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> diff(e, r, inv, "SMALL_DIFFERENCE")).getMessage().contains("No limit is set"), "the product ships no limit");
        e.p.config().values.put(FiW2.CFG_DIFFERENCE_TOLERANCE, 400L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> diff(e, r, inv, "SMALL_DIFFERENCE")).getMessage().contains("more than the limit"));
        assertThrows(PlatformException.Invalid.class, () -> diff(e, r, inv, "BANK_CHARGE"), "the bank charge limit is separate and still 0");
        e.p.config().values.put(FiW2.CFG_DIFFERENCE_TOLERANCE, 500L);
        long before = e.ledgerNet.getAsLong();
        Doc done = diff(e, r, inv, "SMALL_DIFFERENCE");
        assertEquals(0L, Data.lng(done.data(), "unapplied"));
        assertEquals(500L, e.ledgerBalance.applyAsLong("550800"));
        assertEquals(before, e.ledgerNet.getAsLong(), "the books stay balanced");
        assertThrows(PlatformException.class, () -> diff(e, done, inv, "SMALL_DIFFERENCE"), "nothing left to apply");
    }

    @Test void aBankChargeDeductedByThePayerGoesToTheBankChargeAccount() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        e.p.config().values.put(FiW2.CFG_PAYMENT_DIFFERENCES, true);
        e.p.config().values.put(FiW2.CFG_BANK_CHARGE_MAX, 1_000L);
        String c = e.fiEnv.partner("CUSTOMER");
        String inv = invoice(e, c, "B-2", 200_000L);
        Doc r = receipt(e, c, 199_250L);
        diff(e, r, inv, "BANK_CHARGE");
        assertEquals(750L, e.ledgerBalance.applyAsLong("551100"));
        String inv2 = invoice(e, c, "B-3", 50_000L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> diff(e, receipt(e, c, 60_000L), inv2, "BANK_CHARGE")).getMessage().contains("no difference"));
    }
}
