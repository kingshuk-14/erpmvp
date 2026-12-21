package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.AssetCapitalisation;
import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoW2;
import com.alphaxine.alphavyne.co.api.CoW3;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-027: a capex order capitalises to an asset under construction and an order settles to the ledger; both off by default and fail closed. */
class CoOrderCapW3Test {
    static String order(CoPsW3Env e, String type) {
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-R1", true, Map.of("name", "R1", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        Doc o = e.create("co", CoDocTypes.INTORDER, m("name", "Build", "orderType", type, "companyCode", "1000", "costCentre", "CC-R1", "budget", 1_000_000L, "currency", "INR", "validFrom", "2026-11-01", "receiverCostCentre", "CC-R1"), null);
        o = e.act("co", CoDocTypes.INTORDER, o.number(), "release", e.user);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-R1", "companyCode", "1000", "postingDate", "2026-11-20", "costElement", "Build", "amount", 100_000L, "currency", "INR", "internalOrder", o.number()), null);
        e.p.config().values.put(CoW2.CFG_SETTLEMENT_RULES, true);
        return o.number();
    }

    static long unsettled(CoPsW3Env e, String on) { return Data.lng(e.internalOrders.position(e.engine.get("co", CoDocTypes.INTORDER, on, e.user)), "unsettled"); }

    @Test void anAssetReceiverIsRefusedWhileOffThenFailsClosedThenCapitalisesAndNothingMovesOnARefusal() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        String on = order(e, "CAPEX");
        e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("A1", true, m("order", on, "receiverType", "ASSET", "receiver", "AUC-1", "shareBp", 10_000L)), e.user);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user)).getMessage().contains(CoW3.CFG_ORDER_TO_AUC));
        e.p.config().values.put(CoW3.CFG_ORDER_TO_AUC, true);
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user), "no fixed-asset service: refused");
        assertEquals(100_000L, unsettled(e, on), "nothing moved");
        List<AssetCapitalisation.Request> seen = new ArrayList<>();
        e.caps.add(0, new AssetCapitalisation() {
            @Override public boolean available() { return true; }
            @Override public Result capitalise(Request r) { seen.add(r); return new Result("FA-1", r.asset()); }
            @Override public void reverse(String c, String m, String t, String id, java.time.LocalDate d, String why, String by) {}
        });
        e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user);
        assertEquals(1, seen.size());
        assertEquals(100_000L, seen.get(0).amount());
        assertEquals("AUC-1", seen.get(0).asset());
        assertEquals(0L, unsettled(e, on));
        assertEquals(0L, unsettled(e, on));
    }

    @Test void onlyACapexOrderMayHaveAnAssetReceiver() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        String on = order(e, "CAMPAIGN");
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("A1", true, m("order", on, "receiverType", "ASSET", "receiver", "AUC-1", "shareBp", 10_000L)), e.user));
    }

    @Test void aLedgerReceiverNeedsItsSwitchAndTheEventMappingThenPostsOnceAndSplitsWithACostCentre() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        String on = order(e, "CAMPAIGN");
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-B", true, Map.of("name", "B", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("L1", true, m("order", on, "receiverType", "GL", "receiver", "CAMPAIGN_COST", "shareBp", 7000L)), e.user);
        e.refs.create("co", CoW2.SETTLEMENT_RULE, new Change("L2", true, m("order", on, "receiverType", "COST_CENTRE", "receiver", "CC-B", "shareBp", 3000L)), e.user);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user)).getMessage().contains(CoW3.CFG_ORDER_TO_LEDGER));
        e.p.config().values.put(CoW3.CFG_ORDER_TO_LEDGER, true);
        assertThrows(PlatformException.class, () -> e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user), "event not mapped: refused");
        assertEquals(100_000L, unsettled(e, on), "refused before any cost moved");
        long head = 0;
        e.mapW3Accounts();
        e.engine.transition("co", CoDocTypes.INTORDER, on, "settle", m("postingDate", "2026-11-30"), e.user);
        assertEquals(0L, unsettled(e, on));
        assertEquals(70_000L, e.ledgerBalance.applyAsLong("551100"), "the ledger took 70 percent");
        assertEquals(30_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-B"), "total"));
    }
}
