package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-003 depth: guarded automatic cash application and receivables ageing, over the real order-to-cash flow (in-memory stores). */
class ArDepthTest {
    private static Doc bill(O2cScenarioTest.Fixture f, long qty) {
        Doc so = f.confirmed(qty);
        return f.billed(f.delivered(so), null);
    }

    private static Doc receipt(O2cScenarioTest.Fixture f, long amount, String ref) {
        Doc r = f.e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-25", "currency", "INR", "amount", amount, "bankReference", ref), null);
        return f.e.act("fi", "CUSTRECEIPT", r.number(), "post", f.e.user);
    }

    @Test
    void automaticApplicationIsOffByDefaultAndOnlyAppliesUnambiguousMatches() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        Doc b1 = bill(f, 10);   // 10 x 90.00
        Doc b2 = bill(f, 10);   // the same amount again
        Doc named = receipt(f, b1.amount(), "NEFT " + b1.data().get("fiNumber"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.act("fi", "CUSTRECEIPT", named.number(), "autoapply", f.e.user)).getMessage().contains("switched off"));
        f.e.p.config().values.put("fi.ar.auto_apply", true);
        Doc applied = f.e.act("fi", "CUSTRECEIPT", named.number(), "autoapply", f.e.user);
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        assertEquals(Boolean.TRUE, applied.data().get("autoApplied"));
        assertEquals("PAID", f.e.billing.paymentStatus(b1).get("status"));
        assertEquals("OPEN", f.e.billing.paymentStatus(b2).get("status"), "only the invoice named in the remittance text is cleared");
        // one open invoice left, a receipt of exactly its amount without any text is unambiguous
        Doc plain = receipt(f, b2.amount(), "");
        assertEquals(0L, Data.lng(f.e.act("fi", "CUSTRECEIPT", plain.number(), "autoapply", f.e.user).data(), "unapplied"));
        assertEquals("PAID", f.e.billing.paymentStatus(b2).get("status"));
    }

    @Test
    void identicalOpenAmountsAndPartialPaymentsAreLeftToAPerson() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        f.e.p.config().values.put("fi.ar.auto_apply", true);
        Doc b1 = bill(f, 10);
        bill(f, 10);
        Doc same = receipt(f, b1.amount(), "");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("fi", "CUSTRECEIPT", same.number(), "autoapply", f.e.user)).getMessage().contains("No unambiguous"),
                "two open invoices of the same amount and no reference: do not guess");
        Doc partial = receipt(f, 1_000L, "");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("fi", "CUSTRECEIPT", partial.number(), "autoapply", f.e.user));
    }

    @Test
    @SuppressWarnings("unchecked")
    void receivablesAgeingBucketsByDaysPastDue() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();
        f.e.p.config().values.put("fi.ar.payment_terms_days", 30L);
        Doc b1 = bill(f, 10);
        long amount = b1.amount();
        var agingSvc = new com.alphaxine.alphavyne.fi.internal.service.AgingService(f.e.p.subledger(), f.e.p.config());
        Map<String, Object> notDue = agingSvc.aging("1000", "AR", LocalDate.parse("2026-12-01"), null);
        assertEquals(List.of(amount, 0L, 0L, 0L, 0L), notDue.get("totalBuckets"));
        assertEquals(List.of("Not due", "1-30 days", "31-60 days", "61-90 days", "Over 90 days"), notDue.get("labels"));
        assertEquals(List.of(0L, amount, 0L, 0L, 0L), agingSvc.aging("1000", "AR", LocalDate.parse("2027-01-15"), null).get("totalBuckets"));
        assertEquals(List.of(0L, 0L, 0L, amount, 0L), agingSvc.aging("1000", "AR", LocalDate.parse("2027-03-01"), null).get("totalBuckets"));
        assertEquals(List.of(0L, 0L, 0L, 0L, amount), agingSvc.aging("1000", "AR", LocalDate.parse("2027-06-01"), null).get("totalBuckets"));
        // a payment on account is shown as a credit, not netted into a bucket
        Doc r = receipt(f, 5_000L, "");
        Map<String, Object> withCredit = agingSvc.aging("1000", "AR", LocalDate.parse("2026-12-01"), null);
        assertEquals(-5_000L, ((Number) withCredit.get("totalCredits")).longValue());
        assertEquals(amount - 5_000L, ((Number) withCredit.get("total")).longValue());
        // custom bucket limits and bad input
        assertEquals(List.of("Not due", "1-10 days", "Over 10 days"), agingSvc.aging("1000", "AR", LocalDate.parse("2026-12-01"), List.of(10)).get("labels"));
        assertThrows(PlatformException.Invalid.class, () -> agingSvc.aging("1000", "AR", LocalDate.parse("2026-12-01"), List.of(60, 30)));
        assertThrows(PlatformException.Invalid.class, () -> agingSvc.aging("1000", "GL", LocalDate.parse("2026-12-01"), null));
    }
}
