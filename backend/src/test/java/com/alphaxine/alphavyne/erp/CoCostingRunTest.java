package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.plm.api.PlmDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-003: costing run for all products of a plant (failures listed, never stopping the run) and actual unit cost against the standard. */
class CoCostingRunTest {
    @Test void aCostingRunCalculatesAndReleasesEveryProductAndListsTheOnesThatCannotBeCosted() {
        CoScenarioTest.Fix f = new CoScenarioTest.Fix();
        // a second product with a BOM whose component has no price anywhere: it cannot be costed
        String orphan = f.e.material("Orphan", "EA"), nothing = f.e.material("Unpriced part", "EA");
        Doc bom = f.e.create("plm", PlmDocTypes.BOM, ErpEnv.m("material", orphan, "plant", "1010", "version", "1", "validFrom", "2026-01-01", "baseQty", 1L, "uom", "EA"), List.of(ErpEnv.m("component", nothing, "qty", 1L, "uom", "EA")));
        f.e.act("plm", PlmDocTypes.BOM, bom.number(), "release", f.e.user);
        Doc run = f.e.create("co", CoDocTypes.COSTRUN, ErpEnv.m("companyCode", "1000", "plant", "1010", "costingDate", "2026-11-19", "currency", "INR", "release", "YES"), null);
        Doc done = f.e.act("co", CoDocTypes.COSTRUN, run.number(), "execute", f.e.user);
        assertEquals(1L, Data.lng(done.data(), "costed"));
        assertEquals(1L, Data.lng(done.data(), "failed"));
        List<?> results = (List<?>) done.data().get("results");
        assertEquals(2, results.size());
        Map<?, ?> failed = results.stream().map(x -> (Map<?, ?>) x).filter(x -> "FAILED".equals(x.get("status"))).findFirst().orElseThrow();
        assertEquals(orphan, failed.get("material"));
        assertTrue(String.valueOf(failed.get("problems")).contains("No price"), "the reason is listed");
        assertEquals(7_500L, f.e.costing.standardCost(f.fg, "1010", LocalDate.parse("2026-11-19")).orElseThrow().totalUnit(), "the run released the standard");
        assertTrue(f.e.costing.standardCost(orphan, "1010", LocalDate.parse("2026-11-19")).isEmpty());
        // a second run supersedes the first standard
        Doc run2 = f.e.create("co", CoDocTypes.COSTRUN, ErpEnv.m("companyCode", "1000", "plant", "1010", "costingDate", "2026-11-20", "currency", "INR", "release", "YES"), null);
        f.e.act("co", CoDocTypes.COSTRUN, run2.number(), "execute", f.e.user);
        long released = f.e.p.records().of("co").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CoDocTypes.ESTIMATE).status("RELEASED")).size();
        assertEquals(1, released, "one released estimate per product: the earlier one is obsolete");
    }

    @Test void actualUnitCostIsComparedWithTheStandardPerProduct() {
        CoScenarioTest.Fix f = new CoScenarioTest.Fix();
        Doc est = f.estimate();
        f.e.act("co", CoDocTypes.ESTIMATE, est.number(), "calculate", f.e.user);
        f.e.act("co", CoDocTypes.ESTIMATE, est.number(), "release", f.e.user);
        // 10 pieces: standard 25.00 material + 50.00 activity per piece; actual 27.50 and 49.00 per piece
        f.e.costing.settleOrder(new CostingApi.Settlement("PRD-A", "1000", f.fg, "1010", 10_000L, 27_500L, 49_000L, LocalDate.parse("2026-11-20"), "INR"), "tester");
        f.e.costing.settleOrder(new CostingApi.Settlement("PRD-B", "1000", f.fg, "1010", 10_000L, 25_000L, 50_000L, LocalDate.parse("2026-11-21"), "INR"), "tester");
        Map<?, ?> row = (Map<?, ?>) ((List<?>) f.e.costing.actualCosts("1000", null, null).get("rows")).get(0);
        assertEquals(2L, ((Number) row.get("orders")).longValue());
        assertEquals(20_000L, ((Number) row.get("qtyMilli")).longValue());
        assertEquals(7_575L, ((Number) row.get("unitActual")).longValue(), "(27,500 + 49,000 + 25,000 + 50,000) / 20 pieces");
        assertEquals(7_500L, ((Number) row.get("unitStandard")).longValue());
        assertEquals(100L, ((Number) row.get("differenceBp")).longValue(), "1.0 % above the standard");
    }
}
