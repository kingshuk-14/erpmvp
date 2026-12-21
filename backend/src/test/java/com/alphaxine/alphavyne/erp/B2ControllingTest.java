package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoB2;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.ProfitabilitySource;
import com.alphaxine.alphavyne.co.internal.service.CoB2Jobs;
import com.alphaxine.alphavyne.fi.api.BusinessEvents;
import com.alphaxine.alphavyne.fi.api.PostingRequest;
import com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 Controlling over the real services (in-memory stores): order report (CO-028), exports and PDF (CO-064, CO-079), approval routing (CO-075), scheduled allocation (CO-080), profitability reconciliation (CO-052). */
class B2ControllingTest {
    static final class Fix {
        final B2Env e = B2Env.inMemory();

        Fix() {
            for (String cc : new String[] {"CC-ADM", "CC-R1", "CC-R2"})
                e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(cc, true, Map.of("name", cc, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        Doc order(String name, long budget) {
            return e.create("co", CoDocTypes.INTORDER, m("name", name, "orderType", "CAMPAIGN", "companyCode", "1000", "costCentre", "CC-R1", "budget", budget, "currency", "INR", "validFrom", "2026-11-01", "receiverCostCentre", "CC-R1"), null);
        }

        void actual(String cc, String date, long amt, String order) {
            Map<String, Object> h = m("costCentre", cc, "companyCode", "1000", "postingDate", date, "costElement", "520100", "amount", amt, "currency", "INR", "description", "Cost (test)");
            if (order != null) h.put("internalOrder", order);
            e.create("co", CoDocTypes.ACTUAL, h, null);
        }

        Doc cycle() { return e.create("co", CoDocTypes.CYCLE, m("name", "Admin to projects (test)", "senderCostCentre", "CC-ADM"), List.of(m("receiverCostCentre", "CC-R1", "weight", 3L), m("receiverCostCentre", "CC-R2", "weight", 1L))); }
    }

    @Test @SuppressWarnings("unchecked") void orderReportListsEveryOrderWithBudgetCollectedAndOverrunAndExportsIt() {
        Fix f = new Fix();
        Doc o1 = f.order("Campaign A", 100_000L), o2 = f.order("Campaign B", 50_000L);
        f.e.act("co", CoDocTypes.INTORDER, o1, "release", Map.of());
        f.e.act("co", CoDocTypes.INTORDER, o2, "release", Map.of());
        f.actual("CC-R1", "2026-11-10", 30_000L, o1.number());
        Map<String, Object> r = f.e.coB2.orderReport("1000", null);
        assertEquals(2L, r.get("orders"));
        assertEquals(150_000L, r.get("totalBudget"));
        assertEquals(30_000L, r.get("totalCollected"));
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        assertEquals(70_000L, rows.get(0).get("remainingBudget"));
        assertEquals(3000L, rows.get(0).get("usedBp"));
        assertEquals(0L, r.get("overBudgetOrders"));
        assertEquals(1, ((List<?>) f.e.coB2.orderReport("1000", "PLANNED").get("rows")).size() + 1, "both are released: none is PLANNED");
        assertTrue(f.e.coB2.orderCsv(r).startsWith("order,name,status"));
        assertTrue(PdfBuilder.textOf(f.e.coB2.orderPdf(r, "Alphaxine (test)", "")).contains("Internal order report"));
        f.actual("CC-ADM", "2026-11-12", 5_000L, null);
        String csv = f.e.coB2.actualsCsv("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), "CC-ADM");
        assertTrue(csv.contains("CC-ADM") && !csv.contains("CC-R1"));
    }

    @Test void allocationExecutionGoesThroughAnApprovalChainOnlyWhenNamedInTheSwitch() {
        Fix f = new Fix();
        f.actual("CC-ADM", "2026-11-10", 40_000L, null);
        Doc cyc = f.cycle();
        f.e.chain("co.ALLOCRUN", "co.allocrun.execute");
        Doc direct = f.e.create("co", CoDocTypes.RUN, m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        assertEquals("EXECUTED", f.e.act("co", CoDocTypes.RUN, direct.number(), "execute", f.e.user).status(), "switch blank: direct, even with a chain configured");
        f.e.act("co", CoDocTypes.RUN, direct.number(), "reverse", f.e.user);
        f.cfg(CoB2.CFG_APPROVAL_ACTIONS, "ALLOCRUN.execute");
        Doc routed = f.e.create("co", CoDocTypes.RUN, m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        assertEquals("IN_APPROVAL", f.e.act("co", CoDocTypes.RUN, routed.number(), "execute", f.e.user).status());
        assertEquals("EXECUTED", f.e.approve("co", CoDocTypes.RUN, routed.number()).status());
    }

    @Test void theScheduledJobRunsEachConfiguredCycleOncePerPreviousMonthAndOnlyWhenOptedIn() {
        Fix f = new Fix();
        f.actual("CC-ADM", "2026-10-10", 40_000L, null);
        Doc cyc = f.cycle();
        f.e.refs.create("co", CoB2.SCHEDULED_CYCLE, new Change("MONTHLY-1", true, m("companyCode", "1000", "cycle", cyc.number())), f.e.user);
        CoB2Jobs job = new CoB2Jobs(f.e.p.records(), f.e.p.config(), f.e.engine, f.e.p.clock());
        assertTrue(job.runOnce().isEmpty(), "switch off");
        f.cfg(CoB2.CFG_JOB_ALLOC, true);
        List<String> done = job.runOnce();
        assertEquals(1, done.size());
        assertTrue(done.get(0).contains("2026-10") && done.get(0).contains("EXECUTED"), done.toString());
        assertTrue(job.runOnce().isEmpty(), "a second pass finds the run and does nothing");
    }

    @Test void profitabilityRevenueIsComparedWithTheLedgerAndAnyDifferenceIsShown() {
        Fix f = new Fix();
        String c = f.e.fiEnv.partner("CUSTOMER");
        f.e.fiEnv.posting.post(new PostingRequest(BusinessEvents.SALES_BILLING, "1000", LocalDate.parse("2026-11-05"), "INR", "sd", "SD_BILLING", "B-1", c, null, null, Map.of(), List.of(new PostingRequest.Item("GROSS", 100_000L), new PostingRequest.Item("NET", 100_000L)), List.of(), "sd"));
        f.e.paSources.add((company, from, to) -> List.of(new ProfitabilitySource.Fact("SD", ProfitabilitySource.Kind.REVENUE, "B-1", LocalDate.parse("2026-11-05"), "INR", "P", c, null, null, 90_000L),
                new ProfitabilitySource.Fact("SD", ProfitabilitySource.Kind.REVENUE, "B-2", LocalDate.parse("2026-11-06"), "USD", "P", c, null, null, 500L)));
        Map<String, Object> r = f.e.coB2.paReconciliation("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"));
        assertEquals(100_000L, r.get("ledgerTotal"));
        assertEquals(90_000L, r.get("profitabilityTotal"));
        assertEquals(10_000L, r.get("difference"));
        assertEquals(false, r.get("matched"));
        assertEquals(1L, r.get("factsInOtherCurrency"));
        f.cfg(CoB2.CFG_PA_TOLERANCE, 10_000L);
        assertEquals(true, f.e.coB2.paReconciliation("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30")).get("matched"));
        f.cfg(CoB2.CFG_PA_REVENUE_ACCOUNTS, "410200");
        assertEquals(0L, f.e.coB2.paReconciliation("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30")).get("ledgerTotal"), "only the listed accounts count");
    }
}
