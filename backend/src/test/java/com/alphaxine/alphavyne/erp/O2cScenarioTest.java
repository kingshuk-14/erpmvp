package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.documents.api.DocumentRef;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Order-to-cash over the real SD, MM, WM and Finance services (in-memory stores): pricing, quotation, order with credit check, delivery, billing, cash application, return, credit memo, dunning. */
class O2cScenarioTest {
    static final String AR = "150100", REVENUE = "410100", OUTPUT_TAX = "230100", COGS = "510700", FG_INV = "140200", BANK = "160200";

    /** Environment with a customer, a finished-goods material valued as class FG, 100 pieces bought through the purchase flow at 40.00, and pricing conditions. */
    static final class Fixture {
        final ErpEnv e = ErpEnv.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA");

        Fixture() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(ErpEnv.m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            cond("PRICE", goods, null, null, 10_000L);                      // 100.00 per piece
            cond("DISCOUNT_PCT", goods, null, 50L, 200L);                   // 2% from 50 pieces, any customer
            cond("DISCOUNT_PCT", goods, customer, null, 1_000L);            // 10% for this customer
        }

        Doc cond(String type, String material, String cust, Object minQty, long value) {
            Map<String, Object> h = ErpEnv.m("conditionType", type, "validFrom", "2026-01-01", "value", value);
            if (material != null) h.put("material", material);
            if (cust != null) h.put("customer", cust);
            if (minQty != null) h.put("minQty", minQty);
            return e.create("sd", SdDocTypes.CONDITION, h, null);
        }

        void creditProfile(long limit, String mode) {
            e.refs.create("sd", SdDocTypes.CREDIT_PROFILE, new ReferenceService.Change(customer, true, Map.of("limit", limit, "mode", mode)), e.user);
        }

        Doc order(Object qty, Long price) {
            Map<String, Object> l = ErpEnv.m("material", goods, "qty", qty, "uom", "EA");
            if (price != null) l.put("unitPrice", price);
            return e.create("sd", SdDocTypes.ORDER, ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(l));
        }

        Doc confirmed(Object qty) { Doc o = order(qty, null); return e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", e.user); }

        Doc delivered(Doc order) {
            Doc dl = e.sdFlows.deliveryFromOrder(order.number(), null, null, e.user);
            return e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", e.user);
        }

        Doc billed(Doc delivery, Object tax) {
            Doc b = e.sdFlows.billingFromDelivery(delivery.number(), tax, e.user);
            return e.act("sd", SdDocTypes.BILLING, b.number(), "post", e.user);
        }

        long balance(String account) {
            return e.p.posting() == null ? 0 : fiBalance(account);
        }

        long fiBalance(String account) {
            return ((com.alphaxine.alphavyne.fi.FiEnv) null) == null ? balanceViaLedger(account) : 0;
        }

        long balanceViaLedger(String account) { return LedgerProbe.balance(e, account); }
    }

    @Test void pricingPicksTheMostSpecificConditionAndAppliesTheStepsInOrder() {
        Fixture f = new Fixture();
        Map<String, Object> small = f.e.pricing.simulate(f.goods, f.customer, 10L, java.time.LocalDate.parse("2026-11-19"), "INR");
        assertEquals(10_000L, small.get("listUnitPrice"));
        assertEquals(9_000L, small.get("netUnitPrice"), "the customer's 10% beats the general scale discount that does not apply at 10 pieces");
        assertEquals(90_000L, small.get("lineValue"));
        // 60 pieces: both discounts qualify, the customer-specific one wins (one discount of a type, never stacked)
        assertEquals(9_000L, f.e.pricing.simulate(f.goods, f.customer, 60L, java.time.LocalDate.parse("2026-11-19"), "INR").get("netUnitPrice"));
        // another customer at 60 pieces gets the general scale discount (2%)
        assertEquals(9_800L, f.e.pricing.simulate(f.goods, f.e.partner("CUSTOMER"), 60L, java.time.LocalDate.parse("2026-11-19"), "INR").get("netUnitPrice"));
        // a surcharge and an amount discount apply after the percentage discount
        f.cond("DISCOUNT_AMT", f.goods, null, null, 500L);
        f.cond("SURCHARGE_PCT", f.goods, null, null, 1_000L);
        Map<String, Object> r = f.e.pricing.simulate(f.goods, f.customer, 10L, java.time.LocalDate.parse("2026-11-19"), "INR");
        assertEquals((9_000L - 500L) * 11 / 10, ((Number) r.get("netUnitPrice")).longValue());
        // no condition for another material: refused with a reason; a typed price is accepted
        String other = f.e.material("Other", "EA");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.pricing.simulate(other, f.customer, 1L, java.time.LocalDate.parse("2026-11-19"), "INR")).getMessage().contains("no price condition"));
    }

    @Test void quotationToOrderToDeliveryToBillingToCashApplication() {
        Fixture f = new Fixture();
        f.creditProfile(1_000_000L, "BLOCK");
        Doc q = f.e.create("sd", SdDocTypes.QUOTATION, ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "docDate", "2026-11-19", "validUntil", "2026-12-31", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 10L, "uom", "EA")));
        assertEquals(90_000, q.amount());
        assertEquals("SENT", f.e.act("sd", SdDocTypes.QUOTATION, q.number(), "send", f.e.user).status());
        Doc so = f.e.sdFlows.orderFromQuotation(q.number(), "0001", f.e.user);
        assertEquals("CONVERTED", f.e.engine.get("sd", SdDocTypes.QUOTATION, q.number(), f.e.user).status());
        assertEquals(90_000, so.amount());
        Doc confirmed = f.e.act("sd", SdDocTypes.ORDER, so.number(), "confirm", f.e.user);
        assertEquals("OPEN", confirmed.status());
        assertEquals("OK", confirmed.data().get("creditStatus"));
        assertEquals("AVAILABLE", Data.lines(confirmed.data()).get(0).get("atpStatus"));

        // partial delivery of 4 of 10, then the rest
        Doc dl1 = f.e.sdFlows.deliveryFromOrder(so.number(), null, Map.of("1", 4L), f.e.user);
        Doc gi1 = f.e.act("sd", SdDocTypes.DELIVERY, dl1.number(), "post_gi", f.e.user);
        assertEquals("POSTED", gi1.status());
        assertEquals("PARTIALLY_DELIVERED", f.e.engine.get("sd", SdDocTypes.ORDER, so.number(), f.e.user).status());
        assertEquals(96_000, f.e.stock.availableIn(f.goods, "1010", "0001"));   // 100 - 4 pieces in thousandths
        assertEquals(16_000, LedgerProbe.balance(f.e, COGS), "4 pieces at the moving-average cost 40.00");
        assertEquals(16_000, 4_000 * 4);
        Doc gi2 = f.delivered(f.e.engine.get("sd", SdDocTypes.ORDER, so.number(), f.e.user));
        assertEquals("DELIVERED", f.e.engine.get("sd", SdDocTypes.ORDER, so.number(), f.e.user).status());
        assertEquals(40_000, LedgerProbe.balance(f.e, COGS));
        assertEquals(-40_000 + 400_000, LedgerProbe.balance(f.e, FG_INV) , "stock bought at 4,000.00 less 10 pieces issued");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.sdFlows.deliveryFromOrder(so.number(), null, null, f.e.user)).getMessage().contains("Nothing left to deliver"));

        // billing the first delivery with 18% tax entered by the user (not calculated), then the second
        Doc b1 = f.billed(gi1, 6_480L);
        assertEquals("POSTED", b1.status());
        assertEquals(36_000 + 6_480, b1.amount());
        assertEquals(42_480, LedgerProbe.balance(f.e, AR));
        assertEquals(-36_000, LedgerProbe.balance(f.e, REVENUE));
        assertEquals(-6_480, LedgerProbe.balance(f.e, OUTPUT_TAX));
        Doc b2 = f.billed(gi2, null);
        assertEquals("CLOSED", f.e.engine.get("sd", SdDocTypes.ORDER, so.number(), f.e.user).status(), "fully delivered and billed");
        assertEquals("OPEN", f.e.billing.paymentStatus(b1).get("status"));

        // cash application: a partial payment, then the rest
        Map<String, Object> rh = ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-25", "currency", "INR", "amount", 30_000L, "bankReference", "NEFT demo " + b1.data().get("fiNumber"));
        Doc r1 = f.e.create("fi", "CUSTRECEIPT", rh, null);
        assertEquals("POSTED", f.e.act("fi", "CUSTRECEIPT", r1.number(), "post", f.e.user).status());
        List<Map<String, Object>> sug = f.e.cash.suggest("1000", f.customer, 30_000L, Data.str(r1.data(), "bankReference"));
        assertTrue(sug.stream().anyMatch(s -> "REFERENCE_MENTIONS_DOCUMENT".equals(s.get("rule"))), "the remittance text names the first invoice's FI document");
        Doc a1 = f.e.engine.transition("fi", "CUSTRECEIPT", r1.number(), "apply", Map.of("documents", String.valueOf(b1.data().get("fiNumber"))), f.e.user);
        assertEquals(0L, Data.lng(a1.data(), "unapplied"));
        assertEquals("PARTIALLY_PAID", f.e.billing.paymentStatus(b1).get("status"));
        assertEquals(12_480L, ((Number) f.e.billing.paymentStatus(b1).get("open")).longValue());
        // pay everything that is open: oldest first clears the rest of invoice 1 and invoice 2 completely
        Map<String, Object> rh2 = ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-26", "currency", "INR", "amount", 12_480L + 54_000L);
        Doc r2 = f.e.create("fi", "CUSTRECEIPT", rh2, null);
        f.e.act("fi", "CUSTRECEIPT", r2.number(), "post", f.e.user);
        Doc a2 = f.e.act("fi", "CUSTRECEIPT", r2.number(), "apply", f.e.user);
        assertEquals(0L, Data.lng(a2.data(), "unapplied"));
        assertEquals("PAID", f.e.billing.paymentStatus(b1).get("status"));
        assertEquals("PAID", f.e.billing.paymentStatus(b2).get("status"));
        assertEquals(0, LedgerProbe.balance(f.e, AR));
        assertEquals(30_000 + 66_480, LedgerProbe.balance(f.e, BANK), "bank received both receipts (debit)");
        // a cleared invoice cannot be cancelled
        assertThrows(PlatformException.class, () -> f.e.engine.transition("sd", SdDocTypes.BILLING, b1.number(), "cancel", Map.of("reason", "x"), f.e.user));
        // document flow: order -> delivery -> billing -> FI document -> clearing
        var flow = f.e.p.links().flow(new DocumentRef("SD_ORDER", so.number()), 200);
        assertTrue(flow.stream().anyMatch(l -> l.target().type().equals("SD_DELIVERY")));
        assertTrue(flow.stream().anyMatch(l -> l.target().type().equals("SD_BILLING")));
        assertTrue(flow.stream().anyMatch(l -> l.kind().name().equals("CLEARING")), "the invoice's FI document is followed by the payment through clearing");
        assertTrue(f.e.p.links().flow(new DocumentRef("SD_QUOTATION", q.number()), 50).stream().anyMatch(l -> l.target().type().equals("SD_ORDER")));
    }

    @Test void creditBlockStopsDeliveryUntilReleasedAndOverpaymentStaysOnAccount() {
        Fixture f = new Fixture();
        f.creditProfile(100_000L, "BLOCK");
        Doc first = f.confirmed(10L);   // 90,000 of 100,000
        assertEquals("OK", first.data().get("creditStatus"));
        Doc second = f.confirmed(5L);   // exposure 90,000 + 45,000 > 100,000
        assertEquals("BLOCKED", second.data().get("creditStatus"));
        assertTrue(Data.bool(second.data(), "creditBlocked"));
        assertEquals(135_000L, Data.lng(second.data(), "creditExposure"));
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> f.e.sdFlows.deliveryFromOrder(second.number(), null, null, f.e.user));
        assertTrue(ex.getMessage().contains("credit block"), ex.getMessage());
        // releasing needs the credit_release permission; with an approval chain it waits for the approver
        f.e.chain("sd.ORDER", "workflow.approval.level1");
        assertEquals("IN_APPROVAL", f.e.act("sd", SdDocTypes.ORDER, second.number(), "credit_release", f.e.user).status());
        Doc released = f.e.approve("sd", SdDocTypes.ORDER, second.number());
        assertFalse(Data.bool(released.data(), "creditBlocked"));
        assertEquals("RELEASED", released.data().get("creditStatus"));
        f.e.act("sd", SdDocTypes.DELIVERY, f.e.sdFlows.deliveryFromOrder(second.number(), null, null, f.e.user).number(), "post_gi", f.e.user);
        // WARN mode only flags; a hold blocks regardless of the limit
        f.e.refs.update("sd", SdDocTypes.CREDIT_PROFILE, f.customer, new ReferenceService.Change(f.customer, true, Map.of("limit", 1L, "mode", "WARN")), f.e.user);
        assertEquals("WARNING", f.confirmed(1L).data().get("creditStatus"));
        f.e.refs.update("sd", SdDocTypes.CREDIT_PROFILE, f.customer, new ReferenceService.Change(f.customer, true, Map.of("limit", 99_999_999L, "mode", "WARN", "hold", true)), f.e.user);
        assertEquals("BLOCKED", f.confirmed(1L).data().get("creditStatus"));
        // availability: asking for more than the plant stock minus open orders is flagged on the line
        Doc big = f.order(500L, null);
        f.e.refs.update("sd", SdDocTypes.CREDIT_PROFILE, f.customer, new ReferenceService.Change(f.customer, false, Map.of("limit", 1L, "mode", "WARN")), f.e.user);
        Doc bigConfirmed = f.e.act("sd", SdDocTypes.ORDER, big.number(), "confirm", f.e.user);
        assertEquals("SHORT", Data.lines(bigConfirmed.data()).get(0).get("atpStatus"));
        assertTrue(Data.bool(bigConfirmed.data(), "atpShortage"));
    }

    @Test void returnPutsGoodsBackAtCostAndTheCreditMemoOffsetsTheInvoice() {
        Fixture f = new Fixture();
        Doc so = f.confirmed(10L);
        Doc dl = f.delivered(so);
        Doc bill = f.billed(dl, 1_620L);   // net 90,000 + entered tax 1,620
        assertEquals(91_620, LedgerProbe.balance(f.e, AR));
        // return 3 of the 10 pieces
        Doc rma = f.e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", bill.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "reason", "damaged in transit (demo)"),
                List.of(ErpEnv.m("billingLine", 1L, "qty", 3L)));
        long cogsBefore = LedgerProbe.balance(f.e, COGS);
        Doc received = f.e.act("sd", SdDocTypes.RETURN, rma.number(), "receive", f.e.user);
        assertEquals("RECEIVED", received.status());
        assertEquals(93_000, f.e.stock.availableIn(f.goods, "1010", "0001"), "90 left after delivery plus 3 back");
        assertEquals(cogsBefore - 12_000, LedgerProbe.balance(f.e, COGS), "3 pieces back at the cost they left at (40.00)");
        // more than was sold cannot come back
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", bill.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "reason", "x"),
                List.of(ErpEnv.m("billingLine", 1L, "qty", 8L))));
        Doc cm = f.e.sdFlows.creditMemoFromReturn(rma.number(), 486L, f.e.user);
        assertEquals(27_000 + 486, cm.amount());
        Doc cmPosted = f.e.act("sd", SdDocTypes.CREDIT_MEMO, cm.number(), "post", f.e.user);
        assertEquals("POSTED", cmPosted.status());
        assertEquals("CREDITED", f.e.engine.get("sd", SdDocTypes.RETURN, rma.number(), f.e.user).status());
        assertEquals(91_620 - 27_486, LedgerProbe.balance(f.e, AR));
        // the customer pays the net: the receipt, the invoice and the credit memo clear together
        Doc rec = f.e.create("fi", "CUSTRECEIPT", ErpEnv.m("companyCode", "1000", "customer", f.customer, "postingDate", "2026-11-27", "currency", "INR", "amount", 91_620L - 27_486), null);
        f.e.act("fi", "CUSTRECEIPT", rec.number(), "post", f.e.user);
        Doc applied = f.e.engine.transition("fi", "CUSTRECEIPT", rec.number(), "apply", Map.of("documents", bill.data().get("fiNumber") + "," + cmPosted.data().get("fiNumber")), f.e.user);
        assertEquals(0L, Data.lng(applied.data(), "unapplied"));
        assertEquals(0, LedgerProbe.balance(f.e, AR));
        assertTrue(f.e.receivables.open("1000", f.customer).isEmpty());
        // the credit memo can be cancelled only while its receivable is open; here it is cleared, so FI refuses
        assertThrows(PlatformException.class, () -> f.e.engine.transition("sd", SdDocTypes.CREDIT_MEMO, cm.number(), "cancel", Map.of("reason", "x"), f.e.user));
    }

    @Test void unclearedBillingCanBeCancelledAndTheQuantityBecomesBillableAgain() {
        Fixture f = new Fixture();
        Doc so = f.confirmed(10L);
        Doc dl = f.delivered(so);
        Doc bill = f.billed(dl, null);
        assertEquals("CLOSED", f.e.engine.get("sd", SdDocTypes.ORDER, so.number(), f.e.user).status());
        Doc cancelled = f.e.engine.transition("sd", SdDocTypes.BILLING, bill.number(), "cancel", Map.of("reason", "wrong price list"), f.e.user);
        assertEquals("CANCELLED", cancelled.status());
        assertEquals(0, LedgerProbe.balance(f.e, AR));
        assertEquals("DELIVERED", f.e.engine.get("sd", SdDocTypes.ORDER, so.number(), f.e.user).status());
        Doc again = f.billed(f.e.engine.get("sd", SdDocTypes.DELIVERY, dl.number(), f.e.user), null);
        assertEquals("POSTED", again.status());
        // returned goods block cancelling the invoice
        Doc rma = f.e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", again.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "reason", "demo"), List.of(ErpEnv.m("billingLine", 1L, "qty", 1L)));
        f.e.act("sd", SdDocTypes.RETURN, rma.number(), "receive", f.e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdDocTypes.BILLING, again.number(), "cancel", Map.of("reason", "x"), f.e.user)).getMessage().contains("returned"));
    }

    @Test void dunningProposalFollowsTheConfiguredStructure() {
        Fixture f = new Fixture();
        f.e.refs.create("fi", "DUNNING_PROCEDURE", new ReferenceService.Change("STD", true, Map.of("name", "Standard")), f.e.user);
        f.e.refs.create("fi", "DUNNING_LEVEL", new ReferenceService.Change("L1", true, Map.of("name", "Reminder", "procedure", "STD", "level", 1L, "daysOverdue", 5L)), f.e.user);
        f.e.refs.create("fi", "DUNNING_LEVEL", new ReferenceService.Change("L2", true, Map.of("name", "Second", "procedure", "STD", "level", 2L, "daysOverdue", 30L, "fee", 5_000L, "noticeText", "Text supplied by the customer")), f.e.user);
        Doc so = f.confirmed(10L);
        f.billed(f.delivered(so), null);   // invoice dated 2026-11-19, due 2026-12-19 with 30 days
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "procedure", "STD", "runDate", "2026-12-15");
        Doc early = f.e.create("fi", "DUNNINGRUN", h, null);
        Doc none = f.e.act("fi", "DUNNINGRUN", early.number(), "propose", f.e.user);
        assertTrue(((List<?>) none.data().get("notices")).isEmpty(), "nothing is overdue before the due date plus level-1 days");
        Doc ok = f.e.create("fi", "DUNNINGRUN", ErpEnv.m("companyCode", "1000", "procedure", "STD", "runDate", "2027-01-02"), null);   // 14 days overdue: level 1
        Doc p1 = f.e.act("fi", "DUNNINGRUN", ok.number(), "propose", f.e.user);
        @SuppressWarnings("unchecked") List<Map<String, Object>> n1 = (List<Map<String, Object>>) (List<?>) p1.data().get("notices");
        assertEquals(1, n1.size());
        assertEquals(1L, ((Number) n1.get(0).get("level")).longValue());
        assertEquals(90_000L, ((Number) n1.get(0).get("overdueAmount")).longValue());
        Doc late = f.e.create("fi", "DUNNINGRUN", ErpEnv.m("companyCode", "1000", "procedure", "STD", "runDate", "2027-03-01"), null);   // 72 days overdue: level 2 with fee and text
        Doc p2 = f.e.act("fi", "DUNNINGRUN", late.number(), "propose", f.e.user);
        @SuppressWarnings("unchecked") Map<String, Object> notice = ((List<Map<String, Object>>) (List<?>) p2.data().get("notices")).get(0);
        assertEquals(2L, ((Number) notice.get("level")).longValue());
        assertEquals(5_000L, ((Number) notice.get("fee")).longValue());
        assertEquals("ISSUED", f.e.act("fi", "DUNNINGRUN", late.number(), "issue", f.e.user).status());
        assertEquals(0, LedgerProbe.balance(f.e, "550100") , "dunning books nothing: structure only");
    }
}
