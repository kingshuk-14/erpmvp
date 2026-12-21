package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW3b;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W3 Sales, second part (in-memory stores, a test event mapping): number ranges, the combined invoice proposal and down payment requests. */
class SdW3bTest {
    @Test void numbersComeFromTheRangeAndAMissingRangeIsRefused() {
        SdW3Test.Fix f = new SdW3Test.Fix();
        f.cfg(SdW3b.CFG_NUMBERS, true);
        f.cfg(SdW3b.CFG_NUMBER_KINDS, "ORDER");
        assertThrows(PlatformException.class, () -> f.order(f.goods, 1));
        f.e.p.numbering().ensureRange("SDR_ORDER", "1000", 2026, "SO26", 6, "Orders 1000 2026");
        assertTrue(f.order(f.goods, 1).number().startsWith("SO26"));
        Doc q = f.e.create("sd", SdDocTypes.QUOTATION, m("companyCode", "1000", "customer", f.customer, "plant", "1010", "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")));
        assertTrue(!q.number().startsWith("SO26"), "a kind that is not listed keeps its own range");
    }

    @Test void theCombinedInvoiceProposalGroupsDueDeliveriesAndCreatesNothing() {
        SdW3Test.Fix f = new SdW3Test.Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdBilling.billingGroups("1000", null, null), "off");
        f.cfg(SdW3b.CFG_COMBINE, true);
        Doc o1 = f.confirmed(f.goods, 10), o2 = f.confirmed(f.spare, 10);
        for (Doc o : List.of(o1, o2)) { Doc dl = f.delivery(o, m("soLine", 1L, "qty", 4L)); f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user); }
        long billings = f.e.p.records().of("sd").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.BILLING).limit(100)).size();
        @SuppressWarnings("unchecked") List<Map<String, Object>> one = (List<Map<String, Object>>) f.e.sdBilling.billingGroups("1000", null, null).get("groups");
        assertEquals(1, one.size(), "same customer and currency: one group");
        assertEquals(2, ((List<?>) one.get(0).get("deliveries")).size());
        f.cfg(SdW3b.CFG_SPLIT_CRITERIA, "ORDER");
        @SuppressWarnings("unchecked") List<Map<String, Object>> two = (List<Map<String, Object>>) f.e.sdBilling.billingGroups("1000", null, null).get("groups");
        assertEquals(2, two.size());
        f.cfg(SdW3b.CFG_SPLIT_CRITERIA, "COLOUR");
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdBilling.billingGroups("1000", null, null));
        assertEquals(billings, f.e.p.records().of("sd").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.BILLING).limit(100)).size(), "nothing was created");
    }

    @Test void aDownPaymentIsInvoicedOnlyWhenFinanceCanPostTheEvent() {
        SdW3Test.Fix f = new SdW3Test.Fix();
        Doc o = f.confirmed(f.goods, 10);   // 10 x 10,000
        Map<String, Object> h = m("companyCode", "1000", "customer", f.customer, "order", o.number(), "docDate", "2026-11-20", "currency", "INR", "amount", 30_000L);
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("sd", SdW3b.DOWN_PAYMENT, h, null), "off");
        f.cfg(SdW3b.CFG_DOWN_PAYMENT, true);
        f.cfg(SdW3b.CFG_DOWN_PAYMENT_MAX_BP, 5_000L);   // half the order at most: 50,000
        Doc d = f.e.create("sd", SdW3b.DOWN_PAYMENT, h, null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdW3b.DOWN_PAYMENT, Map.of("companyCode", "1000", "customer", f.customer, "order", o.number(), "docDate", "2026-11-20", "currency", "INR", "amount", 25_000L), null), "30,000 + 25,000 is over 50,000");
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("sd", SdW3b.DOWN_PAYMENT, d.number(), "invoice", f.e.user), "no event configured");
        f.cfg(SdW3b.CFG_DOWN_PAYMENT_EVENT, "SD_DOWN_PAYMENT");
        long ledger = f.e.ledgerNet.getAsLong();
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("sd", SdW3b.DOWN_PAYMENT, d.number(), "invoice", f.e.user), "Finance does not know the event");
        assertEquals(ledger, f.e.ledgerNet.getAsLong());
        f.e.events.mapped.add("SD_DOWN_PAYMENT");
        Doc done = f.e.act("sd", SdW3b.DOWN_PAYMENT, d.number(), "invoice", f.e.user);
        assertEquals("INVOICED", done.status());
        assertNotNull(Data.str(done.data(), "financeDocument"));
        assertEquals(30_000L, f.e.events.posted.get(0).items().get(0).amount());
        assertEquals("REVERSED", f.e.engine.transition("sd", SdW3b.DOWN_PAYMENT, d.number(), "reverse", m("reason", "Customer cancelled"), f.e.user).status());
        assertEquals(1, f.e.events.reversed.size());
    }
}
