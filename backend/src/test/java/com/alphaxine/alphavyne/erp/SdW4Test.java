package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import com.alphaxine.alphavyne.sd.api.SdW2;
import com.alphaxine.alphavyne.sd.api.SdW3;
import com.alphaxine.alphavyne.sd.api.SdW4;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W4 Sales over the real services (in-memory stores): customer defaults, item categories, delivery rules and proposal, paperwork, profitability, billing dimensions. Every switch off = wave W3. */
class SdW4Test {
    static final class Fix {
        final CommercialW4Env e = CommercialW4Env.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA"), licence = e.material("Licence", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            for (String mt : new String[] {goods, licence}) e.create("mm", MmDocTypes.MATPLANT, m("material", mt, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", licence, "validFrom", "2026-01-01", "value", 50_000L), null);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("sd", kind, new Change(code, true, data), e.user); }

        Map<String, Object> hdr(Map<String, Object> extra) {
            Map<String, Object> h = m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
            h.putAll(extra);
            return h;
        }

        @SafeVarargs final Doc order(Map<String, Object> extra, Map<String, Object>... lines) { return e.create("sd", SdDocTypes.ORDER, hdr(extra), List.of(lines)); }

        Doc confirm(Doc o) { return e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", e.user); }

        @SafeVarargs final Doc delivery(Doc order, Map<String, Object>... lines) { return e.create("sd", SdDocTypes.DELIVERY, m("companyCode", "1000", "salesOrder", order.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20"), List.of(lines)); }

        long stockOf(String material) { return e.stock.available(material, "1010"); }
    }

    @Test void everySwitchOffBehavesLikeWaveW3() {
        Fix f = new Fix();
        f.ref(SdW4.ITEM_CATEGORY, "FREE", m("name", "Free", "behaviour", "FREE_OF_CHARGE"));
        f.ref(SdW1.CUSTOMER_SALES, f.customer, m("shippingCondition", "EXPRESS", "deliveryPriority", 1L));
        Doc o = f.order(Map.of(), m("material", f.goods, "qty", 5L, "uom", "EA", "itemCategory", "FREE"));
        assertEquals(50_000L, o.amount(), "item categories off: priced as before");
        assertNull(Data.str(o.data(), "shippingCondition"));
        assertNull(Data.lines(o.data()).get(0).get("categoryBehaviour"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdW4.deliveryProposal("1000", null, null));
        Doc offDl = f.delivery(f.confirm(f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA"))), m("soLine", 1L, "qty", 1L));
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdOut.packingListPdf(offDl.number()));
        assertThrows(PlatformException.Conflict.class, () -> f.e.sdW4.profitability("1000", List.of("CUSTOMER"), null, null, "INR"));
    }

    @Test void customerDefaultsFillBlankFieldsOnly() {
        Fix f = new Fix();
        f.ref(SdW1.CUSTOMER_SALES, f.customer, m("shippingCondition", "EXPRESS", "deliveryPriority", 2L));
        f.cfg(SdW4.CFG_CUSTOMER_DEFAULTS, true);
        Doc o = f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA"));
        assertEquals("EXPRESS", Data.str(o.data(), "shippingCondition"));
        assertEquals(2L, Data.lng(o.data(), "deliveryPriority"));
        Doc typed = f.order(Map.of("shippingCondition", "ROAD"), m("material", f.goods, "qty", 1L, "uom", "EA"));
        assertEquals("ROAD", Data.str(typed.data(), "shippingCondition"), "a typed value is kept");
    }

    @Test void freeOfChargeAndNonStockLines() {
        Fix f = new Fix();
        f.ref(SdW4.ITEM_CATEGORY, "FREE", m("name", "Free", "behaviour", "FREE_OF_CHARGE"));
        f.ref(SdW4.ITEM_CATEGORY, "SERV", m("name", "Service", "behaviour", "NON_STOCK"));
        f.ref(SdW1.MATSALES, f.licence, m("itemCategoryGroup", "SERV"));
        f.cfg(SdW4.CFG_ITEM_CATEGORIES, true);
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "itemCategory", "NOPE")));
        Doc o = f.order(Map.of(), m("material", f.goods, "qty", 2L, "uom", "EA"), m("material", f.goods, "qty", 3L, "uom", "EA", "itemCategory", "FREE"), m("material", f.licence, "qty", 1L, "uom", "EA"));
        assertEquals(20_000L + 50_000L, o.amount(), "the free line is worth nothing");
        assertEquals(0L, Data.lng(Data.lines(o.data()).get(1), "netAmount"));
        assertEquals(30_000L, Data.lng(Data.lines(o.data()).get(1), "freeValue"));
        long before = f.stockOf(f.goods);
        Doc c = f.confirm(o);
        Doc dl = f.delivery(c, m("soLine", 1L, "qty", 2L), m("soLine", 2L, "qty", 3L), m("soLine", 3L, "qty", 1L));
        long ledger = f.e.ledgerNet.getAsLong();
        Doc posted = f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        assertEquals("POSTED", posted.status());
        assertEquals(before - 5_000, f.stockOf(f.goods), "goods leave stock, free of charge too");
        assertEquals(0L, Data.lng(Data.lines(posted.data()).get(2), "costValue"), "the licence never touches stock");
        assertTrue(Data.bool(Data.lines(posted.data()).get(2), "nonStock"));
        assertEquals(ledger, f.e.ledgerNet.getAsLong(), "the ledger stays balanced");
        assertEquals("REVERSED", f.e.engine.transition("sd", SdDocTypes.DELIVERY, dl.number(), "reverse_gi", m("reason", "test"), f.e.user).status());
        assertEquals(before, f.stockOf(f.goods));
    }

    @Test void deliveryRulesPerMaterialAndCustomer() {
        Fix f = new Fix();
        f.cfg(SdW4.CFG_DELIVERY_RULES, true);
        Doc o = f.confirm(f.order(Map.of(), m("material", f.goods, "qty", 10L, "uom", "EA")));
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o, m("soLine", 1L, "qty", 11L)), "no tolerance: refused");
        f.ref(SdW1.CUSTOMER_SALES, f.customer, m("overToleranceBp", 1_000L));
        assertEquals(10L + 1L, Data.lng(Data.lines(f.delivery(o, m("soLine", 1L, "qty", 11L)).data()).get(0), "qtyMilli") / 1000, "10 percent over for the customer");
        assertThrows(PlatformException.Invalid.class, () -> f.delivery(o, m("soLine", 1L, "qty", 12L)));
        f.ref(SdW1.MATSALES, f.goods, m("overToleranceBp", 2_000L));
        f.delivery(o, m("soLine", 1L, "qty", 12L));   // the material's 20 percent wins
        f.ref(SdW1.CUSTOMER_SALES, "OTHER", m("partialDelivery", "COMPLETE"));
        assertTrue(f.e.sdW4.completeOnly("1000", "OTHER"));
        assertFalse(f.e.sdW4.completeOnly("1000", f.customer));
    }

    @Test void deliveryProposalGroupsAndCreatesNothing() {
        Fix f = new Fix();
        f.cfg(SdW4.CFG_DELIVERY_PROPOSAL, true);
        f.ref(SdW1.CUSTOMER_SALES, f.customer, m("orderCombination", true));
        f.confirm(f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA")));
        f.confirm(f.order(Map.of(), m("material", f.goods, "qty", 2L, "uom", "EA")));
        Map<String, Object> p = f.e.sdW4.deliveryProposal("1000", null, LocalDate.parse("2026-12-31"));
        assertEquals(1, ((List<?>) p.get("groups")).size(), "combined");
        assertEquals(2L, p.get("lines"));
        assertEquals(0, ((List<?>) f.e.sdW4.deliveryProposal("1000", "9999", null).get("groups")).size(), "another plant");
    }

    @Test void paperworkAndProfitability() {
        Fix f = new Fix();
        Doc o = f.confirm(f.order(Map.of(), m("material", f.goods, "qty", 4L, "uom", "EA")));
        Doc dl = f.delivery(o, m("soLine", 1L, "qty", 4L));
        f.cfg(SdW4.CFG_PAPERWORK, true);
        byte[] pl = f.e.sdOut.packingListPdf(dl.number()), lb = f.e.sdOut.labelsPdf(dl.number());
        assertTrue(pl.length > 200 && lb.length > 200);
        assertTrue(new String(pl, java.nio.charset.StandardCharsets.ISO_8859_1).startsWith("%PDF"));
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        Doc bl = f.e.create("sd", SdDocTypes.BILLING, m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-21"), List.of(m("dlLine", 1L, "qty", 4L)));
        f.e.act("sd", SdDocTypes.BILLING, bl.number(), "post", f.e.user);
        f.cfg(SdW4.CFG_PROFITABILITY, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdW4.profitability("1000", List.of("COLOUR"), null, null, "INR"));
        Map<String, Object> r = f.e.sdW4.profitability("1000", List.of("CUSTOMER", "MATERIAL"), null, null, "INR");
        assertEquals(40_000L, r.get("revenue"));
        assertEquals(16_000L, r.get("cost"), "4 x 4,000 stamped at goods issue");
        assertEquals(24_000L, r.get("margin"));
    }

    @Test void billingDimensionsLeaveTheLedgerBalancedAndOffChangesNothing() {
        Fix f = new Fix();
        f.ref(SdW1.MATSALES, f.goods, m("revenueGroup", "GOODS"));
        Doc o = f.confirm(f.order(Map.of("project", "P1"), m("material", f.goods, "qty", 2L, "uom", "EA")));
        Doc dl = f.delivery(o, m("soLine", 1L, "qty", 2L));
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        long before = f.e.ledgerNet.getAsLong();
        Doc bl = f.e.create("sd", SdDocTypes.BILLING, m("companyCode", "1000", "delivery", dl.number(), "docDate", "2026-11-21"), List.of(m("dlLine", 1L, "qty", 2L)));
        Doc done = f.e.act("sd", SdDocTypes.BILLING, bl.number(), "post", f.e.user);
        assertEquals("POSTED", done.status());
        assertEquals(before, f.e.ledgerNet.getAsLong());
        f.cfg(SdW4.CFG_BILLING_DIMENSIONS, true);
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of("wbs", "W1"), m("material", f.goods, "qty", 1L, "uom", "EA")), "a WBS needs its project");
        Doc o2 = f.confirm(f.order(Map.of("project", "P1"), m("material", f.goods, "qty", 2L, "uom", "EA")));
        Doc dl2 = f.delivery(o2, m("soLine", 1L, "qty", 2L));
        f.e.act("sd", SdDocTypes.DELIVERY, dl2.number(), "post_gi", f.e.user);
        long before2 = f.e.ledgerNet.getAsLong();
        Doc bl2 = f.e.create("sd", SdDocTypes.BILLING, m("companyCode", "1000", "delivery", dl2.number(), "docDate", "2026-11-21"), List.of(m("dlLine", 1L, "qty", 2L)));
        assertEquals("POSTED", f.e.act("sd", SdDocTypes.BILLING, bl2.number(), "post", f.e.user).status());
        assertEquals(before2, f.e.ledgerNet.getAsLong(), "split revenue lines still balance");
    }

    @Test void billingDimensionsSplitTheRevenueByGroupAndKeepTheTotal() {
        Fix f = new Fix();
        f.ref(SdW1.MATSALES, f.goods, m("revenueGroup", "GOODS"));
        Doc o = f.order(Map.of("project", "P1", "wbs", "W1", "profitCentre", "PC1"), m("material", f.goods, "qty", 1L, "uom", "EA"));
        Doc bill = new Doc(0L, SdDocTypes.BILLING, "BL1", "1000", "DRAFT", f.customer, LocalDate.parse("2026-11-21"), "INR", 0, m("lines", List.of(m("material", f.goods, "netAmount", 7_000L), m("material", f.licence, "netAmount", 3_000L))), "u", java.time.Instant.EPOCH, "u", java.time.Instant.EPOCH, 0);
        var req = new com.alphaxine.alphavyne.fi.api.PostingRequest("SALES_BILLING", "1000", LocalDate.parse("2026-11-21"), "INR", "sd", "SD_BILLING", "BL1", f.customer, null, null, Map.of(),
                List.of(new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("GROSS", 10_000L), new com.alphaxine.alphavyne.fi.api.PostingRequest.Item("NET", 10_000L)), List.of(), "u");
        assertEquals(req, f.e.sdW4.billingDimensions(req, bill, o), "off: unchanged");
        f.cfg(SdW4.CFG_BILLING_DIMENSIONS, true);
        var out = f.e.sdW4.billingDimensions(req, bill, o);
        var nets = out.items().stream().filter(i -> "NET".equals(i.component())).toList();
        assertEquals(2, nets.size());
        assertEquals(10_000L, nets.stream().mapToLong(i -> i.amount()).sum());
        assertEquals("GOODS", nets.get(0).dimensions().get("materialGroup"));
        assertEquals("P1", out.ledgerDimensions().project());
        assertEquals("P1/W1", out.ledgerDimensions().wbs());
        assertEquals("PC1", out.ledgerDimensions().profitCentre());
    }
}
