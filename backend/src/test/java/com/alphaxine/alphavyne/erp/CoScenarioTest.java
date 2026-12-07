package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Controlling over the real services (in-memory stores): cost-centre actuals, allocation cycles, standard cost estimate from BOM, routing, stock prices and activity rates, order settlement variances. */
class CoScenarioTest {
    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final String fg = e.material("Pump", "EA"), a = e.material("Housing", "EA"), b = e.material("Seal", "EA");

        Fix() {
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.refs.create("plm", PlmDocTypes.WORK_CENTRE, new ReferenceService.Change("WC1", true, Map.of("name", "Assembly (test)", "plant", "1010", "costCentre", "CC-ASM")), e.user);
            for (String[] cc : new String[][] {{"CC-ASM", "60000", "PC-1"}, {"CC-ADM", "0", "PC-1"}, {"CC-R1", "0", "PC-2"}, {"CC-R2", "0", "PC-2"}})
                e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change(cc[0], true, Map.of("name", cc[0], "activityRatePerHour", Long.parseLong(cc[1]), "profitCentre", cc[2])), e.user);
            stock(a, 1_000L); stock(b, 500L);
            Doc bom = e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 10L, "uom", "EA"),
                    List.of(ErpEnv.m("component", a, "qty", 20L, "uom", "EA"), ErpEnv.m("component", b, "qty", 10L, "uom", "EA")));
            e.act("plm", PlmDocTypes.BOM, bom.number(), "release", e.user);
            Doc rt = e.create("plm", PlmDocTypes.ROUTING, ErpEnv.m("material", fg, "plant", "1010", "version", "1", "validFrom", "2026-01-01"), List.of(ErpEnv.m("operation", 10L, "workCentre", "WC1", "description", "Assemble", "setupMinutes", 30L, "runMinutes", 2L)));
            e.act("plm", PlmDocTypes.ROUTING, rt.number(), "release", e.user);
        }

        void stock(String material, long price) {
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", material, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
            Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", material, "qty", 100L, "unitPrice", price)));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
        }

        Doc estimate() { return e.create("co", CoDocTypes.ESTIMATE, ErpEnv.m("material", fg, "companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR"), null); }
    }

    @Test void standardCostEstimateRollsUpBomRoutingPricesAndActivityRates() {
        Fix f = new Fix();
        Doc est = f.estimate();
        Doc calc = f.e.act("co", CoDocTypes.ESTIMATE, est.number(), "calculate", f.e.user);
        assertEquals(2_500L, Data.lng(calc.data(), "materialUnit"), "2 x 10.00 + 1 x 5.00");
        assertEquals(5_000L, Data.lng(calc.data(), "activityUnit"), "(30 setup / 10 + 2 run) = 5 minutes at 600.00 per hour");
        assertEquals(7_500L, calc.amount());
        assertEquals(3, Data.lines(calc.data()).size(), "two components and one operation are itemised");
        assertTrue(f.e.costing.standardCost(f.fg, "1010", LocalDate.parse("2026-11-19")).isEmpty(), "not released yet");
        f.e.act("co", CoDocTypes.ESTIMATE, est.number(), "release", f.e.user);
        assertEquals(7_500L, f.e.costing.standardCost(f.fg, "1010", LocalDate.parse("2026-11-19")).orElseThrow().totalUnit());
        // a price change and recalculation supersede the estimate
        f.e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-ASM", new ReferenceService.Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 120_000L, "profitCentre", "PC-1")), f.e.user);
        Doc est2 = f.estimate();
        assertEquals(10_000L, Data.lng(f.e.act("co", CoDocTypes.ESTIMATE, est2.number(), "calculate", f.e.user).data(), "activityUnit"));
        f.e.act("co", CoDocTypes.ESTIMATE, est2.number(), "release", f.e.user);
        assertEquals("OBSOLETE", f.e.engine.get("co", CoDocTypes.ESTIMATE, est.number(), f.e.user).status());
        // a missing activity price is reported, not costed at zero
        f.e.refs.update("co", CoDocTypes.CC_ASSIGNMENT, "CC-ASM", new ReferenceService.Change("CC-ASM", true, Map.of("name", "CC-ASM", "activityRatePerHour", 0L, "profitCentre", "PC-1")), f.e.user);
        Doc est3 = f.estimate();
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("co", CoDocTypes.ESTIMATE, est3.number(), "calculate", f.e.user)).getMessage().contains("no activity price"));
    }

    @Test void orderSettlementSplitsMaterialAndActivityVarianceAgainstTheStandard() {
        Fix f = new Fix();
        Doc est = f.estimate();
        f.e.act("co", CoDocTypes.ESTIMATE, est.number(), "calculate", f.e.user);
        f.e.act("co", CoDocTypes.ESTIMATE, est.number(), "release", f.e.user);
        CostingApi.SettlementResult r = f.e.costing.settleOrder(new CostingApi.Settlement("PRD-1", "1000", f.fg, "1010", 10_000L, 26_000L, 48_000L, LocalDate.parse("2026-11-20"), "INR"), "test");
        assertEquals(25_000L, r.standardMaterial());
        assertEquals(50_000L, r.standardActivity());
        assertEquals(1_000L, r.materialVariance());
        assertEquals(-2_000L, r.activityVariance());
        Map<String, Object> v = f.e.costing.variances("1000", null, null, null);
        assertEquals(-1_000L, ((Number) v.get("totalVariance")).longValue());
        // without a released estimate there is nothing to compare with: no variance, flagged
        String other = f.e.material("Other", "EA");
        CostingApi.SettlementResult n = f.e.costing.settleOrder(new CostingApi.Settlement("PRD-2", "1000", other, "1010", 1_000L, 500L, 100L, LocalDate.parse("2026-11-20"), "INR"), "test");
        assertEquals(false, n.hadStandard());
        assertEquals(0L, n.materialVariance() + n.activityVariance());
    }

    @Test void allocationCycleMovesTheSendersBalanceByWeightAndCanBeReversedOnce() {
        Fix f = new Fix();
        ErpEnv e = f.e;
        e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-ADM", "companyCode", "1000", "postingDate", "2026-11-10", "costElement", "520100", "amount", 100_001L, "currency", "INR", "description", "Rent (demo)"), null);
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.ACTUAL, ErpEnv.m("costCentre", "CC-NOPE", "companyCode", "1000", "postingDate", "2026-11-10", "costElement", "520100", "amount", 5L, "currency", "INR"), null));
        assertThrows(PlatformException.Invalid.class, () -> e.create("co", CoDocTypes.CYCLE, ErpEnv.m("name", "Self", "senderCostCentre", "CC-ADM"), List.of(ErpEnv.m("receiverCostCentre", "CC-ADM", "weight", 1L))));
        Doc cyc = e.create("co", CoDocTypes.CYCLE, ErpEnv.m("name", "Admin to production (demo)", "senderCostCentre", "CC-ADM"), List.of(ErpEnv.m("receiverCostCentre", "CC-R1", "weight", 3L), ErpEnv.m("receiverCostCentre", "CC-R2", "weight", 1L)));
        Doc run = e.create("co", CoDocTypes.RUN, ErpEnv.m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        Doc done = e.act("co", CoDocTypes.RUN, run.number(), "execute", e.user);
        assertEquals(100_001L, done.amount());
        Map<String, Object> rep = e.costing.actuals("1000", LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null);
        assertEquals(0L, ((Number) rep.get("total")).longValue() - 100_001L, "the allocation only moves cost: the total is unchanged");
        Map<String, Long> byCc = new java.util.HashMap<>();
        for (Object o : (List<?>) rep.get("byCostCentre")) byCc.put((String) ((Map<?, ?>) o).get("costCentre"), ((Number) ((Map<?, ?>) o).get("amount")).longValue());
        assertEquals(0L, byCc.get("CC-ADM"));
        assertEquals(75_001L, byCc.get("CC-R1"));
        assertEquals(25_000L, byCc.get("CC-R2"));
        Doc again = e.create("co", CoDocTypes.RUN, ErpEnv.m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-11", "postingDate", "2026-11-30"), null);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act("co", CoDocTypes.RUN, again.number(), "execute", e.user)).getMessage().contains("already executed"));
        e.act("co", CoDocTypes.RUN, run.number(), "reverse", e.user);
        assertEquals(100_001L, ((Number) ((Map<?, ?>) ((List<?>) e.costing.actuals("1000", null, null, "CC-ADM").get("byCostCentre")).get(0)).get("amount")).longValue());
        assertEquals("EXECUTED", e.act("co", CoDocTypes.RUN, again.number(), "execute", e.user).status());
        List<?> pcs = (List<?>) e.costing.actuals("1000", null, null, null).get("byProfitCentre");
        assertEquals(2, pcs.size());
        assertThrows(PlatformException.Invalid.class, () -> e.act("co", CoDocTypes.RUN, e.create("co", CoDocTypes.RUN, ErpEnv.m("companyCode", "1000", "cycle", cyc.number(), "period", "2026-12", "postingDate", "2026-12-31"), null).number(), "execute", e.user), "nothing to allocate in December");
    }
}
