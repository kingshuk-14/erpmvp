package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoIc;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-072: intercompany recharge between two company codes, in both ledgers and both cost centres. */
class CoIcW3Test {
    static CoPsW3Env env() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        e.fiEnv.company("2000", "INR", null, 2026);
        for (String c : new String[] {"CC-P", "CC-R"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        e.refs.create("co", CoIc.AGREEMENT, new Change("IC1", true, m("name", "Shared service", "providerCompany", "1000", "providerCostCentre", "CC-P", "receiverCompany", "2000", "receiverCostCentre", "CC-R", "markupBp", 500L, "validFrom", "2026-04-01")), e.user);
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-P", "companyCode", "1000", "postingDate", "2026-11-05", "costElement", "Salaries", "amount", 200_000L, "currency", "INR"), null);
        return e;
    }

    static Doc draft(CoPsW3Env e, long cost) { return e.create("co", CoIc.RECHARGE, m("companyCode", "1000", "agreement", "IC1", "postingDate", "2026-11-30", "currency", "INR", "cost", cost, "basis", "November"), null); }

    @Test void theAgreementIsValidatedAndTheProposalReadsTheProviderCost() {
        CoPsW3Env e = env();
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoIc.AGREEMENT, new Change("BAD", true, m("name", "x", "providerCompany", "1000", "providerCostCentre", "CC-P", "receiverCompany", "1000", "receiverCostCentre", "CC-R", "validFrom", "2026-04-01")), e.user), "same company");
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoIc.AGREEMENT, new Change("BAD", true, m("name", "x", "providerCompany", "1000", "providerCostCentre", "CC-P", "receiverCompany", "9999", "receiverCostCentre", "CC-R", "validFrom", "2026-04-01")), e.user), "unknown company");
        Map<String, Object> p = e.icService.proposal("IC1", null, null);
        assertEquals(200_000L, p.get("cost"));
        assertEquals(10_000L, p.get("markup"));
        assertEquals(210_000L, p.get("total"));
    }

    @Test void offByDefaultThenRefusedWhileTheEventsAreUnmappedThenPostsBothSidesAndReverses() {
        CoPsW3Env e = env();
        Doc d = draft(e, 200_000L);
        assertEquals(10_000L, Data.lng(d.data(), "markup"));
        assertEquals(210_000L, Data.lng(d.data(), "total"));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoIc.RECHARGE, d.number(), "post", Map.of(), e.user)).getMessage().contains(CoIc.CFG_ENABLED));
        e.p.config().values.put(CoIc.CFG_ENABLED, true);
        assertThrows(PlatformException.class, () -> e.engine.transition("co", CoIc.RECHARGE, d.number(), "post", Map.of(), e.user), "events not mapped");
        assertEquals(200_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-P"), "total"), "nothing moved");
        e.mapW3Accounts();
        Doc ok = e.engine.transition("co", CoIc.RECHARGE, d.number(), "post", Map.of(), e.user);
        assertEquals("POSTED", ok.status());
        assertEquals(0L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-P"), "total"), "the provider cost centre gave its cost away");
        assertEquals(210_000L, Data.lng(((ErpEnv) e).costing.actuals("2000", null, null, "CC-R"), "total"));
        assertTrue(Data.str(ok.data(), "providerDocument") != null && Data.str(ok.data(), "receiverDocument") != null);
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
        Doc rev = e.engine.transition("co", CoIc.RECHARGE, d.number(), "reverse", m("reason", "Wrong month"), e.user);
        assertEquals("REVERSED", rev.status());
        assertEquals(200_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-P"), "total"));
        assertEquals(0L, Data.lng(((ErpEnv) e).costing.actuals("2000", null, null, "CC-R"), "total"));
    }
}
