package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.internal.config.CoModuleConfig;
import com.alphaxine.alphavyne.co.internal.service.ProfitabilityService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import com.alphaxine.alphavyne.ps.internal.service.ProjectProfitabilitySource;
import com.alphaxine.alphavyne.sd.api.ProjectBillingApi;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.internal.service.SalesProfitabilitySource;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-004 profitability analysis, CO-002 internal orders with settlement, CO-005 driver-based planning and rolling forecast, CO-008 variance dashboard (in-memory real services, hand-computed figures). */
class CoProfitPlanTest {
    private static void cc(ErpEnv e, String code) { e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change(code, true, Map.of("name", code, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user); }

    private static Doc sellAndBill(SalesExtFixture f, String customer, String channel, long qty, long price) {
        Map<String, Object> h = ErpEnv.m("companyCode", "1000", "customer", customer, "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR");
        if (channel != null) h.put("channel", channel);
        Doc o = f.e.create("sd", SdDocTypes.ORDER, h, List.of(ErpEnv.m("material", f.goods, "qty", qty, "uom", "EA", "unitPrice", price)));
        f.e.act("sd", SdDocTypes.ORDER, o.number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        Doc b = f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user);
        return f.e.act("sd", SdDocTypes.BILLING, b.number(), "post", f.e.user);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> row(Map<String, Object> r, String key) { return ((List<Map<String, Object>>) r.get("rows")).stream().filter(x -> key.equals(x.get("key"))).findFirst().orElseThrow(); }

    // ---- CO-004 ---------------------------------------------------------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    void contributionMarginByCustomerChannelProductAndProjectFromBillingCogsAndProjectCosts() {
        SalesExtFixture f = new SalesExtFixture();   // unit cost of goods 40.00
        ProfitabilityService svc = new ProfitabilityService(List.of(new SalesProfitabilitySource(f.e.p.records()), new ProjectProfitabilitySource(f.e.p.records())));
        Doc b1 = sellAndBill(f, f.customer, "ONLINE", 10, 8_000L);   // revenue 80,000, cogs 40,000
        sellAndBill(f, f.other, null, 10, 5_000L);                    // revenue 50,000, cogs 40,000, channel DIRECT
        // return 2 pieces of the first sale and credit them: revenue -16,000, cogs -8,000
        Doc rma = f.e.create("sd", SdDocTypes.RETURN, ErpEnv.m("companyCode", "1000", "billing", b1.number(), "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-20", "reason", "damaged (demo)"), List.of(ErpEnv.m("billingLine", 1L, "qty", 2L)));
        f.e.act("sd", SdDocTypes.RETURN, rma.number(), "receive", f.e.user);
        Doc cm = f.e.sdFlows.creditMemoFromReturn(rma.number(), null, f.e.user);
        f.e.act("sd", SdDocTypes.CREDIT_MEMO, cm.number(), "post", f.e.user);

        Map<String, Object> byCust = svc.analyse("1000", null, null, "customer", null);
        Map<String, Object> c1 = row(byCust, f.customer), c2 = row(byCust, f.other);
        assertEquals(64_000L, Data.lng(c1, "revenue")); assertEquals(32_000L, Data.lng(c1, "cogs")); assertEquals(32_000L, Data.lng(c1, "margin")); assertEquals(5_000L, Data.lng(c1, "marginBp"));
        assertEquals(50_000L, Data.lng(c2, "revenue")); assertEquals(40_000L, Data.lng(c2, "cogs")); assertEquals(10_000L, Data.lng(c2, "margin")); assertEquals(2_000L, Data.lng(c2, "marginBp"));
        assertEquals(f.customer, ((List<Map<String, Object>>) byCust.get("rows")).get(0).get("key"), "highest margin first");
        Map<String, Object> total = ((List<Map<String, Object>>) byCust.get("totals")).get(0);
        assertEquals(114_000L, Data.lng(total, "revenue")); assertEquals(72_000L, Data.lng(total, "cogs")); assertEquals(42_000L, Data.lng(total, "margin"));
        assertEquals(32_000L, Data.lng(row(svc.analyse("1000", null, null, "channel", null), "ONLINE"), "margin"));
        assertEquals(10_000L, Data.lng(row(svc.analyse("1000", null, null, "channel", null), "DIRECT"), "margin"));
        assertEquals(42_000L, Data.lng(row(svc.analyse("1000", null, null, "product", null), f.goods), "margin"));
        // matrix of customer x channel
        Map<String, Object> m = svc.analyse("1000", null, null, "customer", "channel");
        assertEquals(2, ((List<?>) m.get("cells")).size());
        // a period before the sales has nothing
        assertTrue(((List<?>) svc.analyse("1000", LocalDate.of(2020, 1, 1), LocalDate.of(2020, 12, 31), "customer", null).get("rows")).isEmpty());
        assertThrows(PlatformException.Invalid.class, () -> svc.analyse("1000", null, null, "colour", null));
        assertThrows(PlatformException.Invalid.class, () -> svc.analyse("1000", null, null, "customer", "customer"));

        // project: invoice 100,000 and cost 30,000 give a margin of 70,000 on that project, channel PROJECT
        cc(f.e, "CC-PRJ");
        Doc p = f.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant (demo)", "companyCode", "1000", "startDate", "2026-10-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ", "customer", f.customer),
                List.of(ErpEnv.m("wbs", "1", "name", "Works", "budget", 500_000L)));
        f.e.act("ps", PsDocTypes.PROJECT, p.number(), "release", f.e.user);
        f.e.create("ps", PsDocTypes.COST, ErpEnv.m("project", p.number(), "wbs", "1", "companyCode", "1000", "postingDate", "2026-11-10", "amount", 30_000L, "currency", "INR", "costElement", "Subcontract (demo)"), null);
        f.e.projectBilling.issue(new ProjectBillingApi.Invoice("1000", LocalDate.of(2026, 11, 15), "INR", f.customer, 100_000L, 0L, p.number(), null, "STAGE", null, "demo"), f.e.user);
        Map<String, Object> byPrj = svc.analyse("1000", null, null, "project", null);
        Map<String, Object> pr = row(byPrj, p.number());
        assertEquals(100_000L, Data.lng(pr, "revenue")); assertEquals(30_000L, Data.lng(pr, "projectCost")); assertEquals(70_000L, Data.lng(pr, "margin")); assertEquals(7_000L, Data.lng(pr, "marginBp"));
        assertEquals(42_000L, Data.lng(row(byPrj, "(none)"), "margin"), "sales without a project");
        assertEquals(70_000L, Data.lng(row(svc.analyse("1000", null, null, "channel", null), "PROJECT"), "margin"));
    }

    // ---- CO-002 ---------------------------------------------------------------------------------------------------------------------------

    private static Doc order(ErpEnv e, String type, long budget, Map<String, Object> more) {
        Map<String, Object> h = ErpEnv.m("name", type + " order (demo)", "orderType", type, "companyCode", "1000", "costCentre", "CC-R1", "budget", budget, "currency", "INR", "validFrom", "2026-11-01");
        h.putAll(more);
        return e.create("co", CoDocTypes.INTORDER, h, null);
    }

    @Test
    void internalOrderCollectsCostWithinBudgetAndSettlesToTheReceiverCostCentre() {
        ErpEnv e = ErpEnv.inMemory();
        for (String c : new String[] {"CC-R1", "CC-MKT"}) cc(e, c);
        Doc o = order(e, "CAMPAIGN", 100_000L, ErpEnv.m("receiverCostCentre", "CC-MKT"));
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-20", "costElement", "x", "amount", 10L, "currency", "INR", "internalOrder", o.number()), null), "not released");
        e.act("co", CoDocTypes.INTORDER, o.number(), "release", e.user);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-20", "costElement", "Ads (demo)", "amount", 60_000L, "currency", "INR", "internalOrder", o.number()), null);
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-21", "costElement", "Ads (demo)", "amount", 40_001L, "currency", "INR", "internalOrder", o.number()), null), "over budget by 1");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-MKT", "companyCode", "1000", "postingDate", "2026-11-21", "costElement", "Ads (demo)", "amount", 10L, "currency", "INR", "internalOrder", o.number()), null), "wrong cost centre");
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-22", "costElement", "Ads (demo)", "amount", 40_000L, "currency", "INR", "internalOrder", o.number()), null);
        Map<String, Object> pos = e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, o.number(), e.user));
        assertEquals(100_000L, Data.lng(pos, "collected")); assertEquals(0L, Data.lng(pos, "remainingBudget")); assertEquals(100_000L, Data.lng(pos, "unsettled"));
        assertThrows(PlatformException.Invalid.class, () -> e.act("co", CoDocTypes.INTORDER, o.number(), "close", e.user), "unsettled cost blocks closing");
        e.engine.transition("co", CoDocTypes.INTORDER, o.number(), "settle", Map.of("postingDate", "2026-11-30"), e.user);
        assertEquals(100_000L, Data.lng(e.costing.actuals("1000", null, null, "CC-MKT"), "total"), "the receiver bears the cost");
        assertEquals(0L, Data.lng(e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, o.number(), e.user)), "unsettled"));
        assertEquals(100_000L, Data.lng(e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, o.number(), e.user)), "settled"));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, o.number(), "settle", Map.of("postingDate", "2026-11-30"), e.user), "nothing left to settle");
        assertEquals("CLOSED", e.act("co", CoDocTypes.INTORDER, o.number(), "close", e.user).status());
        // switching the check off lets the order pass its budget
        Doc o2 = order(e, "RD", 1_000L, ErpEnv.m("receiverCostCentre", "CC-MKT"));
        e.act("co", CoDocTypes.INTORDER, o2.number(), "release", e.user);
        e.p.config().values.put(CoModuleConfig.Keys.BLOCK_ORDER_OVERRUN, false);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-22", "costElement", "Lab (demo)", "amount", 5_000L, "currency", "INR", "internalOrder", o2.number()), null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void capexOrderNeedsAReceiverAndSettlesOnlyAsPendingCapitalisationWithoutAnyLedgerPosting() {
        ErpEnv e = ErpEnv.inMemory();
        cc(e, "CC-R1");
        Doc o = order(e, "CAPEX", 500_000L, Map.of());
        assertThrows(PlatformException.Invalid.class, () -> e.act("co", CoDocTypes.INTORDER, o.number(), "release", e.user), "no receiver named");
        Doc c = order(e, "CAPEX", 500_000L, ErpEnv.m("receiverAsset", "AUC-1 (demo)"));
        assertThrows(PlatformException.Invalid.class, () -> order(e, "RD", 1_000L, ErpEnv.m("receiverAsset", "AUC-1")), "only capex settles to an asset");
        e.act("co", CoDocTypes.INTORDER, c.number(), "release", e.user);
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-22", "costElement", "Machine (demo)", "amount", 200_000L, "currency", "INR", "internalOrder", c.number()), null);
        Doc s = e.engine.transition("co", CoDocTypes.INTORDER, c.number(), "settle", Map.of("postingDate", "2026-11-30"), e.user);
        List<Map<String, Object>> hist = (List<Map<String, Object>>) s.data().get("settlements");
        assertEquals("ASSET_PENDING_CAPITALISATION", hist.get(0).get("mode"));
        assertEquals(0L, Data.lng(e.costing.actuals("1000", null, null, "CC-R1"), "total"), "the order credit clears the cost centre; no receiver is debited");
    }

    // ---- CO-005 / CO-008 -------------------------------------------------------------------------------------------------------------------

    @Test
    @SuppressWarnings("unchecked")
    void driverBasedPlanForecastsFromActualsAndScenariosAndFeedsTheVarianceDashboard() {
        ErpEnv e = ErpEnv.inMemory();
        cc(e, "CC-ASM"); cc(e, "CC-ADM");
        e.refs.create("co", CoDocTypes.DRIVER, new ReferenceService.Change("HEADCOUNT", true, Map.of("name", "Headcount (demo)", "unit", "FTE")), e.user);
        Doc plan = e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Budget 2027 (demo)", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(
                ErpEnv.m("costCentre", "CC-ASM", "costElement", "Salaries", "driver", "HEADCOUNT", "driverQty", 10L, "rate", 5_000L, "fromMonth", 1L, "toMonth", 12L),   // 50,000 a month
                ErpEnv.m("costCentre", "CC-ADM", "costElement", "Rent", "fixed", 10_000L, "fromMonth", 1L, "toMonth", 6L)));                                          // 10,000 a month for six months
        assertEquals(660_000L, Data.lng(plan.data(), "total"), "600,000 + 60,000");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "x", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(ErpEnv.m("costCentre", "CC-ASM", "costElement", "S", "driverQty", 1L, "rate", 1L, "fromMonth", 1L, "toMonth", 12L))), "driver quantity needs a driver");
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "x", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(ErpEnv.m("costCentre", "CC-ASM", "costElement", "S", "fixed", 1L, "fromMonth", 5L, "toMonth", 2L))), "months");
        e.act("co", CoDocTypes.PLAN, plan.number(), "approve", e.user);
        Doc v2 = e.create("co", CoDocTypes.PLAN, ErpEnv.m("name", "Budget 2027 v2", "companyCode", "1000", "year", "2027", "planKind", "BUDGET", "currency", "INR"), List.of(ErpEnv.m("costCentre", "CC-ASM", "costElement", "Salaries", "fixed", 1L, "fromMonth", 1L, "toMonth", 1L)));
        e.act("co", CoDocTypes.PLAN, v2.number(), "approve", e.user);
        assertEquals("SUPERSEDED", e.engine.get("co", CoDocTypes.PLAN, plan.number(), e.user).status());

        // actuals: salaries Jan 52,000 (4% over), Feb 50,000; rent Jan 12,000 (20% over)
        for (Object[] a : new Object[][] {{"CC-ASM", "Salaries", 52_000L, "2027-01-15"}, {"CC-ASM", "Salaries", 50_000L, "2027-02-15"}, {"CC-ADM", "Rent", 12_000L, "2027-01-10"}})
            e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", a[0], "companyCode", "1000", "postingDate", a[3], "costElement", a[1], "amount", a[2], "currency", "INR"), null);

        Map<String, Object> v = e.planning.variance("1000", plan.number(), "2027-01", "2027-02", null);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) v.get("rows");
        Map<String, Object> asm = rows.stream().filter(r -> r.get("costCentre").equals("CC-ASM")).findFirst().orElseThrow(), adm = rows.stream().filter(r -> r.get("costCentre").equals("CC-ADM")).findFirst().orElseThrow();
        assertEquals(100_000L, Data.lng(asm, "budget")); assertEquals(102_000L, Data.lng(asm, "actual")); assertEquals(200L, Data.lng(asm, "variancePct")); assertEquals("OK", asm.get("status"));
        assertEquals(20_000L, Data.lng(adm, "budget")); assertEquals(12_000L, Data.lng(adm, "actual")); assertEquals(-4_000L, Data.lng(adm, "variancePct")); assertEquals("OK", adm.get("status"));
        Map<String, Object> jan = e.planning.variance("1000", plan.number(), "2027-01", "2027-01", "CC-ADM");
        Map<String, Object> janAdm = ((List<Map<String, Object>>) jan.get("rows")).stream().filter(r -> r.get("costCentre").equals("CC-ADM")).findFirst().orElseThrow();
        assertEquals(2_000L, Data.lng(janAdm, "variance")); assertEquals(2_000L, Data.lng(janAdm, "variancePct")); assertEquals("RED", janAdm.get("status"), "20 % over the budget of the month");
        assertEquals(1, ((List<?>) jan.get("elements")).size());
        assertThrows(PlatformException.Invalid.class, () -> e.planning.variance("1000", plan.number(), "2026-12", "2027-01", null));

        // forecast as of March: Jan and Feb are actuals, March to December the plan
        Map<String, Object> fc = e.planning.forecast("1000", plan.number(), "2027-03", null);
        Map<String, Object> sal = ((List<Map<String, Object>>) fc.get("rows")).stream().filter(r -> r.get("costElement").equals("Salaries")).findFirst().orElseThrow();
        assertEquals(52_000L + 50_000L + 10 * 50_000L, Data.lng(sal, "estimate"));
        assertEquals(600_000L, Data.lng(sal, "budget"));
        Map<String, Object> rent = ((List<Map<String, Object>>) fc.get("rows")).stream().filter(r -> r.get("costElement").equals("Rent")).findFirst().orElseThrow();
        assertEquals(12_000L + 0L + 40_000L, Data.lng(rent, "estimate"), "Jan actual, Feb no actual, Mar-Jun plan");
        // scenario: headcount +10 % from March: 11 FTE x 5,000 = 55,000 for ten months
        Map<String, Object> sc = e.planning.forecast("1000", plan.number(), "2027-03", "HEADCOUNT:+1000");
        Map<String, Object> sal2 = ((List<Map<String, Object>>) sc.get("rows")).stream().filter(r -> r.get("costElement").equals("Salaries")).findFirst().orElseThrow();
        assertEquals(102_000L + 10 * 55_000L, Data.lng(sal2, "estimate"));
        assertThrows(PlatformException.Invalid.class, () -> e.planning.forecast("1000", plan.number(), "2027-03", "NOPE:+100"));
        assertThrows(PlatformException.Invalid.class, () -> e.planning.forecast("1000", plan.number(), "2027-03", "HEADCOUNT:lots"));
    }
}
