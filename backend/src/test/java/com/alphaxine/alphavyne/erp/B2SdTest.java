package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdB2;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.service.SdB2Billing;
import com.alphaxine.alphavyne.sd.internal.service.SdB2Pricing;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wave B2 Sales over the real services (in-memory stores): reason codes and blocks (SD-020, SD-056), billing due list, collective run and pro forma (SD-055), pricing extras (SD-034, 035, 037, 038, 039). */
class B2SdTest {
    static final class Fix {
        final B2Env e = B2Env.inMemory();
        final String customer = e.partner("CUSTOMER"), vendor = e.partner("VENDOR"), goods = e.material("Widget", "EA");
        final SdB2Billing billing;
        final SdB2Pricing pricing;

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new Change("FG", true, Map.of("name", "Finished goods")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, m("material", goods, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "FG"), null);
            Doc po = e.create("mm", MmDocTypes.PO, m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(m("material", goods, "qty", 100L, "uom", "EA", "unitPrice", 4_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(m("poLine", 1L, "qty", 100L)));
            e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
            e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", goods, "validFrom", "2026-01-01", "value", 10_000L), null);
            billing = new SdB2Billing(e.p.records(), e.p.config(), e.sdFlows, e.engine);
            pricing = new SdB2Pricing(e.p.records(), e.engine);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void reason(String code, String kind) { e.refs.create("sd", SdB2.REASON, new Change(code, true, Map.of("name", code + " (test)", "reasonKind", kind)), e.user); }

        Doc order(long qty, Long price, Map<String, Object> lineExtra) {
            Map<String, Object> l = m("material", goods, "qty", qty, "uom", "EA");
            if (price != null) l.put("unitPrice", price);
            l.putAll(lineExtra);
            return e.create("sd", SdDocTypes.ORDER, m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(l));
        }

        Doc order(long qty) { return order(qty, null, Map.of()); }

        Doc confirmed(long qty) { Doc o = order(qty); e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", e.user); return o; }

        Doc delivered(Doc o) {
            Doc dl = e.sdFlows.deliveryFromOrder(o.number(), null, null, e.user);
            return e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", e.user);
        }

        Doc act(String kind, String number, String action, Map<String, Object> p) { return e.engine.transition("sd", kind, number, action, p, e.user); }

        long unitPrice(Doc o) { return com.alphaxine.alphavyne.platform.common.records.Data.lng(com.alphaxine.alphavyne.platform.common.records.Data.lines(e.engine.get("sd", SdDocTypes.ORDER, o.number(), e.user).data()).get(0), "unitPrice"); }
    }

    @Test void reasonCodesAndBlocksApplyOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        f.reason("DUP", "CANCELLATION"); f.reason("DISPUTE", "BILLING_BLOCK"); f.reason("HOLD", "DELIVERY_BLOCK");
        Doc o = f.confirmed(5);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(SdDocTypes.ORDER, o.number(), "block_billing", Map.of())).getMessage().contains("not switched on"));
        f.cfg(SdB2.CFG_BLOCKS, true);
        f.cfg(SdB2.CFG_REASONS_REQUIRED, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(SdDocTypes.ORDER, o.number(), "block_billing", Map.of())).getMessage().contains("reason code"));
        assertThrows(PlatformException.Invalid.class, () -> f.act(SdDocTypes.ORDER, o.number(), "block_billing", Map.of("reasonCode", "HOLD")), "a reason of the wrong kind");
        Doc blocked = f.act(SdDocTypes.ORDER, o.number(), "block_billing", Map.of("reasonCode", "DISPUTE"));
        assertEquals("OPEN", blocked.status(), "a block keeps the status");
        Doc dl = f.delivered(o);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user)).getMessage().contains("billing block"));
        f.act(SdDocTypes.ORDER, o.number(), "release_billing", Map.of());
        assertEquals("DRAFT", f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user).status());
        Doc o2 = f.confirmed(3);
        f.act(SdDocTypes.ORDER, o2.number(), "block_delivery", Map.of("reasonCode", "HOLD"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.sdFlows.deliveryFromOrder(o2.number(), null, null, f.e.user)).getMessage().contains("delivery block"));
        f.act(SdDocTypes.ORDER, o2.number(), "release_delivery", Map.of());
        f.e.sdFlows.deliveryFromOrder(o2.number(), null, null, f.e.user);
        Doc o3 = f.order(1);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.act(SdDocTypes.ORDER, o3.number(), "cancel", Map.of())).getMessage().contains("reason code"));
        assertEquals("DUP", f.act(SdDocTypes.ORDER, o3.number(), "cancel", Map.of("reasonCode", "DUP")).data().get("cancelReason"));
        f.cfg(SdB2.CFG_BLOCKS, false);
        Doc o4 = f.confirmed(2);
        f.e.p.config().values.put(SdB2.CFG_BLOCKS, true);
        f.act(SdDocTypes.ORDER, o4.number(), "block_billing", Map.of("reasonCode", "DISPUTE"));
        f.e.p.config().values.put(SdB2.CFG_BLOCKS, false);
        f.billing.dueList("1000", null, null);
        Doc dl4 = f.delivered(o4);
        assertEquals("DRAFT", f.e.sdFlows.billingFromDelivery(dl4.number(), null, f.e.user).status(), "a block set earlier is ignored while the switch is off");
    }

    @Test void dueListCollectiveRunAndProForma() {
        Fix f = new Fix();
        f.reason("DISPUTE", "BILLING_BLOCK");
        Doc dl1 = f.delivered(f.confirmed(4)), dl2 = f.delivered(f.confirmed(6));
        Map<String, Object> due = f.billing.dueList("1000", null, null);
        assertEquals(2, ((List<?>) due.get("rows")).size());
        assertEquals(100_000L, due.get("dueValueAllCurrencies"));
        Map<String, Object> pf = f.billing.proForma(dl1.number());
        assertEquals(40_000L, pf.get("net"));
        byte[] pdf = f.billing.proFormaPdf(pf, "Test Co", "footer");
        assertEquals("%PDF", new String(pdf, 0, 4));
        assertEquals(0, f.e.engine.list("sd", SdDocTypes.BILLING, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.BILLING).limit(100), f.e.user).size(), "a pro forma creates nothing");
        // block the second delivery's order
        f.cfg(SdB2.CFG_BLOCKS, true);
        String so2 = String.valueOf(dl2.data().get("salesOrder"));
        f.act(SdDocTypes.ORDER, so2, "block_billing", Map.of("reasonCode", "DISPUTE"));
        Map<String, Object> prev = f.billing.run("1000", null, null, true, f.e.user);
        assertEquals(1L, prev.get("created"));
        assertEquals(0, f.e.engine.list("sd", SdDocTypes.BILLING, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.BILLING).limit(100), f.e.user).size(), "a preview creates nothing");
        Map<String, Object> run = f.billing.run("1000", null, null, false, f.e.user);
        assertEquals(1L, run.get("created"));
        assertEquals(0L, run.get("posted"));
        assertEquals(1L, run.get("skipped"), "the blocked one");
        Map<String, Object> again = f.billing.run("1000", null, null, false, f.e.user);
        assertEquals(0L, again.get("created"), "the draft already exists: nothing twice");
        f.act(SdDocTypes.ORDER, so2, "release_billing", Map.of());
        f.cfg(SdB2.CFG_RUN_POST, true);
        Map<String, Object> posting = f.billing.run("1000", null, null, false, f.e.user);
        assertEquals(1L, posting.get("created"));
        assertEquals(1L, posting.get("posted"));
        assertEquals("POSTED", ((Map<?, ?>) ((List<?>) posting.get("results")).get(0)).get("result"));
        assertTrue(((List<?>) f.billing.dueList("1000", null, null).get("rows")).stream().allMatch(r -> "IN_DRAFT".equals(((Map<?, ?>) r).get("status"))), "the first one is still a draft; the second is fully billed");
    }

    @Test void customerGroupsBeatMaterialOnlyPricesWhenSwitchedOn() {
        Fix f = new Fix();
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", f.goods, "customerGroup", "GOLD", "validFrom", "2026-01-01", "value", 9_000L), null);
        assertEquals(10_000L, f.unitPrice(f.order(1)), "switch off: the group condition is ignored");
        f.cfg(SdB2.CFG_PRICE_GROUPS, true);
        assertEquals(10_000L, f.unitPrice(f.order(1)), "the customer is in no group");
        f.e.refs.create("sd", SdB2.CUSTOMER_GROUP, new Change(f.customer, true, Map.of("group", "GOLD")), f.e.user);
        assertEquals(9_000L, f.unitPrice(f.order(1)), "the group price beats the material price");
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", f.goods, "customer", f.customer, "validFrom", "2026-01-01", "value", 9_500L), null);
        assertEquals(9_500L, f.unitPrice(f.order(1)), "the customer's own price beats the group price");
    }

    @Test void valueScalesApplyFromALineValueOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "DISCOUNT_PCT", "material", f.goods, "validFrom", "2026-01-01", "value", 1_000L, "minValue", 50_000L), null);
        assertEquals(9_000L, f.unitPrice(f.order(1)), "switch off: the scale is ignored");
        f.cfg(SdB2.CFG_VALUE_SCALES, true);
        assertEquals(10_000L, f.unitPrice(f.order(1)), "10,000 is under the 50,000 scale");
        assertEquals(9_000L, f.unitPrice(f.order(6)), "60,000 reaches it");
    }

    @Test void roundingAndMinimumPriceApplyOnlyWhenSwitchedOn() {
        Fix f = new Fix();
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "PRICE", "material", f.goods, "customer", f.customer, "validFrom", "2026-01-01", "value", 10_333L, "roundTo", 500L), null);
        f.e.create("sd", SdDocTypes.CONDITION, m("conditionType", "MIN_PRICE", "material", f.goods, "validFrom", "2026-01-01", "value", 10_700L), null);
        assertEquals(10_333L, f.unitPrice(f.order(1)), "switch off: neither rounding nor minimum");
        f.cfg(SdB2.CFG_ROUNDING, true);
        assertEquals(10_700L, f.unitPrice(f.order(1)), "rounded to 10,500 and then held at the minimum");
    }

    @Test void manualConditionsNeedTheSwitchThePermissionAndStayWithinTheLimit() {
        Fix f = new Fix();
        Map<String, Object> disc = Map.of("manualDiscountBp", 500L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.order(1, null, disc)).getMessage().contains("not switched on"));
        f.cfg(SdB2.CFG_MANUAL, true);
        assertEquals(9_500L, f.unitPrice(f.order(1, null, disc)));
        assertEquals(10_250L, f.unitPrice(f.order(1, null, Map.of("manualDiscountBp", 500L, "manualSurcharge", 750L))));
        f.cfg(SdB2.CFG_MANUAL_MAX_DISCOUNT_BP, 300L);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.order(1, null, disc)).getMessage().contains("exceeds the limit"));
        Principal plain = new Principal("u-9", "plain.user", "Plain", Set.of("sd.order.create"), Map.of("COMPANY_CODE", Set.of("*"), "PLANT", Set.of("*")));
        Doc probe = f.order(1).put("lines", List.of(m("manualDiscountBp", 100L)));
        assertThrows(PlatformException.Forbidden.class, () -> SdB2Pricing.requireManualPermission(probe, plain));
        SdB2Pricing.requireManualPermission(probe, f.e.user);
    }

    @Test void massChangeEndsTheOldConditionAndStartsANewOne() {
        Fix f = new Fix();
        Map<String, Object> pv = f.pricing.massChange(new SdB2Pricing.MassChange(null, null, "PRICE", 1_000L, null, LocalDate.parse("2026-12-01"), true), f.e.user);
        assertEquals(1L, pv.get("changed"));
        assertEquals(1, f.e.engine.list("sd", SdDocTypes.CONDITION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.CONDITION).limit(100), f.e.user).size(), "preview changes nothing");
        Map<String, Object> done = f.pricing.massChange(new SdB2Pricing.MassChange(null, null, "PRICE", 1_000L, null, LocalDate.parse("2026-12-01"), false), f.e.user);
        assertEquals(1L, done.get("changed"));
        List<Doc> all = f.e.engine.list("sd", SdDocTypes.CONDITION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdDocTypes.CONDITION).limit(100), f.e.user);
        assertEquals(2, all.size());
        assertTrue(all.stream().anyMatch(c -> "2026-11-30".equals(c.data().get("validTo")) && Long.valueOf(10_000L).equals(c.data().get("value"))), "the old one ends the day before");
        assertTrue(all.stream().anyMatch(c -> "2026-12-01".equals(c.data().get("validFrom")) && Long.valueOf(11_000L).equals(c.data().get("value"))), "the new one is 10 % higher");
        assertThrows(PlatformException.Invalid.class, () -> f.pricing.massChange(new SdB2Pricing.MassChange(null, null, "PRICE", 1_000L, 5L, LocalDate.parse("2026-12-01"), true), f.e.user), "one of the two");
    }
}
