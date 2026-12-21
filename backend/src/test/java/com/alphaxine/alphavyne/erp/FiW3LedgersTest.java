package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW3Assets;
import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Gap wave 3 Finance, ledgers (FI-039, FI-040, FI-041) over the real services with in-memory stores. */
class FiW3LedgersTest {
    static FiW3Env env() {
        FiW3Env e = FiW3AssetsTest.env();
        e.ref(FiW3Ledgers.PRINCIPLE, "GRPIFRS", m("name", "Group accounting policies", "leadingScope", "ALL"));
        e.ref(FiW3Ledgers.LEDGER, "L0", m("name", "Leading", "ledgerType", "LEADING", "principle", "GRPIFRS"));
        e.ref(FiW3Ledgers.LEDGER, "L1", m("name", "Group ledger", "ledgerType", "NON_LEADING", "principle", "GRPIFRS", "companyCode", "1000"));
        return e;
    }

    @Test void ledgerConfigurationIsChecked() {
        FiW3Env e = env();
        assertThrows(PlatformException.class, () -> e.ref(FiW3Ledgers.LEDGER, "L9", m("name", "x", "ledgerType", "SIDEWAYS")));
        assertThrows(PlatformException.class, () -> e.ref(FiW3Ledgers.LEDGER, "L8", m("name", "second leading", "ledgerType", "LEADING")), "one leading ledger");
        assertThrows(PlatformException.class, () -> e.ref(FiW3Ledgers.LEDGER_GROUP, "G9", m("name", "x", "ledgers", "L1,NOPE")));
        e.ref(FiW3Ledgers.LEDGER_GROUP, "GRP", m("name", "Group", "ledgers", "L1"));
        assertTrue(e.nl.ledgersOfGroup("1000", "GRP").isEmpty(), "the switch is off: no ledger is usable");
        e.on(FiW3Ledgers.CFG_NONLEADING);
        assertEquals(List.of("L1"), e.nl.ledgersOfGroup("1000", "GRP"));
        assertTrue(e.nl.isNonLeading("1000", "L1"));
        assertFalse(e.nl.isNonLeading("1000", "L0"));
        assertFalse(e.nl.isNonLeading("2000", "L1"), "bound to company 1000");
    }

    @Test void anAreaRunPostsToTheNonLeadingLedgerOnlyAndTheLeadingChainIsUntouched() {
        FiW3Env e = env(); e.on(FiW3Assets.CFG_AREAS);
        FiW3AssetsTest.asset(e, "IT", "2026-04-10", 1_200_000);
        FiW3AssetsTest.method(e, "SL", "STRAIGHT_LINE");
        e.ref(FiW3Assets.DEP_AREA, "GRPBOOK", m("name", "Group book", "areaType", "GROUP", "ledger", "L1"));
        FiW3AssetsTest.rule(e, "RG", "GRPBOOK", "SL", m("lifeMonths", 24L));
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> FiW3AssetsTest.areaRun(e, "GRPBOOK", "2026-06", null)).getMessage().contains("not an active non-leading"));
        e.on(FiW3Ledgers.CFG_NONLEADING);
        String head = e.ledgerHead.get(); List<String> chain = e.ledgerChain.get();
        Doc run = FiW3AssetsTest.areaRun(e, "GRPBOOK", "2026-06", null);
        assertEquals(head, e.ledgerHead.get());
        assertEquals(chain, e.ledgerChain.get());
        assertEquals(150_000L, run.amount());
        @SuppressWarnings("unchecked") List<Object> rows = (List<Object>) e.nl.trialBalance("1000", "L1", null).get("rows");
        assertEquals(2, rows.size());
        assertEquals(true, e.nl.trialBalance("1000", "L1", null).get("balanced"));
        assertEquals(true, e.nl.verify("1000", "L1").get("ok"));
    }

    @Test void mirrorIsIdempotentAndAdjustmentsMakeTheLedgersDiffer() {
        FiW3Env e = env(); e.on(FiW3Ledgers.CFG_NONLEADING);
        FiW3AssetsTest.asset(e, "IT", "2026-04-10", 1_200_000);
        e.run("2026-06", "2026-06-30");
        String head = e.ledgerHead.get();
        var r1 = e.nl.mirror("1000", "L1", null, null, e.user);
        assertTrue(Data.lng(r1, "copied") > 0);
        var r2 = e.nl.mirror("1000", "L1", null, null, e.user);
        assertEquals(0L, Data.lng(r2, "copied"));
        assertEquals(Data.lng(r1, "copied"), Data.lng(r2, "alreadyThere"));
        assertEquals(true, e.nl.compare("1000", "L1", null).get("identical"), "a mirror equals the leading ledger");
        Doc adj = e.engine.create("fi", FiW3Ledgers.LEDGER_ADJ, m("companyCode", "1000", "ledger", "L1", "postingDate", "2026-06-30", "reason", "Group policy: shorter life"),
                List.of(m("account", "540100", "debit", 40_000L, "credit", 0L, "memo", "extra depreciation"), m("account", "110900", "debit", 0L, "credit", 40_000L, "memo", "extra depreciation")), e.user);
        e.act(FiW3Ledgers.LEDGER_ADJ, adj.number(), "post", Map.of());
        assertEquals(head, e.ledgerHead.get(), "the leading ledger does not change");
        @SuppressWarnings("unchecked") List<Map<String, Object>> diff = (List<Map<String, Object>>) e.nl.compare("1000", "L1", null).get("differences");
        assertEquals(2, diff.size());
        assertEquals(true, e.nl.verify("1000", "L1").get("ok"));
        assertEquals(true, e.nl.trialBalance("1000", "L1", null).get("balanced"));
    }

    @Test void anUnbalancedOrUnknownLedgerAdjustmentIsRefusedAndATamperedChainIsDetected() {
        FiW3Env e = env();
        Doc bad = e.engine.create("fi", FiW3Ledgers.LEDGER_ADJ, m("companyCode", "1000", "ledger", "L1", "postingDate", "2026-06-30", "reason", "x"),
                List.of(m("account", "540100", "debit", 40_000L, "credit", 0L), m("account", "110900", "debit", 0L, "credit", 30_000L)), e.user);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.act(FiW3Ledgers.LEDGER_ADJ, bad.number(), "post", Map.of())).getMessage().contains("switched off"));
        e.on(FiW3Ledgers.CFG_NONLEADING);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.act(FiW3Ledgers.LEDGER_ADJ, bad.number(), "post", Map.of())).getMessage().contains("balance"));
        Doc ok = e.engine.create("fi", FiW3Ledgers.LEDGER_ADJ, m("companyCode", "1000", "ledger", "L1", "postingDate", "2026-06-30", "reason", "x"),
                List.of(m("account", "540100", "debit", 40_000L, "credit", 0L), m("account", "110900", "debit", 0L, "credit", 40_000L)), e.user);
        e.act(FiW3Ledgers.LEDGER_ADJ, ok.number(), "post", Map.of());
        Doc entry = e.p.records().of("fi").list(com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(FiW3Ledgers.ENTRY)).get(0);
        Map<String, Object> d = new java.util.LinkedHashMap<>(entry.data());
        @SuppressWarnings("unchecked") List<Map<String, Object>> ls = (List<Map<String, Object>>) d.get("lines");
        ls.get(0).put("debit", 1L);
        e.p.records().of("fi").update(entry.withData(d));
        assertEquals(false, e.nl.verify("1000", "L1").get("ok"));
    }
}
