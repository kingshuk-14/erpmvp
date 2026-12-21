package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoWip;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-036: WIP of internal orders at a period end, recorded per run, the change posted to the ledger only on its own switch. */
class CoWipW3Test {
    static CoPsW3Env env() {
        CoPsW3Env e = CoPsW3Env.inMemory();
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change("CC-ORD", true, Map.of("name", "ORD", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        return e;
    }

    static Doc order(CoPsW3Env e) {
        Doc o = e.create("co", CoDocTypes.INTORDER, m("name", "Campaign", "orderType", "CAMPAIGN", "companyCode", "1000", "currency", "INR", "budget", 100_000_000L, "costCentre", "CC-ORD", "receiverCostCentre", "CC-ORD", "validFrom", "2026-04-01"), null);
        return e.engine.transition("co", CoDocTypes.INTORDER, o.number(), "release", Map.of(), e.user);
    }

    static void cost(CoPsW3Env e, Doc o, String date, long amount) {
        e.create("co", CoDocTypes.ACTUAL, m("costCentre", "CC-ORD", "companyCode", "1000", "postingDate", date, "costElement", "Material", "amount", amount, "currency", "INR", "internalOrder", o.number()), null);
    }

    static Doc run(CoPsW3Env e, String date, String ledger) { return e.create("co", CoWip.RUN, m("companyCode", "1000", "postingDate", date, "currency", "INR", "toLedger", ledger), null); }

    @Test void nothingHappensUntilSwitchedOnAndOrderTypesAreNamed() {
        CoPsW3Env e = env();
        Doc o = order(e);
        cost(e, o, "2026-11-05", 400_000L);
        Doc r = run(e, "2026-11-30", "NO");
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoWip.RUN, r.number(), "post", Map.of(), e.user)).getMessage().contains(CoWip.CFG_ENABLED));
        e.p.config().values.put(CoWip.CFG_ENABLED, true);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoWip.RUN, r.number(), "post", Map.of(), e.user)).getMessage().contains(CoWip.CFG_ORDER_TYPES));
    }

    @Test void wipIsRecordedPerRunTheLedgerChangeNeedsItsSwitchAndEventsAndSettlementReleasesIt() {
        CoPsW3Env e = env();
        e.p.config().values.put(CoWip.CFG_ENABLED, true);
        e.p.config().values.put(CoWip.CFG_ORDER_TYPES, "CAMPAIGN, RD");
        Doc o = order(e);
        cost(e, o, "2026-11-05", 400_000L);
        String head = e.ledgerHead.get();
        Doc r1 = e.engine.transition("co", CoWip.RUN, run(e, "2026-11-30", "NO").number(), "post", Map.of(), e.user);
        assertEquals(400_000L, Data.lng(r1.data(), "totalWip"));
        assertEquals(head, e.ledgerHead.get(), "the ledger is untouched unless asked");
        Doc l = run(e, "2026-12-31", "YES");
        cost(e, o, "2026-12-10", 100_000L);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoWip.RUN, l.number(), "post", Map.of(), e.user)).getMessage().contains(CoWip.CFG_LEDGER));
        e.p.config().values.put(CoWip.CFG_LEDGER, true);
        assertThrows(PlatformException.class, () -> e.engine.transition("co", CoWip.RUN, l.number(), "post", Map.of(), e.user), "events not mapped (or not applied by Finance)");
        assertEquals(head, e.ledgerHead.get());
        e.mapW3Accounts();
        Doc r2 = e.engine.transition("co", CoWip.RUN, l.number(), "post", Map.of(), e.user);
        assertEquals(500_000L, Data.lng(r2.data(), "totalWip"));
        assertEquals(1, ((java.util.List<?>) r2.data().get("ledgerDocuments")).size());
        assertEquals(500_000L, e.ledgerBalance.applyAsLong("150300"), "the first ledger run posts the whole WIP; the earlier run was not in the ledger");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoWip.RUN, run(e, "2026-12-15", "NO").number(), "post", Map.of(), e.user), "a run must follow the latest one");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoWip.RUN, r1.number(), "reverse", m("reason", "x"), e.user), "only the latest run reverses");
        // the order is settled: the next run releases the WIP
        e.engine.transition("co", CoDocTypes.INTORDER, o.number(), "settle", m("postingDate", "2027-01-15"), e.user);
        Doc r3 = e.engine.transition("co", CoWip.RUN, run(e, "2027-01-31", "YES").number(), "post", Map.of(), e.user);
        assertEquals(0L, Data.lng(r3.data(), "totalWip"));
        assertEquals(0L, e.ledgerBalance.applyAsLong("150300"), "WIP released");
        e.engine.transition("co", CoWip.RUN, r3.number(), "reverse", m("reason", "Settlement dated wrongly"), e.user);
        assertEquals(500_000L, e.ledgerBalance.applyAsLong("150300"));
    }
}
