package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Plan to settle in memory: the customer-order chain with the wave 9b features on and off; the ledger balances and both ways end on the same balances (fictional demo data). */
class PpChainScenarioTest {
    private static PpChainFlow.Result run(boolean wave9b) {
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
        return PpChainFlow.run(ErpEnv.inMemory(clock), PpChainFlow.PLAIN, clock, wave9b);
    }

    @Test void theWholeChainWithEveryWave9bFeatureOnEndsBalancedAndClosed() {
        PpChainFlow.Result r = run(true);
        assertEquals("CLOSED", r.finalOrder().status());
        assertEquals(0L, r.ledgerNet(), "every document of the chain is balanced: debits equal credits over the whole ledger");
        assertEquals(0L, r.delta().get("140300"), "work in progress is cleared by settlement");
        assertEquals(75_000L, r.delta().get("140200"), "ten pumps at the standard price 75.00");
        assertEquals(-25_000L, r.delta().get("140100"), "raw material out of stock: 20 housings x 10.00 and 10 seals x 5.00");
        assertEquals(-48_000L, r.delta().get("510400"), "48 measured minutes absorbed at 10.00 a minute");
        assertEquals(-2_000L, r.delta().get("510900"), "73.00 of actual cost against 75.00 received: favourable variance");
        assertEquals(80_000L, r.stock().get("housing")); assertEquals(90_000L, r.stock().get("seal")); assertEquals(10_000L, r.stock().get("pump"));
        assertEquals(List.of(20_000L, 10_000L), List.copyOf(PpChainFlow.issued(r.finalOrder()).values()), "housings issued by hand, seals by backflush: the order ends fully issued");
        List<?> issues = (List<?>) r.finalOrder().data().get("issues");
        assertEquals(3, issues.size(), "one manual issue and two backflushes");
        assertTrue(r.run().get("exceptions") instanceof List, "the run carries an (empty) exception list with the flag on");
        assertNotNull(Data.str(r.finalOrder().data(), "settlement"));
        assertEquals(3, r.trail().size(), "sales order, MRP run and production order are in the trail");
    }

    @Test void theSameChainTheOldWayEndsOnIdenticalBalances() {
        PpChainFlow.Result off = run(false), on = run(true);
        assertEquals("SETTLED", off.finalOrder().status());
        assertEquals(0L, off.ledgerNet());
        assertEquals(off.delta(), on.delta(), "with the new features on or off the ledger ends on the same balances");
        assertEquals(off.stock(), on.stock());
    }
}
