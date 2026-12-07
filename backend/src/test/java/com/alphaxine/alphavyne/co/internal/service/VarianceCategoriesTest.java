package com.alphaxine.alphavyne.co.internal.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-003: variance categories with hand-computed numbers (price, quantity, unplanned and unattributed material; rate, efficiency and lot-size activity); the categories always add up to the total. */
class VarianceCategoriesTest {
    static final List<Map<String, Object>> STANDARD = List.of(
            Data.mapOf("kind", "COMPONENT", "item", "A", "qtyPerUnit", "2.000000", "materialCost", 2_000L, "activityCost", 0L),
            Data.mapOf("kind", "OPERATION", "item", "10 Assemble", "costCentre", "CC-X", "minutesPerUnit", "5.0000", "materialCost", 0L, "activityCost", 5_000L));

    static long l(Map<String, Object> m, String k) { return ((Number) m.get(k)).longValue(); }

    @Test void priceQuantityRateEfficiencyAndLotSizeAddUpToTheVariance() {
        // 10 units produced; standard: 20 of A at 10.00 = 20,000 material and 50 minutes at 10.00 a minute = 50,000 activity
        CostingApi.Settlement s = new CostingApi.Settlement("PRD-1", "1000", "FG", "1010", 10_000L, 24_100L, 49_500L, LocalDate.parse("2026-11-20"), "INR",
                List.of(new CostingApi.ComponentActual("A", 21_000L, 23_100L), new CostingApi.ComponentActual("Z", 1_000L, 700L)), List.of(new CostingApi.OperationActual("CC-X", 45_000L, 49_500L)));
        Map<String, Object> c = VarianceCategories.analyse(STANDARD, s, 24_100L - 20_000L, 49_500L - 50_000L, List.of(new VarianceCategories.Routing("CC-X", 30_000L)), 20_000L);
        assertEquals(2_100L, l(c, "materialPrice"), "21 pieces bought dearer: 23,100 - 21 x 10.00");
        assertEquals(1_700L, l(c, "materialQuantity"), "1 extra piece of A at the standard price (10.00) plus the unplanned component Z (7.00)");
        assertEquals(300L, l(c, "materialUnattributed"), "issued through Materials without a component");
        assertEquals(0L, l(c, "materialResidual"), "price + quantity + unattributed = material variance");
        assertEquals(4_500L, l(c, "activityRate"), "45 minutes at 11.00 instead of 10.00");
        assertEquals(-20_000L, l(c, "activityEfficiency"), "5 minutes saved against the standard (-5,000) less the lot-size effect");
        assertEquals(15_000L, l(c, "activityLotSize"), "a set-up of 30 minutes costed over 20 units but run for 10: 30 x 0.5 x 10.00");
        assertEquals(0L, l(c, "activityResidual"));
    }

    @Test void aStandardComponentThatWasNotIssuedIsAFavourableQuantityVariance() {
        CostingApi.Settlement s = new CostingApi.Settlement("PRD-2", "1000", "FG", "1010", 10_000L, 0L, 0L, LocalDate.parse("2026-11-20"), "INR", List.of(), List.of());
        Map<String, Object> c = VarianceCategories.analyse(STANDARD, s, -20_000L, -50_000L, List.of(), 10_000L);
        assertEquals(-20_000L, l(c, "materialQuantity"));
        assertEquals(0L, l(c, "materialPrice"));
        assertEquals(-50_000L, l(c, "activityEfficiency") + l(c, "activityLotSize") + l(c, "activityRate") + l(c, "activityResidual"));
    }
}
