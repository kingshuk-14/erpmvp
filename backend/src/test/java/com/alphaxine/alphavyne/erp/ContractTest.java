package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-003: framework contracts, call-off orders priced at the agreed price, overrun protection and consumption tracking. */
class ContractTest {
    private static Doc contract(SalesExtFixture f, String kind, String customer, long qty, long price, long target, String validTo) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", customer, "kind", kind, "validFrom", "2026-11-01", "validTo", validTo, "currency", "INR");
        if (target > 0) h.put("targetValue", target);
        Map<String, Object> l = ErpEnv.m("material", f.goods, "uom", "EA", "unitPrice", price);
        if (qty > 0) l.put("qty", qty);
        Doc c = f.e.create("sd", SdExt.CONTRACT, h, List.of(l));
        return f.e.act("sd", SdExt.CONTRACT, c.number(), "activate", f.e.user);
    }

    @Test
    @SuppressWarnings("unchecked")
    void callOffsArePricedAtTheAgreedPriceAndConsumeTheTarget() {
        SalesExtFixture f = new SalesExtFixture();
        Doc c = contract(f, "QUANTITY", f.customer, 60, 8_000L, 0, "2026-12-31");
        assertEquals(480_000L, c.amount(), "target value of a quantity contract = quantity x agreed price");
        Doc o1 = f.order(f.customer, c.number(), 25L, null);
        assertEquals(8_000L, ((Number) ((List<Map<String, Object>>) o1.data().get("lines")).get(0).get("unitPrice")).longValue(), "agreed price, not the 100.00 condition");
        assertEquals(200_000L, o1.amount());
        f.e.act("sd", SdDocTypes.ORDER, o1.number(), "confirm", f.e.user);
        Map<String, Object> s = f.e.contracts.status(c.number());
        List<Map<String, Object>> lines = (List<Map<String, Object>>) s.get("lines");
        assertEquals(25_000L, ((Number) lines.get(0).get("calledOffMilli")).longValue());
        assertEquals(35_000L, ((Number) lines.get(0).get("remainingMilli")).longValue());
        assertEquals(200_000L, ((Number) s.get("calledOffValue")).longValue());
        // delivery and billing move the tracking figures without a second source of truth
        Doc dl = f.e.sdFlows.deliveryFromOrder(o1.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        s = f.e.contracts.status(c.number());
        assertEquals(200_000L, ((Number) s.get("deliveredValue")).longValue());
        assertEquals(0L, ((Number) s.get("billedValue")).longValue());
        // a draft call-off is listed but does not count
        Doc draft = f.order(f.customer, c.number(), 10L, null);
        s = f.e.contracts.status(c.number());
        assertEquals(2, ((List<Object>) s.get("orders")).size());
        assertEquals(200_000L, ((Number) s.get("calledOffValue")).longValue());
        assertTrue(draft.number() != null);
    }

    @Test
    void anOrderThatWouldOverrunTheTargetIsRefusedAtSaveAndAtConfirmation() {
        SalesExtFixture f = new SalesExtFixture();
        Doc c = contract(f, "QUANTITY", f.customer, 30, 8_000L, 0, "2026-12-31");
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.customer, c.number(), 31L, null), "31 against a target of 30");
        Doc a = f.order(f.customer, c.number(), 20L, null), b = f.order(f.customer, c.number(), 20L, null);   // two drafts, each fine alone
        f.e.act("sd", SdDocTypes.ORDER, a.number(), "confirm", f.e.user);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> f.e.act("sd", SdDocTypes.ORDER, b.number(), "confirm", f.e.user));
        assertTrue(ex.getMessage().contains("only 10"), ex.getMessage());
        // configuration can downgrade the refusal to a report
        f.e.p.config().values.put("sd.contract.block_overrun", false);
        f.e.act("sd", SdDocTypes.ORDER, b.number(), "confirm", f.e.user);
        assertEquals(1, f.e.contracts.checkOverrun(f.e.engine.get("sd", SdDocTypes.ORDER, b.number(), f.e.user)).size(), "reported even though allowed");
    }

    @Test
    void valueContractsCapTheTotalValueAndWrongCustomerOrExpiredContractsAreRefused() {
        SalesExtFixture f = new SalesExtFixture();
        Doc c = contract(f, "VALUE", f.customer, 0, 8_000L, 300_000L, "2026-12-31");
        Doc a = f.order(f.customer, c.number(), 30L, null);       // 240,000
        f.e.act("sd", SdDocTypes.ORDER, a.number(), "confirm", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.customer, c.number(), 10L, null), "80,000 would exceed the 60,000 left");
        f.order(f.customer, c.number(), 7L, null);                   // 56,000 fits
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.other, c.number(), 1L, null), "another customer");
        Doc old = contract(f, "QUANTITY", f.customer, 10, 8_000L, 0, "2026-11-10");
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.customer, old.number(), 1L, null), "order date 2026-11-19 is after the validity");
        Doc closed = f.e.act("sd", SdExt.CONTRACT, contract(f, "QUANTITY", f.customer, 10, 8_000L, 0, "2026-12-31").number(), "close", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.customer, closed.number(), 1L, null), "closed contract");
        // a contract with call-offs cannot be cancelled
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("sd", SdExt.CONTRACT, c.number(), "cancel", Map.of("reason", "x"), f.e.user));
    }

    @Test
    void materialsNotOnTheContractAndInvalidContractsAreRefused() {
        SalesExtFixture f = new SalesExtFixture();
        Doc c = contract(f, "QUANTITY", f.customer, 10, 8_000L, 0, "2026-12-31");
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "contract", c.number());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", f.spare, "qty", 1L, "uom", "EA", "unitPrice", 100L))));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.CONTRACT, ErpEnv.m("companyCode", "1000", "customer", f.customer, "kind", "QUANTITY", "validFrom", "2026-12-01", "validTo", "2026-11-01", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "qty", 5L, "uom", "EA"))), "valid to before valid from");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.CONTRACT, ErpEnv.m("companyCode", "1000", "customer", f.customer, "kind", "VALUE", "validFrom", "2026-11-01", "validTo", "2026-11-30", "currency", "INR"),
                List.of(ErpEnv.m("material", f.goods, "uom", "EA"))), "a value contract needs a target value");
    }
}
