package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Project-to-profit depth over the real services (in-memory stores): milestone billing through Sales into the receivable, earned value, change orders with re-baselining, stage gates. Clock fixed at 2026-11-19. */
class PsProjectToProfitTest {
    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final String customer;

        Fix() {
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
            customer = e.partner("CUSTOMER");
        }

        static Map<String, Object> w(String code, String name, String parent, Long budget, String start, String finish) {
            Map<String, Object> m = ErpEnv.m("wbs", code, "name", name);
            if (parent != null) m.put("parent", parent);
            if (budget != null) m.put("budget", budget);
            if (start != null) m.put("start", start);
            if (finish != null) m.put("finish", finish);
            return m;
        }

        /** Two leaves: 1.1 Design 100,000 (Oct 1 - Dec 31, linear) and 1.2 Build 300,000 (Nov 1 - Mar 31). */
        Doc project() {
            Map<String, Object> h = ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", customer);
            Doc p = e.create("ps", PsDocTypes.PROJECT, h, List.of(w("1", "Works", null, null, null, null), w("1.1", "Design", "1", 100_000L, "2026-10-01", "2026-12-31"), w("1.2", "Build", "1", 300_000L, "2026-11-01", "2027-03-31")));
            return e.act("ps", PsDocTypes.PROJECT, p.number(), "release", e.user);
        }

        Doc book(Doc p, String wbs, long amount, String date) {
            return e.create("ps", PsDocTypes.COST, ErpEnv.m("project", p.number(), "wbs", wbs, "companyCode", "1000", "postingDate", date, "amount", amount, "currency", "INR", "costElement", "Subcontract (demo)"), null);
        }

        Doc progress(Doc p, String asOf, Object... wbsPct) {
            List<Map<String, Object>> lines = new java.util.ArrayList<>();
            for (int i = 0; i + 1 < wbsPct.length; i += 2) lines.add(ErpEnv.m("wbs", wbsPct[i], "percentBp", wbsPct[i + 1]));
            return e.create("ps", PsDocTypes.PROGRESS, ErpEnv.m("project", p.number(), "asOf", asOf), lines);
        }

        Doc act(String kind, Doc d, String action, Map<String, Object> params) { return e.engine.transition("ps", kind, d.number(), action, params, e.user); }

        Doc get(String kind, Doc d) { return e.engine.get("ps", kind, d.number(), e.user); }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> row(Map<String, Object> report, String wbs) { return ((List<Map<String, Object>>) report.get("rows")).stream().filter(r -> wbs.equals(r.get("wbs"))).findFirst().orElseThrow(); }

    // ---- PS-004 ---------------------------------------------------------------------------------------------------------------------------

    @Test void earnedValueAtWbsAndProjectLevel() {
        Fix f = new Fix();
        Doc p = f.project();
        f.book(p, "1.1", 60_000L, "2026-11-10");
        f.book(p, "1.2", 20_000L, "2026-11-12");
        f.book(p, "1.2", 90_000L, "2026-12-30");   // after the report date
        assertThrows(PlatformException.Invalid.class, () -> f.progress(p, "2026-11-19", "1", 5000L), "progress on a leaf element only");
        assertThrows(PlatformException.Invalid.class, () -> f.progress(p, "2026-11-19", "1.1", 12000L), "0 to 100 %");
        assertThrows(PlatformException.Invalid.class, () -> f.progress(p, "2026-12-31", "1.1", 100L), "not in the future");
        f.progress(p, "2026-11-19", "1.1", 5000L, "1.2", 1000L);
        Map<String, Object> r = f.e.evm.report(p.number(), java.time.LocalDate.parse("2026-11-19"));
        Map<String, Object> d = row(r, "1.1"), b = row(r, "1.2");
        // Design: Oct 1 - Dec 31 = 92 days, 50 elapsed to Nov 19 inclusive -> 100,000 * 50/92 = 54,348; earned 50 % = 50,000; actual 60,000
        assertEquals(54_348L, ((Number) d.get("bcws")).longValue());
        assertEquals(50_000L, ((Number) d.get("bcwp")).longValue());
        assertEquals(60_000L, ((Number) d.get("acwp")).longValue());
        assertEquals(-10_000L, ((Number) d.get("cv")).longValue());
        assertEquals(-4_348L, ((Number) d.get("sv")).longValue());
        PmDepthTest.eq(0.8333, d.get("cpi"));
        PmDepthTest.eq(0.9200, d.get("spi"));
        assertEquals(120_000L, ((Number) d.get("eac")).longValue(), "BAC / CPI = 100,000 / 0.8333");
        assertEquals(60_000L, ((Number) d.get("etc")).longValue());
        assertEquals(-20_000L, ((Number) d.get("vac")).longValue());
        // Build: Nov 1 - Mar 31 = 151 days, 19 elapsed -> 300,000 * 19/151 = 37,748; earned 10 % = 30,000; actual 20,000 (the December booking is not yet incurred)
        assertEquals(37_748L, ((Number) b.get("bcws")).longValue());
        assertEquals(30_000L, ((Number) b.get("bcwp")).longValue());
        assertEquals(20_000L, ((Number) b.get("acwp")).longValue());
        PmDepthTest.eq(1.5, b.get("cpi"));
        assertEquals(200_000L, ((Number) b.get("eac")).longValue());
        // the parent and the project are sums of their leaves
        Map<String, Object> works = row(r, "1"), t = (Map<String, Object>) r.get("total");
        assertEquals(400_000L, ((Number) works.get("bac")).longValue());
        assertEquals(80_000L, ((Number) works.get("bcwp")).longValue());
        assertEquals(80_000L, ((Number) works.get("acwp")).longValue());
        assertEquals(((Number) works.get("bcws")).longValue(), ((Number) t.get("bcws")).longValue());
        PmDepthTest.eq(1.0, t.get("cpi"));
        assertEquals(400_000L, ((Number) t.get("eac")).longValue());
        // by the end of December the late booking counts; budget-method EAC changes the estimate
        Map<String, Object> later = f.e.evm.report(p.number(), java.time.LocalDate.parse("2026-12-31"));
        assertEquals(110_000L, ((Number) row(later, "1.2").get("acwp")).longValue(), "the December booking counts by then");
        f.e.p.config().values.put("ps.evm.eac_method", "BUDGET");
        Map<String, Object> bm = f.e.evm.report(p.number(), java.time.LocalDate.parse("2026-11-19"));
        assertEquals(60_000L + 100_000L - 50_000L, ((Number) row(bm, "1.1").get("eac")).longValue(), "ACWP + BAC - BCWP");
        // cost without progress has no meaningful CPI-based estimate
        Fix g = new Fix();
        Doc q = g.project();
        g.book(q, "1.1", 10_000L, "2026-11-10");
        assertEquals(null, row(g.e.evm.report(q.number(), java.time.LocalDate.parse("2026-11-19")), "1.1").get("eac"));
    }

    // ---- PS-003 ---------------------------------------------------------------------------------------------------------------------------

    static Doc plan(Fix f, Doc p, long advanceBp, long retentionBp, List<Map<String, Object>> lines) {
        return f.e.create("ps", PsDocTypes.BILLPLAN, ErpEnv.m("project", p.number(), "contractValue", 1_000_000L, "advanceBp", advanceBp, "retentionBp", retentionBp), lines);
    }

    static Map<String, Object> ms(String name, long bp, String wbs) {
        Map<String, Object> m = ErpEnv.m("name", name, "percentBp", bp);
        if (wbs != null) m.put("wbs", wbs);
        return m;
    }

    @Test void milestoneBillingWithAdvanceStageRecoveryAndRetentionThroughSales() {
        Fix f = new Fix();
        Doc p = f.project();
        assertThrows(PlatformException.Invalid.class, () -> plan(f, p, 0, 0, List.of(ms("A", 4000, null), ms("B", 5000, null))), "stages total 100 %");
        assertThrows(PlatformException.Invalid.class, () -> plan(f, p, 6000, 5000, List.of(ms("A", 10000, null))), "advance and retention exceed a stage");
        Doc pl = plan(f, p, 2000, 1000, List.of(ms("Design done", 3000, "1.1"), ms("Build done", 7000, null)));
        assertThrows(PlatformException.Invalid.class, () -> plan(f, p, 0, 0, List.of(ms("A", 10000, null))), "one plan per project");
        assertEquals(200_000L, Data.lng(pl.data(), "advanceAmount"));
        assertEquals(300_000L, Data.lng(Data.lines(pl.data()).get(0), "gross"));
        f.act("BILLPLAN", pl, "activate", Map.of());
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L)), "not achieved");
        // evidence: the WBS element must be reported 100 % complete
        f.progress(p, "2026-11-19", "1.1", 6000L);
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off 1")), "60 % complete");
        f.progress(p, "2026-11-19", "1.1", 10000L);
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "Sign-off 1 (demo)"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L)), "advance first");
        // advance
        Doc a = f.act("BILLPLAN", pl, "invoice_advance", Map.of("tax", 36_000L));
        @SuppressWarnings("unchecked") Map<String, Object> adv = ((List<Map<String, Object>>) a.data().get("invoices")).get(0);
        assertEquals("ADVANCE", adv.get("kind"));
        Doc advDoc = f.e.engine.get("sd", SdDocTypes.PROJBILL, (String) adv.get("number"), f.e.user);
        assertEquals(236_000L, advDoc.amount(), "net 200,000 plus the tax the user entered");
        assertEquals(f.customer, advDoc.partnerId());
        assertEquals(236_000L, f.e.receivables.residualOf("1000", Data.str(advDoc.data(), "fiNumber")), "the invoice sits on the customer's receivable");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "invoice_advance", Map.of()), "once");
        // stage 1: gross 300,000 - advance recovery 20 % x 300,000/1,000,000 of the 200,000 advance = 60,000 - retention 10 % = 30,000
        Doc s1 = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        Map<String, Object> l1 = Data.lines(s1.data()).get(0);
        assertEquals(60_000L, Data.lng(l1, "recovery"));
        assertEquals(30_000L, Data.lng(l1, "retention"));
        assertEquals(210_000L, Data.lng(l1, "net"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L)), "already invoiced");
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "release_retention", Map.of()), "retention waits for every stage");
        // stage 2 (last): the recovery is exactly what is left of the advance
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 2L, "on", "2026-11-19", "evidence", "Handover certificate (demo)"));
        Doc s2 = f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 2L));
        Map<String, Object> l2 = Data.lines(s2.data()).get(1);
        assertEquals(140_000L, Data.lng(l2, "recovery"));
        assertEquals(70_000L, Data.lng(l2, "retention"));
        assertEquals(490_000L, Data.lng(l2, "net"));
        assertEquals(200_000L, Data.lng(s2.data(), "advanceRecovered"), "the advance is fully recovered");
        assertEquals(100_000L, Data.lng(s2.data(), "retentionHeld"));
        // what has been invoiced in total equals the contract value less the retention still held
        assertEquals(1_000_000L - 100_000L, 200_000L + Data.lng(l1, "net") + Data.lng(l2, "net"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "release_retention", Map.of("amount", 150_000L)), "more than held");
        Doc rel = f.act("BILLPLAN", pl, "release_retention", Map.of("amount", 100_000L));
        assertEquals(100_000L, Data.lng(rel.data(), "retentionReleased"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "release_retention", Map.of()), "nothing outstanding");
        // an invoice can be cancelled while its receivable is open; stages cannot be cancelled after the retention release
        @SuppressWarnings("unchecked") List<Map<String, Object>> invs = (List<Map<String, Object>>) rel.data().get("invoices");
        String retInv = (String) invs.get(invs.size() - 1).get("number");
        Doc c = f.act("BILLPLAN", pl, "cancel_invoice", Map.of("invoice", retInv, "reason", "Issued too early (demo)"));
        assertEquals(0L, Data.lng(c.data(), "retentionReleased"));
        assertEquals("CANCELLED", f.e.engine.get("sd", SdDocTypes.PROJBILL, retInv, f.e.user).status());
        assertEquals(0L, f.e.receivables.residualOf("1000", Data.str(f.e.engine.get("sd", SdDocTypes.PROJBILL, retInv, f.e.user).data(), "fiNumber")), "the receivable is reversed");
        String s1Inv = (String) invs.get(1).get("number");
        Doc c1 = f.act("BILLPLAN", pl, "cancel_invoice", Map.of("invoice", s1Inv, "reason", "Wrong rate (demo)"));
        assertEquals(false, Data.lines(c1.data()).get(0).get("billed"), "the milestone can be invoiced again");
        assertEquals(70_000L, Data.lng(c1.data(), "retentionHeld"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdDocTypes.PROJBILL, ErpEnv.m("companyCode", "1000", "customer", f.customer, "docDate", "2026-11-19", "currency", "INR"), null), "project invoices cannot be typed in");
    }

    @Test void aPlanNeedsACustomerOnTheProject() {
        Fix f = new Fix();
        Doc p = f.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "No customer (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(Fix.w("1", "Work", null, 10L, null, null)));
        assertThrows(PlatformException.Invalid.class, () -> plan(f, p, 0, 0, List.of(ms("A", 10000, null))));
    }

    // ---- PS-007 ---------------------------------------------------------------------------------------------------------------------------

    @Test void changeOrderReBaselinesBudgetScheduleAndTheBillingPlanWithApproval() {
        Fix f = new Fix();
        Doc p = f.project();
        Doc pl = plan(f, p, 0, 0, List.of(ms("All", 10000, null)));
        f.act("BILLPLAN", pl, "activate", Map.of());
        f.book(p, "1.1", 40_000L, "2026-11-10");
        java.util.function.Function<List<Map<String, Object>>, Doc> co = lines -> f.e.create("ps", PsDocTypes.CHANGE, ErpEnv.m("project", p.number(), "title", "Extra scope (demo)", "reason", "Customer instruction 7", "contractDelta", 50_000L, "newEndDate", "2027-04-30"), lines);
        assertThrows(PlatformException.Invalid.class, () -> co.apply(List.of(ErpEnv.m("wbs", "1.1", "budgetDelta", -70_000L))), "cannot cut below the 40,000 already booked");
        assertThrows(PlatformException.Invalid.class, () -> co.apply(List.of(ErpEnv.m("wbs", "1", "budgetDelta", 1L))), "leaf elements only");
        Doc c = co.apply(List.of(ErpEnv.m("wbs", "1.1", "budgetDelta", 20_000L, "newFinish", "2027-01-31"), ErpEnv.m("wbs", "1.2", "budgetDelta", 30_000L)));
        assertEquals(50_000L, Data.lng(c.data(), "budgetImpact"));
        assertEquals(400_000L, Data.lng(c.data(), "budgetBefore"));
        f.e.chain("ps.CHANGEORDER", "workflow.approval.level1");
        Doc waiting = f.act("CHANGEORDER", c, "approve", Map.of());
        assertEquals("IN_APPROVAL", waiting.status(), "the configured approval chain applies");
        assertEquals(400_000L, Data.lng(f.get("PROJECT", p).data(), "totalBudget"), "nothing changes before approval");
        Doc done = f.e.approve("ps", PsDocTypes.CHANGE, c.number());
        assertEquals("APPROVED", done.status());
        Doc prj = f.get("PROJECT", p);
        assertEquals(450_000L, Data.lng(prj.data(), "totalBudget"));
        assertEquals("2027-04-30", Data.str(prj.data(), "endDate"));
        Map<String, Object> design = Data.lines(prj.data()).stream().filter(l -> "1.1".equals(Data.str(l, "wbs"))).findFirst().orElseThrow();
        assertEquals(120_000L, Data.lng(design, "budget"));
        assertEquals("2027-01-31", Data.str(design, "finish"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> bl = (List<Map<String, Object>>) prj.data().get("baselines");
        assertEquals(2, bl.size(), "the original baseline and version 1");
        assertEquals(400_000L, Data.lng(bl.get(0), "totalBudget"));
        assertEquals(c.number(), bl.get(1).get("changeOrder"));
        Doc plan2 = f.get("BILLPLAN", pl);
        assertEquals(1_050_000L, Data.lng(plan2.data(), "contractValue"));
        Map<String, Object> variation = Data.lines(plan2.data()).get(1);
        assertEquals("VARIATION", variation.get("kind"));
        assertEquals(50_000L, Data.lng(variation, "gross"));
        // planned value follows the new baseline
        assertEquals(450_000L, Data.lng(f.e.evm.report(p.number(), java.time.LocalDate.parse("2027-05-01")).get("total") instanceof Map<?, ?> t ? (Map<String, Object>) t : Map.of(), "bac"));
        // a variation milestone is billed like any stage
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 2L, "on", "2026-11-19", "evidence", "Instruction 7 executed"));
        assertEquals(50_000L, Data.lng(Data.lines(f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 2L)).data()).get(1), "net"));
        Doc rejected = f.e.engine.transition("ps", PsDocTypes.CHANGE, co.apply(List.of(ErpEnv.m("wbs", "1.2", "budgetDelta", 1L))).number(), "reject", Map.of("reason", "not agreed (demo)"), f.e.user);
        assertEquals("REJECTED", rejected.status());
    }

    // ---- PS-010 ---------------------------------------------------------------------------------------------------------------------------

    @Test void stageGatesArePassedInSequenceAndBlockCostAndBilling() {
        Fix f = new Fix();
        f.e.refs.create("ps", PsDocTypes.STAGE_GATE, new ReferenceService.Change("G1", true, Map.of("name", "Concept approved", "sequence", 1L, "criteria", "Business case signed\nBudget confirmed", "blocksCost", true)), f.e.user);
        f.e.refs.create("ps", PsDocTypes.STAGE_GATE, new ReferenceService.Change("G2", true, Map.of("name", "Ready to bill", "sequence", 2L, "criteria", "Design review done", "blocksBilling", true)), f.e.user);
        Doc p = f.project();
        assertThrows(PlatformException.Invalid.class, () -> f.book(p, "1.1", 1_000L, "2026-11-10"), "G1 blocks cost until passed");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsDocTypes.GATEREVIEW, ErpEnv.m("project", p.number(), "gate", "G2"), null), "G1 comes first");
        Doc r1 = f.e.create("ps", PsDocTypes.GATEREVIEW, ErpEnv.m("project", p.number(), "gate", "G1"), null);
        assertEquals(2, Data.lines(r1.data()).size(), "criteria are copied onto the review");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("ps", PsDocTypes.GATEREVIEW, ErpEnv.m("project", p.number(), "gate", "G1"), null), "one open review per gate");
        assertThrows(PlatformException.Invalid.class, () -> f.act("GATEREVIEW", r1, "pass", Map.of()), "criteria not met");
        Doc met = f.e.engine.update("ps", PsDocTypes.GATEREVIEW, r1.number(), ErpEnv.m("project", p.number(), "gate", "G1"), List.of(ErpEnv.m("criterion", "Business case signed", "met", "YES", "evidence", "BC-1"), ErpEnv.m("criterion", "Budget confirmed", "met", "YES")), r1.version(), f.e.user);
        f.e.chain("ps.GATEREVIEW", "workflow.approval.level1");
        assertEquals("IN_APPROVAL", f.act("GATEREVIEW", met, "pass", Map.of()).status());
        assertEquals("IN_APPROVAL", f.e.gates.status(p.number()).get("gates") instanceof List<?> l ? String.valueOf(((Map<?, ?>) l.get(0)).get("state")) : "", "waiting until the approver decides");
        f.e.approve("ps", PsDocTypes.GATEREVIEW, r1.number());
        assertEquals("POSTED", f.book(p, "1.1", 1_000L, "2026-11-10").status(), "cost is open after G1");
        // G2 blocks billing
        Doc pl = plan(f, p, 0, 0, List.of(ms("All", 10000, null)));
        f.act("BILLPLAN", pl, "activate", Map.of());
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "x"));
        assertThrows(PlatformException.Invalid.class, () -> f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L)), "G2 not passed");
        Doc r2 = f.e.create("ps", PsDocTypes.GATEREVIEW, ErpEnv.m("project", p.number(), "gate", "G2"), null);
        Doc failed = f.e.engine.transition("ps", PsDocTypes.GATEREVIEW, r2.number(), "fail", Map.of("reason", "Design review open (demo)"), f.e.user);
        assertEquals("FAILED", failed.status());
        Doc r3 = f.e.create("ps", PsDocTypes.GATEREVIEW, ErpEnv.m("project", p.number(), "gate", "G2"), null);
        f.e.engine.update("ps", PsDocTypes.GATEREVIEW, r3.number(), ErpEnv.m("project", p.number(), "gate", "G2"), List.of(ErpEnv.m("criterion", "Design review done", "met", "YES")), r3.version(), f.e.user);
        assertEquals("IN_APPROVAL", f.act("GATEREVIEW", f.get("GATEREVIEW", r3), "pass", Map.of()).status());
        assertNotNull(f.e.approve("ps", PsDocTypes.GATEREVIEW, r3.number()));
        assertEquals("PASSED", f.get("GATEREVIEW", r3).status());
        assertTrue(Data.lng(Data.lines(f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L)).data()).get(0), "net") > 0, "billing is open after G2");
        @SuppressWarnings("unchecked") List<Map<String, Object>> gs = (List<Map<String, Object>>) f.e.gates.status(p.number()).get("gates");
        assertEquals("PASSED", gs.get(0).get("state"));
        assertEquals("PASSED", gs.get(1).get("state"));
    }

    // ---- PS-002 / PS-011 --------------------------------------------------------------------------------------------------------------------

    @Test void portfolioRollsUpProjectsWithHealthGroupingAndCompanyScope() {
        Fix f = new Fix();
        Doc a = f.project();   // site-less, 400,000 budget
        f.book(a, "1.1", 60_000L, "2026-11-10");
        f.progress(a, "2026-11-19", "1.1", 5000L, "1.2", 1000L);
        Map<String, Object> h = ErpEnv.m("name", "Warehouse (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", f.customer, "site", "Pune", "manager", "R. Rao (demo)");
        Doc b = f.e.create("ps", PsDocTypes.PROJECT, h, List.of(Fix.w("1", "Shell", null, 200_000L, "2026-10-01", "2027-03-31")));
        f.e.act("ps", PsDocTypes.PROJECT, b.number(), "release", f.e.user);
        f.book(b, "1", 50_000L, "2026-11-12");
        f.progress(b, "2026-11-19", "1", 5000L);   // 100,000 earned for 50,000 spent: well ahead on cost
        List<Doc> mine = f.e.engine.list("ps", PsDocTypes.PROJECT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PsDocTypes.PROJECT), f.e.user);
        Map<String, Object> r = f.e.portfolio.rollup(mine, null, null, "site", java.time.LocalDate.parse("2026-11-19"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(2, rows.size());
        Map<String, Object> ra = rows.stream().filter(x -> a.number().equals(x.get("project"))).findFirst().orElseThrow(), rb = rows.stream().filter(x -> b.number().equals(x.get("project"))).findFirst().orElseThrow();
        assertEquals("RED", ra.get("health"), "CPI 1.33 but SPI 0.87 is below the red threshold 0.90");
        assertEquals("GREEN", rb.get("health"), "CPI 2.0, SPI near 1");
        @SuppressWarnings("unchecked") Map<String, Object> tot = ((List<Map<String, Object>>) r.get("totalsByCurrency")).get(0);
        assertEquals("INR", tot.get("currency"));
        assertEquals(600_000L, ((Number) tot.get("bac")).longValue());
        assertEquals(110_000L, ((Number) tot.get("acwp")).longValue());
        assertEquals(180_000L, ((Number) tot.get("bcwp")).longValue());
        PmDepthTest.eq(1.6364, tot.get("cpi"));
        assertEquals(1L, ((Number) tot.get("red")).longValue());
        assertEquals(((Number) tot.get("eac")).longValue() - 110_000L, ((Number) tot.get("etc")).longValue(), "ETC = EAC - ACWP over the projects that have an estimate");
        @SuppressWarnings("unchecked") List<Map<String, Object>> groups = (List<Map<String, Object>>) r.get("groups");
        assertEquals(List.of("(none)", "Pune"), groups.stream().map(x -> x.get("group")).toList());
        assertEquals(1, f.e.portfolio.rollup(mine, "pune", null, null, null).get("rows") instanceof List<?> l ? l.size() : -1, "site filter");
        assertThrows(PlatformException.Invalid.class, () -> f.e.portfolio.rollup(mine, null, null, "colour", null));
        // billing and gate columns
        Doc pl = plan(f, b, 0, 0, List.of(ms("All", 10000, null)));
        f.act("BILLPLAN", pl, "activate", Map.of());
        f.act("BILLPLAN", pl, "achieve", Map.of("line", 1L, "on", "2026-11-19", "evidence", "x"));
        f.act("BILLPLAN", pl, "invoice_stage", Map.of("line", 1L));
        @SuppressWarnings("unchecked") Map<String, Object> rb2 = ((List<Map<String, Object>>) f.e.portfolio.rollup(mine, "Pune", null, null, null).get("rows")).get(0);
        assertEquals(1_000_000L, ((Number) rb2.get("contractValue")).longValue());
        assertEquals(1_000_000L, ((Number) rb2.get("invoiced")).longValue());
        // company scope: a user without the company sees no rows because the engine list is already filtered
        assertEquals(0, ((List<?>) f.e.portfolio.rollup(List.of(), null, null, null, null).get("rows")).size());
    }
}
