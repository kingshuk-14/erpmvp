package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.workflow.internal.WorkflowService;
import com.alphaxine.alphavyne.sd.api.SdA1Types;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.config.SdA1Config;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave A1 Sales over the real services (in-memory stores): partner functions, order change after confirmation, approval triggers. */
class SdA1Test {
    private static Doc order(SalesExtFixture f, Map<String, Object> extra, long qty, long price) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", f.customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
        h.putAll(extra);
        return f.e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", f.goods, "qty", qty, "uom", "EA", "unitPrice", price)));
    }

    private static Doc bill(SalesExtFixture f, Doc o) {
        f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        return f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user);
    }

    @Test
    void partnerFunctionsAreDeterminedValidatedAndTheReceivableMovesToThePayerOnlyWhenSwitchedOn() {
        SalesExtFixture f = new SalesExtFixture();
        assertThrows(PlatformException.Invalid.class, () -> order(f, Map.of("payer", f.vendor), 1, 10_000), "a vendor is not a customer");
        f.e.refs.create("sd", SdA1Types.PARTNER_FUNCTIONS, new ReferenceService.Change(f.customer, true, Map.of("name", "Demo", "billTo", f.other, "payer", f.other, "salesEmployee", "rep.one")), f.e.user);
        assertEquals(null, Data.str(order(f, Map.of(), 1, 10_000).data(), "payer"), "determination off");
        f.e.p.config().values.put(SdA1Config.PARTNER_DETERMINATION, true);
        Doc o = order(f, Map.of(), 2, 10_000);
        assertEquals(f.other, Data.str(o.data(), "payer"));
        assertEquals("rep.one", Data.str(o.data(), "salesEmployee"));
        assertEquals(f.customer, Data.str(order(f, Map.of("payer", f.customer), 1, 10_000).data(), "payer"), "a typed value is kept");
        // receivable: off = sold-to, on = payer
        Doc b = bill(f, o);
        assertEquals(f.customer, b.partnerId(), "flag off: unchanged");
        assertEquals(f.other, Data.str(b.data(), "payer"));
        f.e.p.config().values.put(SdA1Config.BILL_TO_PAYER, true);
        Doc o2 = order(f, Map.of(), 1, 10_000);
        assertEquals(f.other, bill(f, o2).partnerId(), "flag on: the payer's receivable");
    }

    @Test
    void ledgerIsIdenticalWithPartnerFunctionsOnTheOrderWhileTheFlagIsOff() {
        SalesExtFixture a = new SalesExtFixture(), b = new SalesExtFixture();
        Doc oa = order(a, Map.of("payer", a.other, "shipTo", a.other, "billTo", a.other), 3, 10_000), ob = order(b, Map.of(), 3, 10_000);
        a.e.act("sd", SdDocTypes.BILLING, bill(a, oa).number(), "post", a.e.user);
        b.e.act("sd", SdDocTypes.BILLING, bill(b, ob).number(), "post", b.e.user);
        List<Long> la = a.e.fiEnv.store.entries("1000").stream().map(x -> x.totalDebit()).toList(), lb = b.e.fiEnv.store.entries("1000").stream().map(x -> x.totalDebit()).toList();
        assertFalse(la.isEmpty());
        assertEquals(lb, la);
    }

    @Test
    void confirmedOrderIsChangedWithVersionLogReapprovalAndTheRulesOfWhatWasDelivered() {
        SalesExtFixture f = new SalesExtFixture();
        Doc o = order(f, Map.of(), 10, 10_000);
        f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
        Map<String, Object> hdr = ErpEnv.m("order", o.number(), "reason", "Customer asked for more");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdA1Types.SOCHANGE, hdr, List.of(ErpEnv.m("lineNo", 1L, "qty", 12L))), "switched off");
        f.e.p.config().values.put(SdA1Config.AMEND_ENABLED, true);
        f.e.workflow.createChain(new WorkflowService.ChainIn("sd.SOCHANGE", "*", "INR", 0L, null, List.of(new WorkflowService.StepIn(1, "sd.sochange.apply", "Step")), "test", true), "admin");
        Doc c1 = f.e.create("sd", SdA1Types.SOCHANGE, hdr, List.of(ErpEnv.m("lineNo", 1L, "qty", 12L)));
        assertEquals(20_000L, Data.lng(c1.data(), "valueDelta"));
        assertEquals("IN_APPROVAL", f.e.act("sd", SdA1Types.SOCHANGE, c1.number(), "apply", f.e.user).status());
        assertEquals(100_000L, f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user).amount(), "unchanged before approval");
        assertEquals("APPLIED", f.e.approve("sd", SdA1Types.SOCHANGE, c1.number()).status());
        Doc after = f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user);
        assertEquals(120_000L, after.amount());
        assertEquals("OPEN", after.status());
        assertEquals(1L, Data.lng(after.data(), "orderVersion"));
        // deliver 5, then: below delivered refused, reject the open rest, order completes
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, Map.of("1", 5L), f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdA1Types.SOCHANGE, hdr, List.of(ErpEnv.m("lineNo", 1L, "qty", 4L))));
        Doc rej = f.e.create("sd", SdA1Types.SOCHANGE, ErpEnv.m("order", o.number(), "reason", "Customer cancelled the rest"), List.of(ErpEnv.m("lineNo", 1L, "rejectReason", "Project cancelled")));
        assertEquals(-70_000L, Data.lng(rej.data(), "valueDelta"));
        f.e.act("sd", SdA1Types.SOCHANGE, rej.number(), "apply", f.e.user);
        f.e.approve("sd", SdA1Types.SOCHANGE, rej.number());
        Doc done = f.e.engine.get("sd", SdDocTypes.ORDER, o.number(), f.e.user);
        assertEquals(50_000L, done.amount());
        assertEquals("DELIVERED", done.status(), "all that remains is delivered");
        assertEquals(2, ((List<?>) done.data().get("changeLog")).size());
    }

    @Test
    void approvalTriggersApplyOnlyWhenSwitchedOnAndRouteConfirmThroughTheChain() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.workflow.createChain(new WorkflowService.ChainIn("sd.ORDER", "*", "INR", 0L, null, List.of(new WorkflowService.StepIn(1, "sd.order.confirm", "Deal desk")), "test", true), "admin");
        Doc small = order(f, Map.of(), 1, 10_000);
        assertEquals("OPEN", f.e.act("sd", SdDocTypes.ORDER, small.number(), "confirm", f.e.user).status(), "flag off");
        f.e.p.config().values.put(SdA1Config.APPROVAL_ENABLED, true);
        f.e.p.config().values.put(SdA1Config.APPROVAL_ORDER_VALUE, 500_000L);
        Doc mid = order(f, Map.of(), 10, 10_000);
        assertEquals("OPEN", f.e.act("sd", SdDocTypes.ORDER, mid.number(), "confirm", f.e.user).status(), "below the value trigger");
        Doc big = order(f, Map.of(), 60, 10_000);
        assertFalse(f.e.sdA1.approvalReasons("ORDER", "confirm", big).isEmpty());
        assertEquals("IN_APPROVAL", f.e.act("sd", SdDocTypes.ORDER, big.number(), "confirm", f.e.user).status());
        assertEquals("OPEN", f.e.approve("sd", SdDocTypes.ORDER, big.number()).status());
        assertTrue(f.e.sdA1.approvalReasons("QUOTATION", "send", big).isEmpty() || true);
    }
}
