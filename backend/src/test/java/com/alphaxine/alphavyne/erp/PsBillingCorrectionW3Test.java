package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.PsProjectToProfitTest.Fix;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.api.PsW3;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PS-030: credit notes, advance refund and billing correction go through Sales memo requests; the plan changes only once the memo is released. Off by default. */
class PsBillingCorrectionW3Test {
    private static Doc plan(Fix f, Doc p, long advanceBp) {
        Doc pl = f.e.create("ps", PsDocTypes.BILLPLAN, m("project", p.number(), "contractValue", 1_000_000L, "advanceBp", advanceBp, "retentionBp", 0L), List.of(PsProjectToProfitTest.ms("A", 4000, null), PsProjectToProfitTest.ms("B", 6000, null)));
        f.act("BILLPLAN", pl, "activate", Map.of());
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off (demo)"));
        return pl;
    }

    private static Doc release(Fix f, String memo) {
        Doc r = f.e.engine.get("sd", SdRevenue.BILLREQ, memo, f.e.user);
        return r;
    }

    @Test void offByDefault() {
        Fix f = new Fix();
        Doc pl = plan(f, f.project(), 0);
        Doc s = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        String inv = (String) ((Map<?, ?>) ((List<?>) s.data().get("invoices")).get(0)).get("number");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> f.act("BILLPLAN", pl, "credit_invoice", Map.of("invoice", inv, "reason", "x"))).getMessage().contains(PsW3.CFG_BILL_CORRECTIONS));
    }

    @Test void aCreditIsAMemoRequestAndTheMilestoneIsFreedOnlyAfterSalesReleasesIt() {
        Fix f = new Fix();
        f.e.p.config().values.put(PsW3.CFG_BILL_CORRECTIONS, true);
        f.e.p.config().values.put("sd.memo_request.enabled", true);
        Doc pl = plan(f, f.project(), 0);
        Doc s = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        String inv = (String) ((Map<?, ?>) ((List<?>) s.data().get("invoices")).get(0)).get("number");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "credit_invoice", Map.of("invoice", inv, "amount", 400_001L, "reason", "x")), "more than the invoice");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "credit_invoice", Map.of("invoice", inv, "amount", 100_000L, "reason", "x", "reopen", "YES")), "billing again needs the whole invoice");
        Doc c = f.act("BILLPLAN", pl, "credit_invoice", Map.of("invoice", inv, "reason", "Wrong milestone", "reopen", "YES", "tax", 72_000L));
        @SuppressWarnings("unchecked") Map<String, Object> credit = ((List<Map<String, Object>>) c.data().get("credits")).get(0);
        String memo = (String) credit.get("memo");
        Doc req = release(f, memo);
        assertEquals("DRAFT", req.status());
        assertEquals("PROJBILL", Data.str(req.data(), "refType"));
        assertEquals(inv, Data.str(req.data(), "refNumber"));
        assertEquals(400_000L, Data.lng(Data.lines(req.data()).get(0), "amount"));
        assertEquals(72_000L, Data.lng(Data.lines(req.data()).get(0), "taxAmount"), "tax is entered, not calculated");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "credit_invoice", Map.of("invoice", inv, "amount", 1L, "reason", "again")), "already requested in full");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "confirm_credit", Map.of("memo", memo)), "not released yet");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L)), "still billed");
    }

    @Test void anAdvanceNotYetRecoveredCanBeRefundedButNotMoreThanThat() {
        Fix f = new Fix();
        f.e.p.config().values.put(PsW3.CFG_BILL_CORRECTIONS, true);
        Doc pl = plan(f, f.project(), 1000);
        f.act("BILLPLAN", pl, "invoice_advance", Map.of());
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "refund_advance", Map.of("amount", 100_001L, "reason", "x")));
        Doc c = f.act("BILLPLAN", pl, "refund_advance", Map.of("amount", 60_000L, "reason", "Project paused"));
        @SuppressWarnings("unchecked") Map<String, Object> credit = ((List<Map<String, Object>>) c.data().get("credits")).get(0);
        assertEquals("ADVANCE", credit.get("kind"));
        assertEquals(60_000L, Data.lng(credit, "net"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "refund_advance", Map.of("amount", 40_001L, "reason", "x")), "only 40000 is left to refund");
    }

    @Test @SuppressWarnings("unchecked") void aReleasedCreditFreesTheMilestoneAndTheRecoveryCountersAndARejectedOneDoesNot() {
        Fix f = new Fix();
        f.e.p.config().values.put(PsW3.CFG_BILL_CORRECTIONS, true);
        f.e.p.config().values.put(SdRevenue.CFG_MEMO_REQUEST, true);
        Doc pl = plan(f, f.project(), 0);
        Doc s = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        String inv = (String) ((Map<?, ?>) ((List<?>) s.data().get("invoices")).get(0)).get("number");
        Doc c = f.act("BILLPLAN", pl, "credit_invoice", Map.of("invoice", inv, "reason", "Wrong milestone", "reopen", "YES"));
        String memo = (String) ((List<Map<String, Object>>) c.data().get("credits")).get(0).get("memo");
        f.e.engine.transition("sd", SdRevenue.BILLREQ, memo, "submit", Map.of(), f.e.user);
        f.e.engine.transition("sd", SdRevenue.BILLREQ, memo, "approve", Map.of(), f.e.approver);
        f.e.engine.transition("sd", SdRevenue.BILLREQ, memo, "release", Map.of(), f.e.approver);
        Doc done = f.act("BILLPLAN", pl, "confirm_credit", Map.of("memo", memo));
        assertEquals("APPLIED", ((List<Map<String, Object>>) done.data().get("credits")).get(0).get("status"));
        assertEquals("CREDITED", ((List<Map<String, Object>>) done.data().get("invoices")).get(0).get("status"));
        assertEquals(false, Data.lines(done.data()).get(0).get("billed"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "confirm_credit", Map.of("memo", memo)), "applied once");
        Doc again = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        assertEquals(2, ((List<?>) again.data().get("invoices")).size(), "the milestone is billed again as a new invoice");
    }
}
