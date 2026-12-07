package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** SD-001 depth: per-unit surcharge step and the explanation of which conditions were used and why the others were not. */
class PricingDepthTest {
    @Test
    @SuppressWarnings("unchecked")
    void perUnitSurchargeComesLastAndEveryRelatedConditionIsExplained() {
        O2cScenarioTest.Fixture f = new O2cScenarioTest.Fixture();   // price 100.00, 2% from 50 pieces (any customer), 10% for this customer
        Doc freight = f.cond("SURCHARGE_AMT", f.goods, null, null, 250L);   // 2.50 per piece
        Doc expired = f.e.create("sd", "CONDITION", ErpEnv.m("conditionType", "DISCOUNT_PCT", "material", f.goods, "validFrom", "2025-01-01", "validTo", "2025-12-31", "value", 5_000L), null);
        Map<String, Object> r = f.e.pricing.simulate(f.goods, f.customer, 10L, LocalDate.parse("2026-11-19"), "INR");
        assertEquals(10_000L, r.get("listUnitPrice"));
        assertEquals(9_000L + 250L, ((Number) r.get("netUnitPrice")).longValue(), "10% customer discount, then the freight surcharge on top");
        List<Map<String, Object>> steps = (List<Map<String, Object>>) r.get("steps");
        assertEquals("SURCHARGE_AMT", steps.get(steps.size() - 1).get("step"));
        assertEquals(92_500L, ((Number) r.get("lineValue")).longValue());
        List<Map<String, Object>> why = (List<Map<String, Object>>) r.get("considered");
        assertEquals("APPLIED", result(why, freight.number()));
        assertEquals("NOT_VALID_ON_DATE", result(why, expired.number()));
        long below = why.stream().filter(m -> "BELOW_SCALE".equals(m.get("result"))).count();
        assertEquals(1L, below, "the 2% scale discount needs 50 pieces");
        long superseded = why.stream().filter(m -> "SUPERSEDED".equals(m.get("result"))).count();
        assertEquals(0L, superseded);
        // at 60 pieces the customer's 10% beats the general 2% scale discount: the latter is explained as superseded
        Map<String, Object> big = f.e.pricing.simulate(f.goods, f.customer, 60L, LocalDate.parse("2026-11-19"), "INR");
        assertTrue(((List<Map<String, Object>>) big.get("considered")).stream().anyMatch(m -> "SUPERSEDED".equals(m.get("result"))));
        assertEquals(9_250L, ((Number) big.get("netUnitPrice")).longValue());
    }

    private static Object result(List<Map<String, Object>> why, String number) {
        return why.stream().filter(m -> number.equals(m.get("condition"))).findFirst().map(m -> m.get("result")).orElse(null);
    }
}
