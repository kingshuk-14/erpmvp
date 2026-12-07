package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The procure-to-pay scenario over the real SRC, MM and Finance services (in-memory stores): requisition to payment, with the exceptions. */
class P2pScenarioTest {
    static final String INVENTORY = "140100", GRIR = "230600", AP = "220100", VARIANCE = "510500", INPUT_TAX = "170100", BANK = "160200", CONSUMPTION = "510600", INV_DIFF = "510800";

    Doc pr(P2pEnv e, String material, long qty, long estimate) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", material); l.put("qty", qty); l.put("uom", "KG"); l.put("estimatedPrice", estimate);
        return e.engine.create("mm", MmDocTypes.PR, h, List.of(l), e.buyer);
    }

    @Test void requisitionToPurchaseOrderToReceiptToInvoiceToPayment() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.chain("mm.PO", "mm.po.release");
        Doc pr = pr(e, e.steel, 100, 5_000);
        assertEquals(500_000, pr.amount());
        e.act(MmDocTypes.PR, pr.number(), "approve", e.buyer);
        Doc po = e.flows.createOrderFromRequisition(new PurchasingFlows.PoFromPr(pr.number(), e.vendor, Map.of(), "30 days"), e.buyer);
        assertEquals("DRAFT", po.status());
        assertEquals("CONVERTED", e.engine.get("mm", MmDocTypes.PR, pr.number(), e.buyer).status());
        assertEquals(500_000, po.amount());
        // the order needs release by someone else
        assertEquals("IN_APPROVAL", e.act(MmDocTypes.PO, po.number(), "release", e.buyer).status());
        assertEquals("RELEASED", e.approve("mm", MmDocTypes.PO, po.number()).status());

        // goods receipt of 60 of 100: stock and GR/IR move, nothing is payable yet
        Doc gr = e.gr(po.number(), "0001", 60);
        Doc posted = e.act(MmDocTypes.GR, gr.number(), "post", e.buyer);
        assertEquals("POSTED", posted.status());
        assertEquals(300_000, e.balance(INVENTORY));
        assertEquals(-300_000, e.balance(GRIR));
        assertEquals("PARTIALLY_RECEIVED", e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer).status());
        var st = e.stock.overview(e.steel, "1010");
        assertEquals(60_000, st.get(0).qtyMilli());
        assertEquals(300_000, st.get(0).valuePlant());

        // an invoice for more than was received is refused with a reason
        Doc tooMuch = e.iv(po.number(), "V-1", 100, 5_000, 0);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, tooMuch.number(), "post", e.buyer));
        assertTrue(ex.getMessage().contains("only 60 was received"), ex.getMessage());
        assertEquals(0, e.balance(AP));

        // invoice for the 60 received, with 18% tax printed: clean match, AP booked
        Doc iv = e.iv(po.number(), "V-2", 60, 5_000, 54_000);
        assertEquals(354_000, iv.amount());
        Doc ivPosted = e.act(MmDocTypes.IV, iv.number(), "post", e.buyer);
        assertEquals("POSTED", ivPosted.status());
        assertEquals(0, e.balance(GRIR));
        assertEquals(54_000, e.balance(INPUT_TAX));
        assertEquals(-354_000, e.balance(AP));
        assertEquals(0, e.balance(VARIANCE));
        // the same vendor invoice number cannot be entered twice
        Doc dup = e.iv(po.number(), "V-2", 40, 5_000, 0);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, dup.number(), "post", e.buyer)).getMessage().contains("duplicate"));

        // receive and invoice the rest
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 40).number(), "post", e.buyer);
        Doc iv2 = e.iv(po.number(), "V-3", 40, 5_000, 0);
        e.act(MmDocTypes.IV, iv2.number(), "post", e.buyer);
        Doc finalPo = e.engine.get("mm", MmDocTypes.PO, po.number(), e.buyer);
        assertEquals("CLOSED", finalPo.status(), "fully received and invoiced");

        // pay: the vendor's two invoices are due 30 days after 2026-11-19
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("dueUntil", "2026-12-19"); h.put("postingDate", "2026-12-19");
        Doc run = e.engine.create("fi", FiDocTypes.PAYRUN, h, null, e.finance);
        Doc proposed = e.engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "propose", Map.of(), e.finance);
        assertEquals("PROPOSED", proposed.status());
        assertEquals(554_000, proposed.amount());
        Doc paid = e.engine.transition("fi", FiDocTypes.PAYRUN, run.number(), "post", Map.of(), e.finance);
        assertEquals("POSTED", paid.status());
        assertEquals(0, e.balance(AP));
        assertEquals(-554_000, e.balance(BANK));
        assertTrue(e.fi.subledger.openItems("1000", "AP", e.vendor, true).isEmpty(), "all vendor items cleared");
        // document flow: PO -> GR, IV
        var flow = e.fi.links.flow(new com.alphaxine.alphavyne.platform.documents.api.DocumentRef("MM_PO", po.number()), 100);
        assertTrue(flow.stream().anyMatch(l -> l.target().type().equals("MM_GR")), "PO is followed by goods receipts");
        assertTrue(flow.stream().anyMatch(l -> l.target().type().equals("MM_IV")), "PO is followed by invoices");
        assertTrue(flow.stream().anyMatch(l -> l.kind().name().equals("CLEARING")), "invoices are followed by the payment through clearing");
    }

    @Test void invoiceOutsideToleranceIsBlockedAndReleasedWithApprovalThenVarianceIsPosted() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        e.config.values.put(MmConfigKeys.PRICE_TOL, 200L);   // 2%
        Doc po = e.releasedPo(e.vendor, e.steel, 100, 10_000);
        e.act(MmDocTypes.GR, e.gr(po.number(), "0001", 100).number(), "post", e.buyer);
        // +1% is within tolerance: posts, the difference goes to price variance
        Doc within = e.iv(po.number(), "A", 10, 10_100, 0);
        e.act(MmDocTypes.IV, within.number(), "post", e.buyer);
        assertEquals(1_000, e.balance(VARIANCE));
        assertEquals(-101_000, e.balance(AP));
        // +10% is outside: cannot post, can be blocked, then released
        Doc over = e.iv(po.number(), "B", 10, 11_000, 0);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.act(MmDocTypes.IV, over.number(), "post", e.buyer));
        assertTrue(ex.getMessage().contains("difference of"), ex.getMessage());
        assertEquals(0, e.fi.store.entries("1000").stream().filter(x -> "B".equals(x.reference())).count());
        Doc blocked = e.act(MmDocTypes.IV, over.number(), "park", e.buyer);
        assertEquals("BLOCKED", blocked.status());
        assertFalse(((List<?>) blocked.data().get("exceptions")).isEmpty());
        e.chain("mm.IV", "mm.iv.release");
        assertEquals("IN_APPROVAL", e.act(MmDocTypes.IV, over.number(), "release", e.buyer).status());
        assertEquals("POSTED", e.approve("mm", MmDocTypes.IV, over.number()).status());
        assertEquals(1_000 + 10_000, e.balance(VARIANCE));
        // cancel the first invoice: FI reversed, the quantity is open again
        e.engine.transition("mm", MmDocTypes.IV, within.number(), "cancel", Map.of("reason", "wrong vendor invoice"), e.buyer);
        assertEquals(10_000, e.balance(VARIANCE), "only the released invoice's variance remains");
        assertEquals(-110_000, e.balance(AP));
        Doc again = e.iv(po.number(), "A2", 10, 10_000, 0);   // the cancelled quantity can be invoiced again
        assertEquals("POSTED", e.act(MmDocTypes.IV, again.number(), "post", e.buyer).status());
    }
}
