package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.pp.internal.service.ReworkService.Defect;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PP-007: the cost of rework is reported apart from the normal cost of the order, per parent order and per defect reason (in-memory real services). */
class PpReworkCostTest {
    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> m, String k) { return (List<Map<String, Object>>) m.get(k); }

    @Test void reworkCostIsShownApartFromTheOrderCostPerOrderAndPerReason() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix();
        Doc o = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o, "release");
        f.act(o, "confirm", "operation", 10L, "minutes", 20L, "qty", 10L);                     // 20 minutes at 600.00 per hour = 200.00 on the order itself
        String rw = (String) f.e.rework.report(o.number(), new Defect(10, 3_000, "Leak at the seal", "REWORK", null), f.e.user).get("reworkOrder");
        f.e.rework.report(o.number(), new Defect(10, 2_000, "Cracked housing", "SCRAP", null), f.e.user);
        f.e.engine.transition("pp", PpDocTypes.PRODORDER, rw, "confirm", Map.of("operation", 10L, "minutes", 6L), f.e.user);   // 6 minutes = 60.00 of rework
        Map<String, Object> rep = f.e.rework.costReport(null, null, null, null);
        assertEquals(1, rows(rep, "orders").size(), "the rework order itself is not listed as a parent");
        Map<String, Object> row = rows(rep, "orders").get(0);
        assertEquals(o.number(), row.get("order"));
        long own = Data.lng(f.get(o).data(), "issuedValue") + Data.lng(f.get(o).data(), "activityValue");
        assertEquals(own, Data.lng(row, "ownCost"), "the parent's own figures do not include the rework order");
        assertEquals(20_000L, Data.lng(f.get(o).data(), "activityValue"));
        assertEquals(6_000L, Data.lng(row, "reworkCost"));
        assertEquals(Math.round(6_000.0 * 10_000 / (own + 6_000)), Data.lng(row, "reworkShareBp"));
        assertEquals(2_000L, Data.lng(row, "scrapMilli"));
        Map<String, Object> r1 = rows(row, "reworkOrders").get(0);
        assertEquals(rw, r1.get("order"));
        assertEquals(6_000L, Data.lng(r1, "activityValue"));
        assertEquals(0L, Data.lng(r1, "materialValue"));
        assertEquals(6_000L, Data.lng(rep, "totalReworkCost"));
        assertEquals(own, Data.lng(rep, "totalOwnCost"));
        List<Map<String, Object>> byReason = rows(rep, "byReason");
        assertEquals("Leak at the seal", byReason.get(0).get("reason"), "ordered by rework cost");
        assertEquals(6_000L, Data.lng(byReason.get(0), "reworkCost"));
        assertEquals(3_000L, Data.lng(byReason.get(0), "qtyMilli"));
        assertEquals(2_000L, Data.lng(byReason.get(1), "scrapMilli"));
        assertEquals(0L, Data.lng(byReason.get(1), "reworkCost"), "scrap is counted in pieces; its cost is not separable from the parent's");
        // filters: another plant and a date range after the order list nothing; a user without access to the plant sees nothing
        assertTrue(rows(f.e.rework.costReport("2020", null, null, null), "orders").isEmpty());
        assertTrue(rows(f.e.rework.costReport(null, java.time.LocalDate.parse("2027-01-01"), null, null), "orders").isEmpty());
        assertTrue(rows(f.e.rework.costReport(null, null, null, pl -> false), "orders").isEmpty());
        assertEquals(1, rows(f.e.rework.costReport("1010", java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-12-31"), pl -> true), "orders").size());
    }
}
