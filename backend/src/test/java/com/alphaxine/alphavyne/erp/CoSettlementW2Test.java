package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-026 settlement of an internal order by rules: several receivers by share, partial settlement, order receivers. */
class CoSettlementW2Test {
    static Doc order(FinCoW2Env e, long budget) {
        Doc o = e.create("co", CoDocTypes.INTORDER, m("name", "Campaign", "orderType", "CAMPAIGN", "companyCode", "1000", "costCentre", "CC-R1", "budget", budget, "currency", "INR", "validFrom", "2026-11-01", "receiverCostCentre", "CC-B"), null);
        return e.act("co", CoDocTypes.INTORDER, o.number(), "release", e.user);
    }

    @Test void anOrderSettlesToSeveralReceiversByShareAndInParts() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        for (String c : new String[] {"CC-R1", "CC-A", "CC-B"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        Doc recv = order(e, 1_000_000L);
        Doc o = e.create("co", CoDocTypes.INTORDER, m("name", "Campaign", "orderType", "CAMPAIGN", "companyCode", "1000", "costCentre", "CC-R1", "budget", 1_000_000L, "currency", "INR", "validFrom", "2026-11-01", "receiverCostCentre", "CC-A"), null);
        o = e.act("co", CoDocTypes.INTORDER, o.number(), "release", e.user);
        final String on = o.number();
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-20", "costElement", "Ads", "amount", 100_001L, "currency", "INR", "internalOrder", on), null);
        e.p.config().values.put(CoW2.CFG_SETTLEMENT_RULES, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30", "amount", 10L), e.user)).getMessage().contains("part settlement"));
        e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("S1", true, m("order", on, "receiverType", "COST_CENTRE", "receiver", "CC-A", "shareBp", 6000L)), e.user);
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("S9", true, m("order", on, "receiverType", "COST_CENTRE", "receiver", "CC-B", "shareBp", 4001L)), e.user), "over 10000 in total");
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("S8", true, m("order", on, "receiverType", "ORDER", "receiver", "NOPE", "shareBp", 100L)), e.user));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user)).getMessage().contains("total 6000"), "rules must total 10000");
        e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("S2", true, m("order", on, "receiverType", "ORDER", "receiver", recv.number(), "shareBp", 4000L)), e.user);
        e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30", "amount", 50_000L), e.user);
        assertEquals(30_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-A"), "total"));
        assertEquals(50_001L, Data.lng(e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, on, e.user)), "unsettled"));
        assertEquals(20_000L, Data.lng(e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, recv.number(), e.user)), "collected"), "the receiving order collects its share");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30", "amount", 99_999_999L), e.user));
        e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user);
        assertEquals(0L, Data.lng(e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, on, e.user)), "unsettled"));
        assertEquals(60_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-A"), "total"), "30000 and 30000: the rest of each split goes to the last receiver");
    }
}
