package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-004: recurring billing plans, billed in advance per period as receivable invoices, hand-computed. */
class RecurringBillingTest {
    private static Doc plan(SalesExtFixture f, String freq, String start, String end, Long escalationBp) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", f.customer, "currency", "INR", "startDate", start, "frequency", freq, "reference", "Support contract 7");
        if (end != null) h.put("endDate", end);
        if (escalationBp != null) h.put("escalationBp", escalationBp);
        Doc d = f.e.create("sd", SdExt.SUBSCRIPTION, h, List.of(ErpEnv.m("description", "Support", "qty", 2L, "unitPrice", 50_000L, "taxAmount", 18_000L), ErpEnv.m("description", "Hosting", "qty", 1L, "unitPrice", 30_000L)));
        return f.e.act("sd", SdExt.SUBSCRIPTION, d.number(), "activate", f.e.user);
    }

    private static Doc bill(SalesExtFixture f, Doc p, String asOf) { return f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "bill_due", Map.of("asOf", asOf), f.e.user); }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> periods(Doc d) { return (List<Map<String, Object>>) d.data().get("periods"); }

    @Test
    void periodsAreBilledOnceInAdvanceAndPostedToTheReceivable() {
        SalesExtFixture f = new SalesExtFixture();
        Doc p = plan(f, "MONTHLY", "2026-04-15", null, null);
        assertEquals(130_000L, p.amount(), "2 x 500.00 + 1 x 300.00 per period");
        long ar0 = LedgerProbe.balance(f.e, "150100");
        Doc b = bill(f, p, "2026-06-15");     // Apr 15, May 15, Jun 15 start on or before the date
        assertEquals(3, periods(b).size());
        assertEquals("2026-07-14", Data.str(b.data(), "billedThrough"));
        Doc inv = f.e.engine.get("sd", SdDocTypes.PROJBILL, Data.str(periods(b).get(0), "invoice"), f.e.user);
        assertEquals(130_000L + 18_000L, inv.amount(), "net plus the tax as entered");
        assertEquals("RECURRING", Data.str(inv.data(), "kind"));
        assertEquals("2026-04-15", inv.docDate().toString());
        assertEquals(148_000L, f.e.receivables.residualOf("1000", Data.str(inv.data(), "fiNumber")));
        assertEquals(3 * 148_000L, LedgerProbe.balance(f.e, "150100") - ar0, "three invoices on the receivable account");
        assertThrows(PlatformException.Invalid.class, () -> bill(f, b, "2026-06-30"), "nothing new is due: no period is billed twice");
        Doc b2 = bill(f, b, "2026-07-20");
        assertEquals(4, periods(b2).size());
        assertEquals(4 * 148_000L, LedgerProbe.balance(f.e, "150100") - ar0);
    }

    @Test
    void quarterlyEscalationAtTheAnniversaryAndProRataLastPeriod() {
        SalesExtFixture f = new SalesExtFixture();
        Doc p = plan(f, "QUARTERLY", "2026-04-01", "2027-07-14", 1_000L);   // +10% per anniversary; ends 14 days into the 5th quarter (Apr 1 to Jun 30 2027 = 91 days) ... the 6th starts after the end
        var ps = f.e.recurring.schedule(p, LocalDate.parse("2028-12-31"));
        assertEquals(6, ps.size(), "periods starting after the end date (2027-07-14) are not billed: the sixth starts on 2027-07-01 and is a part period");
        assertEquals(130_000L, ps.get(3).net(), "year one price");
        assertEquals(143_000L, ps.get(4).net(), "year two: support 55,000 x 2 + hosting 33,000");
        assertEquals(143_000L, ps.get(4).net());
        assertEquals(false, ps.get(4).partial());
        // sixth period 2027-07-01 to 2027-09-30 = 92 days, 14 days served: 143,000 x 14 / 92 = 21,760.87
        assertEquals(21_761L, ps.get(5).net());
        assertEquals(true, ps.get(5).partial());
        assertEquals(LocalDate.parse("2027-07-14"), ps.get(5).to());
        assertEquals(2_739L, ps.get(5).tax(), "tax 18,000 x 14 / 92 = 2,739.13");
    }

    @Test
    void suspensionSkipsPeriodsAndAnEndedPlanBillsItsRemainder() {
        SalesExtFixture f = new SalesExtFixture();
        Doc p = plan(f, "MONTHLY", "2026-04-01", null, null);
        p = bill(f, p, "2026-04-30");
        p = f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "suspend", Map.of("reason", "customer on hold"), f.e.user);
        Doc s = p;
        assertThrows(PlatformException.Conflict.class, () -> bill(f, s, "2026-07-01"), "a suspended plan is not billed");
        p = f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "resume", Map.of("skipThrough", "2026-06-30"), f.e.user);
        p = bill(f, p, "2026-07-31");
        List<Map<String, Object>> ps = periods(p);
        assertEquals(List.of("BILLED", "SKIPPED", "SKIPPED", "BILLED"), ps.stream().map(x -> Data.str(x, "status")).toList());
        // end mid-period: the ended plan can still be asked for its final part period
        p = f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "end", Map.of("endDate", "2026-08-15"), f.e.user);
        Doc ended = f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "bill_final", Map.of("asOf", "2026-12-31"), f.e.user);
        Map<String, Object> last = periods(ended).get(periods(ended).size() - 1);
        assertEquals(4L, Data.lng(last, "index"));
        assertEquals(Boolean.TRUE, last.get("partial"));
        assertEquals(62_903L, Data.lng(last, "net"), "130,000 x 15 of 31 days of August, rounded half up");
        assertEquals("2026-08-15", Data.str(last, "to"));
    }

    @Test
    void cancelIsRefusedOnceInvoicedAndValidationRefusesBadPlans() {
        SalesExtFixture f = new SalesExtFixture();
        Doc p = plan(f, "ANNUAL", "2026-04-01", null, null);
        bill(f, p, "2026-06-01");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdExt.SUBSCRIPTION, p.number(), "cancel", Map.of("reason", "x"), f.e.user));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.SUBSCRIPTION, ErpEnv.m("companyCode", "1000", "customer", f.customer, "currency", "INR", "startDate", "2026-05-01", "endDate", "2026-04-01", "frequency", "MONTHLY"),
                List.of(ErpEnv.m("description", "x", "qty", 1L, "unitPrice", 100L))), "end before start");
        Doc q = plan(f, "MONTHLY", "2026-04-01", null, null);
        Doc c = f.e.engine.transition("sd", SdExt.SUBSCRIPTION, q.number(), "cancel", Map.of("reason", "signed in error"), f.e.user);
        assertEquals("CANCELLED", c.status());
    }
}
