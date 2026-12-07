package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-002 depth: payment blocks, minimum payment amount and vendor-statement reconciliation (real purchase-to-pay flow, in-memory stores). */
class PaymentRunDepthTest {
    static final class F {
        final ErpEnv e = ErpEnv.inMemory();
        final String vendor = e.partner("VENDOR"), goods;
        final String po;
        F() {
            e.p.config().values.put("fi.ap.payment_terms_days", 30L);
            goods = e.material("Widget", "EA");
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc p = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", goods, "qty", 30L, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, p.number(), "release", e.user);
            po = p.number();
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po, "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 30L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        }

        Doc invoice(String no, long qty) {
            Doc iv = e.create("mm", MmDocTypes.IV, ErpEnv.m("companyCode", "1000", "po", po, "vendor", vendor, "invoiceNumber", no, "invoiceDate", "2026-11-19", "docDate", "2026-11-19", "currency", "INR", "grossAmount", qty * 1_000L),
                    List.of(ErpEnv.m("poLine", 1L, "qty", qty, "unitPrice", 1_000L)));
            return e.act("mm", MmDocTypes.IV, iv.number(), "post", e.user);
        }

        Doc run() {
            Doc r = e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
            return e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", e.user);
        }

        Doc stmt(String text) {
            Doc s = e.create("fi", FiDocTypes.VENDSTMT, ErpEnv.m("companyCode", "1000", "vendor", vendor, "statementDate", "2026-12-31", "currency", "INR", "statementText", text), null);
            return e.act("fi", FiDocTypes.VENDSTMT, s.number(), "compare", e.user);
        }
    }

    @Test
    void aPaymentBlockKeepsTheVendorOutOfTheRunAndALateBlockStopsPosting() {
        F f = new F();
        f.invoice("V-1", 10);
        Doc ok = f.run();
        assertEquals("PROPOSED", ok.status());
        // block the vendor after the proposal: posting is refused with the reason
        f.e.refs.create("fi", FiDocTypes.VENDOR_BLOCK, new ReferenceService.Change(f.vendor, true, Map.of("reason", "Disputed delivery")), f.e.user);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.act("fi", FiDocTypes.PAYRUN, ok.number(), "post", f.e.user)).getMessage().contains("Disputed delivery"));
        // a new proposal has nothing to pay and says why
        Doc r = f.e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
        String msg = assertThrows(PlatformException.Invalid.class, () -> f.e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", f.e.user)).getMessage();
        assertTrue(msg.contains("Nothing to pay") && msg.contains("Skipped"), msg);
        // lifting the block (inactive) makes the vendor payable again
        f.e.refs.update("fi", FiDocTypes.VENDOR_BLOCK, f.vendor, new ReferenceService.Change(f.vendor, false, Map.of("reason", "Disputed delivery")), f.e.user);
        assertEquals("PROPOSED", f.e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", f.e.user).status());
    }

    @Test
    void vendorsBelowTheMinimumPaymentAreSkippedWithAReason() {
        F f = new F();
        f.invoice("V-1", 5);   // 5,000 minor units
        f.e.p.config().values.put("fi.ap.min_payment_amount", 10_000L);
        Doc r = f.e.create("fi", FiDocTypes.PAYRUN, ErpEnv.m("companyCode", "1000", "dueUntil", "2026-12-19", "postingDate", "2026-12-19"), null);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", f.e.user)).getMessage().contains("Nothing to pay"));
        f.e.p.config().values.put("fi.ap.min_payment_amount", 5_000L);
        assertEquals(5_000L, f.e.act("fi", FiDocTypes.PAYRUN, r.number(), "propose", f.e.user).amount(), "net equal to the minimum is paid");
    }

    @Test
    @SuppressWarnings("unchecked")
    void vendorStatementReconciliationExplainsEveryDifference() {
        F f = new F();
        f.invoice("V-1", 10);    // 10,000
        f.invoice("V-2", 8);     //  8,000
        f.invoice("V-3", 6);     //  6,000 (the vendor forgot it)
        // pay V-1 and V-2 in a run, so they are cleared in our books
        Doc run = f.run();
        f.e.act("fi", FiDocTypes.PAYRUN, run.number(), "post", f.e.user);
        f.invoice("V-4", 4);     //  4,000 still open here
        // the vendor still shows V-1 (payment not allocated), shows V-4 with a different amount, an unknown document X-9, and does not list V-3? V-3 was paid with V-1/V-2
        Doc s = f.stmt("V-1,2026-11-19,100.00\nV-4,2026-11-19,45.00\nX-9,2026-11-20,12.00");
        Map<String, Object> sum = (Map<String, Object>) s.data().get("summary");
        assertEquals(1L, Data.lng(sum, "clearedInBooks"));
        assertEquals(1L, Data.lng(sum, "amountDiffers"));
        assertEquals(1L, Data.lng(sum, "notInBooks"));
        assertEquals(0L, Data.lng(sum, "notOnStatement"));
        assertEquals(10_000L + 4_500L + 1_200L, Data.lng(sum, "statementTotal"));
        assertEquals(4_000L, Data.lng(sum, "bookOpenTotal"));
        assertEquals(0L, Data.lng(sum, "unexplained"), "every difference falls into exactly one category");
        List<Map<String, Object>> res = (List<Map<String, Object>>) s.data().get("results");
        assertEquals("CLEARED_IN_BOOKS", res.get(0).get("result"));
        assertEquals("AMOUNT_DIFFERS", res.get(1).get("result"));
        assertEquals(500L, Data.lng(res.get(1), "difference"));
        assertEquals("NOT_IN_BOOKS", res.get(2).get("result"));
        // a second statement where the vendor lists only V-4 correctly: V-4 matches, nothing else is open
        Doc ok = f.stmt("V-4,2026-11-19,40.00");
        Map<String, Object> sum2 = (Map<String, Object>) ok.data().get("summary");
        assertEquals(1L, Data.lng(sum2, "matched"));
        assertEquals(0L, Data.lng(sum2, "difference"));
        assertEquals("CLOSED", f.e.act("fi", FiDocTypes.VENDSTMT, ok.number(), "close", f.e.user).status());
        // an unpaid item the vendor does not list shows on our side
        Doc missing = f.stmt("V-9,2026-11-19,1.00");
        Map<String, Object> sum3 = (Map<String, Object>) missing.data().get("summary");
        assertEquals(1L, Data.lng(sum3, "notOnStatement"));
        assertEquals(0L, Data.lng(sum3, "unexplained"));
        // malformed rows and duplicate references are refused
        assertThrows(PlatformException.Invalid.class, () -> f.stmt("V-4,19/11/2026,40.00"));
        assertThrows(PlatformException.Invalid.class, () -> f.stmt("V-4,2026-11-19,40.00\nV-4,2026-11-19,40.00"));
    }

    @Test
    void anInvoiceBlockKeepsOnlyThatInvoiceOutOfTheRunAndALateBlockStopsPosting() {
        F f = new F();
        f.invoice("V-1", 10);
        f.invoice("V-2", 5);
        var items = f.e.p.subledger().openItems("1000", "AP", f.vendor, true);
        assertEquals(2, items.size());
        String blocked = items.get(0).entryNumber().replace('/', '-');
        long blockedAmount = items.get(0).residualTxn(), other = items.get(1).residualTxn();
        Doc before = f.run();
        assertEquals(blockedAmount + other, before.amount());
        f.e.refs.create("fi", FiDocTypes.INVOICE_BLOCK, new ReferenceService.Change(blocked, true, Map.of("reason", "Price query")), f.e.user);
        // the earlier proposal can no longer post
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.e.act("fi", FiDocTypes.PAYRUN, before.number(), "post", f.e.user)).getMessage().contains("Price query"));
        // a new proposal pays only the unblocked invoice and lists the blocked one with its reason
        Doc r = f.run();
        assertEquals(other, r.amount());
        assertTrue(String.valueOf(r.data().get("skipped")).contains("Price query"), String.valueOf(r.data().get("skipped")));
        // lifting the block puts the invoice back
        f.e.refs.update("fi", FiDocTypes.INVOICE_BLOCK, blocked, new ReferenceService.Change(blocked, false, Map.of("reason", "Price query")), f.e.user);
        assertEquals(blockedAmount + other, f.run().amount());
    }
}
