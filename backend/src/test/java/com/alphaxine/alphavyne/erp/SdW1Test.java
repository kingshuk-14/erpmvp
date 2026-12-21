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
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdW1;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W1 Sales over the real hooks and services (in-memory stores): sales areas, document types, customer defaults, texts, incompletion, authorisation and separation of duties, customer-material and minimum quantity, customer hierarchy credit,
 *  item-level rejection and blocks, price lists, material groups, price units, graduated scales, exclusion, header discount, inquiries, margin report and the expiry job. */
class SdW1Test {
    static final class Fix {
        final CommercialW1Env e = CommercialW1Env.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA"), spare = e.material("Spare", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            for (String mt : new String[] {goods, spare}) e.create("mm", MmDocTypes.MATPLANT, m("material", mt, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"),
                    List.of(m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L), m("material", spare, "qty", 100L, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 100L), m("poLine", 2L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("sd", kind, new Change(code, true, data), e.user); }

        void area(String code) {
            if (e.p.records().of("sd").find("ref." + SdW1.SALES_ORG, "SO1").isEmpty()) { ref(SdW1.SALES_ORG, "SO1", Map.of("name", "India", "companyCode", "1000")); ref(SdW1.DIST_CHANNEL, "DIR", Map.of("name", "Direct")); ref(SdW1.DIVISION, "CONS", Map.of("name", "Consulting")); ref(SdW1.DIVISION, "MS", Map.of("name", "Managed services")); }
            ref(SdW1.SALES_AREA, code, Map.of("name", code, "salesOrg", "SO1", "channel", "DIR", "division", code.equals("A-CONS") ? "CONS" : "MS"));
        }

        Map<String, Object> hdr(Map<String, Object> extra) {
            Map<String, Object> h = m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
            h.putAll(extra);
            return h;
        }

        Map<String, Object> qhdr(Map<String, Object> extra) { Map<String, Object> h = hdr(extra); h.remove("storageLocation"); return h; }

        Doc order(Map<String, Object> extra, Map<String, Object>... lines) { return e.create("sd", SdDocTypes.ORDER, hdr(extra), List.of(lines)); }

        Doc order(String mat, long qty) { return order(Map.of(), m("material", mat, "qty", qty, "uom", "EA")); }

        long price(String mat, String cust, long qty) { return e.pricing.price(mat, cust, qty * 1000, LocalDate.parse("2026-11-19"), null, "INR", "").netUnitPrice(); }
    }

    @Test void salesAreaDocTypeCustomerDefaultsAndTexts() {
        Fix f = new Fix();
        f.area("A-CONS"); f.area("A-MS");
        Doc plain = f.order(f.goods, 1);
        assertNull(Data.str(plain.data(), "salesArea"), "everything off: nothing added");
        f.cfg(SdW1.CFG_SALES_AREA, true);
        assertEquals("A-CONS", Data.str(f.order(Map.of("salesArea", "A-CONS"), m("material", f.goods, "qty", 1L, "uom", "EA")).data(), "salesArea"));
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of("salesArea", "NOPE"), m("material", f.goods, "qty", 1L, "uom", "EA")), "unknown area");
        f.cfg(SdW1.CFG_SALES_AREA_REQUIRED, true);
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.goods, 1), "area required");
        f.ref(SdW1.SD_TEXT, "STD-TERMS", Map.of("name", "Terms", "textKind", "TERMS", "body", "Net 30. Services billed monthly."));
        f.ref(SdW1.CUSTOMER_SALES, f.customer, Map.of("salesAreas", "A-CONS", "paymentTerms", "Net 30", "incoterm", "DAP", "termsText", "STD-TERMS"));
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of("salesArea", "A-MS"), m("material", f.goods, "qty", 1L, "uom", "EA")), "customer not set up for A-MS");
        f.cfg(SdW1.CFG_CUSTOMER_DEFAULTS, true); f.cfg(SdW1.CFG_TEXTS, true);
        Doc o = f.order(Map.of("salesArea", "A-CONS"), m("material", f.goods, "qty", 1L, "uom", "EA"));
        assertEquals("Net 30", Data.str(o.data(), "paymentTerms")); assertEquals("DAP", Data.str(o.data(), "incoterm")); assertEquals("Net 30. Services billed monthly.", Data.str(o.data(), "termsText"));
        f.cfg(SdW1.CFG_DOC_TYPES, true); f.cfg(SdW1.CFG_DOC_TYPE_REQUIRED, true);
        f.ref(SdW1.SALES_DOC_TYPE, "SVC", Map.of("name", "Service order", "docKind", "ORDER", "requireCustomerPO", true));
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of("salesArea", "A-CONS"), m("material", f.goods, "qty", 1L, "uom", "EA")), "type required");
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of("salesArea", "A-CONS", "orderType", "SVC"), m("material", f.goods, "qty", 1L, "uom", "EA")), "customer PO required");
        assertEquals("SVC", Data.str(f.order(Map.of("salesArea", "A-CONS", "orderType", "SVC", "customerPO", "PO-1"), m("material", f.goods, "qty", 1L, "uom", "EA")).data(), "orderType"));
    }

    @Test void incompletionBlocksSaveAndConfirm() {
        Fix f = new Fix();
        f.ref(SdW1.INCOMPLETION, "PO-AT-CONFIRM", Map.of("docKind", "ORDER", "field", "customerPO", "stage", "SEND_OR_CONFIRM", "message", "Customer PO is missing."));
        f.ref(SdW1.INCOMPLETION, "NOTE-AT-SAVE", Map.of("docKind", "ORDER", "field", "note", "stage", "SAVE"));
        Doc off = f.order(f.goods, 1);
        f.e.act("sd", SdDocTypes.ORDER, off.number(), "confirm", f.e.user);   // switched off: no rule applies
        f.cfg(SdW1.CFG_INCOMPLETION, true);
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.goods, 1), "note missing at save");
        Doc d = f.order(Map.of("note", "x"), m("material", f.goods, "qty", 1L, "uom", "EA"));
        assertEquals("Customer PO is missing.", Data.str(d.data(), "incompleteFields"));
        assertEquals(1, f.e.sdW1.incomplete("1000").size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.ORDER, d.number(), "confirm", f.e.user));
        Doc fixed = f.e.engine.update("sd", SdDocTypes.ORDER, d.number(), f.hdr(Map.of("note", "x", "customerPO", "PO-9")), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")), null, f.e.user);
        assertNull(Data.str(fixed.data(), "incompleteFields"));
        assertEquals("OPEN", f.e.act("sd", SdDocTypes.ORDER, d.number(), "confirm", f.e.user).status());
    }

    @Test void authorisationBySalesAreaAndSeparationOfDuties() {
        Fix f = new Fix();
        Principal clerk = f.e.other("clerk", "sd.order.create", "sd.order.read", "sd.order.confirm", "sd.order.cancel", "sd.order.update");
        Principal boss = f.e.other("boss", "sd.order.create", "sd.order.read", "sd.order.confirm", "sd.order.cancel", "sd.order.update");
        f.area("A-CONS"); f.area("A-MS");
        f.cfg(SdW1.CFG_SALES_AREA, true);
        List<Map<String, Object>> one = List.of(m("material", f.goods, "qty", 1L, "uom", "EA"));
        Doc o = f.e.engine.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("salesArea", "A-MS")), one, clerk);
        f.cfg(SdW1.CFG_AUTH, true);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("salesArea", "A-CONS")), one, clerk), "no authorisation row: fail closed");
        f.ref(SdW1.SD_AUTH, "U1", Map.of("user", "clerk", "salesAreas", "A-CONS", "docTypes", "*", "activities", "CREATE,CONFIRM"));
        f.ref(SdW1.SD_AUTH, "U2", Map.of("user", "boss", "salesAreas", "*", "docTypes", "*", "activities", "ANY"));
        Doc ok = f.e.engine.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("salesArea", "A-CONS")), one, clerk);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "confirm", Map.of(), clerk), "A-MS not authorised");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.transition("sd", SdDocTypes.ORDER, ok.number(), "cancel", Map.of(), clerk), "cancel not granted");
        assertEquals("OPEN", f.e.engine.transition("sd", SdDocTypes.ORDER, ok.number(), "confirm", Map.of(), clerk).status());
        assertEquals("CANCELLED", f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "cancel", Map.of(), boss).status());
        f.cfg(SdW1.CFG_SOD, true);
        Doc mine = f.e.engine.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("salesArea", "A-CONS")), one, clerk);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.transition("sd", SdDocTypes.ORDER, mine.number(), "confirm", Map.of(), clerk), "creator may not confirm");
        assertEquals("OPEN", f.e.engine.transition("sd", SdDocTypes.ORDER, mine.number(), "confirm", Map.of(), boss).status());
    }

    @Test void customerMaterialMinimumQuantityAndInquiry() {
        Fix f = new Fix();
        f.ref(SdW1.CUSTMAT, "CM1", Map.of("customer", f.customer, "material", f.goods, "customerMaterial", "ACME-77", "minQty", 5L));
        f.ref(SdW1.MATSALES, f.goods, Map.of("minOrderQty", 3L, "pricingGroup", "STD"));
        f.cfg(SdW1.CFG_CUSTMAT, true);
        Doc o = f.order(f.goods, 1);
        assertEquals("ACME-77", Data.str(Data.lines(o.data()).get(0), "customerMaterial"));
        f.cfg(SdW1.CFG_MIN_QTY, true);
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.goods, 4), "customer minimum 5");
        assertEquals("OPEN", f.e.act("sd", SdDocTypes.ORDER, f.order(f.goods, 5).number(), "confirm", f.e.user).status());
        Doc iq = f.e.create("sd", SdW1.INQUIRY, m("customer", f.customer, "docDate", "2026-11-19", "subject", "Support renewal"), List.of(m("material", f.goods, "qty", 2L, "uom", "EA")));
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdW1.quoteFromInquiry(iq.number(), "1000", "1010", "INR", null, f.e.power), "quantity 2 is below the minimum, so the quotation is refused");
        Doc iq2 = f.e.create("sd", SdW1.INQUIRY, m("customer", f.customer, "docDate", "2026-11-19", "subject", "More"), List.of(m("material", f.goods, "qty", 6L, "uom", "EA")));
        Map<String, Object> r = f.e.sdW1.quoteFromInquiry(iq2.number(), "1000", "1010", "INR", null, f.e.power);
        assertEquals("QUOTED", f.e.engine.get("sd", SdW1.INQUIRY, iq2.number(), f.e.user).status());
        assertEquals("DRAFT", f.e.engine.get("sd", SdDocTypes.QUOTATION, (String) r.get("quotation"), f.e.user).status());
    }

    @Test void hierarchyCreditUsesTheTopCustomerAndRejectionsAndBlocksAreItemLevel() {
        Fix f = new Fix();
        String child = f.e.partner("CUSTOMER");
        f.cfg(com.alphaxine.alphavyne.sd.internal.config.SdConfigKeys.CREDIT_ENFORCE, true);
        f.ref(SdW1.CUSTOMER_SALES, child, Map.of("parentCustomer", f.customer));
        f.ref(SdW1.CUSTOMER_SALES, f.customer, Map.of("taxClassification", "X"));
        f.ref(com.alphaxine.alphavyne.sd.api.SdDocTypes.CREDIT_PROFILE, f.customer, Map.of("limit", 15_000L, "mode", "BLOCK"));
        Doc c1 = f.e.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("customer", child)), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")));
        assertFalse(Data.bool(f.e.act("sd", SdDocTypes.ORDER, c1.number(), "confirm", f.e.user).data(), "creditBlocked"), "no profile for the child, hierarchy off: not checked");
        f.cfg(SdW1.CFG_HIERARCHY, true);
        Doc c2 = f.e.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("customer", child)), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")));
        assertTrue(Data.bool(f.e.act("sd", SdDocTypes.ORDER, c2.number(), "confirm", f.e.user).data(), "creditBlocked"), "10,000 open at the child + 10,000 here exceed the parent's 15,000");
        // item-level
        f.cfg(SdW1.CFG_LINE_BLOCKS, true);
        f.ref(SdB2.REASON, "NOBUDGET", Map.of("name", "No budget", "reasonKind", "REJECTION"));
        f.ref(SdB2.REASON, "DISPUTE", Map.of("name", "Dispute", "reasonKind", "BILLING_BLOCK"));
        f.cfg(SdW1.CFG_HIERARCHY, false);
        Doc o = f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "unitPrice", 100L), m("material", f.spare, "qty", 1L, "uom", "EA", "unitPrice", 100L, "rejectionReason", "NOBUDGET"));
        assertEquals("NOBUDGET", Data.str(Data.lines(o.data()).get(1), "rejectionReason"));
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of(), m("material", f.goods, "qty", 1L, "uom", "EA", "unitPrice", 100L, "rejectionReason", "DISPUTE")), "reason of the wrong kind");
        f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        assertEquals(1, Data.lines(dl.data()).size(), "the rejected line is not delivered");
        f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "line_block", Map.of("line", 1L, "what", "BILLING_BLOCK", "reasonCode", "DISPUTE"), f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user), "billing block on line 1");
        f.e.engine.transition("sd", SdDocTypes.ORDER, o.number(), "line_block", Map.of("line", 1L, "what", "BILLING_BLOCK"), f.e.user);
        Doc b = f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user);
        f.e.act("sd", SdDocTypes.BILLING, b.number(), "post", f.e.user);
        assertEquals("CLOSED", f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user).status(), "the rejected line does not keep the order open");
        Map<String, Object> margin = f.e.sdW1.margin("1000", "MATERIAL", null, null, "INR");
        assertEquals(1, ((List<?>) margin.get("rows")).size());
    }

    @Test void pricingListsGroupsUnitsGraduatedExclusionAndHeaderDiscount() {
        Fix f = new Fix();
        String m1 = f.e.material("Seat", "EA");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", m1, "validFrom", "2026-01-01", "value", 1_000L), null);
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", m1, "validFrom", "2026-01-01", "value", 800L, "priceList", "PARTNER"), null);
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "DISCOUNT_PCT", "material", m1, "validFrom", "2026-01-01", "value", 1_000L, "materialGroup", "SEATS"), null);
        assertEquals(1_000L, f.price(m1, f.customer, 1), "list and group conditions do not apply while their switches are off");
        f.ref(SdW1.CUSTOMER_SALES, f.customer, Map.of("priceList", "PARTNER"));
        f.ref(SdW1.MATSALES, m1, Map.of("pricingGroup", "SEATS"));
        f.cfg(SdW1.CFG_PRICE_LISTS, true);
        assertEquals(800L, f.price(m1, f.customer, 1), "price list");
        f.cfg(SdW1.CFG_MAT_GROUPS, true);
        assertEquals(720L, f.price(m1, f.customer, 1), "10 % material-group discount");
        // exclusion
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "DISCOUNT_AMT", "material", m1, "validFrom", "2026-01-01", "value", 50L), null);
        assertEquals(670L, f.price(m1, f.customer, 1), "amount discount follows");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "DISCOUNT_PCT", "material", m1, "validFrom", "2026-01-01", "value", 2_000L, "materialGroup", "SEATS", "minQty", 10L, "excludes", "DISCOUNT_AMT"), null);
        assertEquals(590L, f.price(m1, f.customer, 10), "exclusion off: the 20 % scale applies, then the amount discount: 800-160-50");
        f.cfg(SdW1.CFG_EXCLUSION, true);
        assertEquals(640L, f.price(m1, f.customer, 10), "exclusion on: the 20 % condition excludes the amount discount");
        // price per N units and graduated scales
        String m2 = f.e.material("Licence", "EA"), m3 = f.e.material("Hours", "EA");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", m2, "validFrom", "2026-01-01", "value", 5_000L, "priceUnit", 100L), null);
        assertThrows(PlatformException.Invalid.class, () -> f.price(m2, f.customer, 1), "a price per 100 does not apply while the switch is off (no price: the product requires one)");
        f.cfg(SdW1.CFG_PRICE_UNITS, true);
        assertEquals(50L, f.price(m2, f.customer, 1), "5,000 per 100 units is 50 per unit");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", m3, "validFrom", "2026-01-01", "value", 1_000L, "scaleType", "GRADUATED", "minQty", 0L, "toQty", 10L), null);
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", m3, "validFrom", "2026-01-01", "value", 800L, "scaleType", "GRADUATED", "minQty", 10L), null);
        f.cfg(SdW1.CFG_GRADUATED, true);
        assertEquals(1_000L, f.price(m3, f.customer, 5), "inside the first interval");
        assertEquals(900L, f.price(m3, f.customer, 20), "10 at 1,000 and 10 at 800: 18,000 / 20");
    }

    @Test void headerDiscountNeedsTheSwitchAndThePermission() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.order(Map.of("headerDiscountBp", 1_000L), m("material", f.goods, "qty", 1L, "uom", "EA")), "switch off");
        f.cfg(SdW1.CFG_HEADER_DISCOUNT, true);
        Principal plain = f.e.other("plain", "sd.order.create", "sd.order.read");
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("headerDiscountBp", 1_000L)), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")), plain), "needs sd.order.manual_condition");
        Doc o = f.e.engine.create("sd", SdDocTypes.ORDER, f.hdr(Map.of("headerDiscountBp", 1_000L)), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")), f.e.power);
        assertEquals(9_000L, o.amount());
    }

    @Test void quotationExpiryJobCancelsOnlyWhatIsPastItsValidity() {
        Fix f = new Fix();
        Doc old = f.e.create("sd", SdDocTypes.QUOTATION, f.qhdr(Map.of("validUntil", "2026-11-30")), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")));
        Doc live = f.e.create("sd", SdDocTypes.QUOTATION, f.qhdr(Map.of("validUntil", "2027-12-31")), List.of(m("material", f.goods, "qty", 1L, "uom", "EA")));
        for (Doc q : List.of(old, live)) f.e.act("sd", SdDocTypes.QUOTATION, q.number(), "send", f.e.user);
        f.cfg(SdW1.CFG_EXPIRY_GRACE, 5L);
        assertEquals(List.of(), f.e.sdW1.expireQuotations("1000", LocalDate.parse("2026-12-03"), f.e.power), "inside the grace days");
        assertEquals(List.of(old.number()), f.e.sdW1.expireQuotations("1000", LocalDate.parse("2026-12-10"), f.e.power));
        assertEquals("CANCELLED", f.e.engine.get("sd", SdDocTypes.QUOTATION, old.number(), f.e.user).status());
        assertEquals("SENT", f.e.engine.get("sd", SdDocTypes.QUOTATION, live.number(), f.e.user).status());
    }
}
