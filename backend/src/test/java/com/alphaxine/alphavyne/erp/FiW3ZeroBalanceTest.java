package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiLedgerDims;
import com.alphaxine.alphavyne.fi.api.FiW3Ledgers;
import com.alphaxine.alphavyne.fi.api.LedgerDimensionProvider;
import com.alphaxine.alphavyne.fi.api.LineDimensions;
import com.alphaxine.alphavyne.fi.api.LineDimensions.Kind;
import com.alphaxine.alphavyne.fi.internal.domain.Draft;
import com.alphaxine.alphavyne.fi.internal.domain.Draft.DraftLine;
import com.alphaxine.alphavyne.fi.internal.domain.EntryScope;
import com.alphaxine.alphavyne.fi.internal.domain.EntryType;
import com.alphaxine.alphavyne.fi.internal.domain.JournalEntry;
import com.alphaxine.alphavyne.fi.internal.domain.LedgerException;
import com.alphaxine.alphavyne.fi.internal.service.LedgerDimensionService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** FI-008 zero balancing by profit centre and segment: off = the same ledger; on = every document balances per profit centre. */
class FiW3ZeroBalanceTest {
    static final LedgerDimensionProvider ANY = new LedgerDimensionProvider() {
        @Override public Set<Kind> kinds() { return Set.of(Kind.PROFIT_CENTRE, Kind.SEGMENT, Kind.COST_CENTRE); }
        @Override public Check check(String c, Kind k, String code, LocalDate d) { return Check.OK; }
    };

    static FiW3Env env() {
        FiW3Env e = FiW3AssetsTest.env();
        e.fiEnv.dimPolicy.delegate = new LedgerDimensionService(e.p.config(), e.p.records(), List.of(ANY));
        return e;
    }

    static Draft draft(DraftLine... l) { return new Draft("1000", LocalDate.parse("2026-11-19"), EntryType.STANDARD, EntryScope.ALL, "t", "", List.of(l), null); }

    static DraftLine dr(String a, long x, String pc, String seg) { return new DraftLine(a, x, 0L, null, null, null, null, LineDimensions.of(null, pc, seg, null, null)); }
    static DraftLine cr(String a, long x, String pc, String seg) { return new DraftLine(a, 0L, x, null, null, null, null, LineDimensions.of(null, pc, seg, null, null)); }

    @Test void withTheSwitchOffTheLedgerIsTheSameAsWithoutTheFeature() {
        FiW3Env a = env(), b = env();
        b.p.config().values.put(FiW3Ledgers.CFG_ZERO_BALANCE_ACCOUNT, "320300");
        a.p.config().values.put(FiLedgerDims.CFG_ENABLED, true); b.p.config().values.put(FiLedgerDims.CFG_ENABLED, true);
        a.fiEnv.ledger.post(draft(dr("550100", 100, "PC1", null), cr("160200", 100, null, null)), "t");
        b.fiEnv.ledger.post(draft(dr("550100", 100, "PC1", null), cr("160200", 100, null, null)), "t");
        assertEquals(a.fiEnv.store.entries("1000"), b.fiEnv.store.entries("1000"));
        assertEquals(2, b.fiEnv.store.entries("1000").get(0).lines().size());
    }

    @Test void aDocumentWithTwoProfitCentresBalancesPerProfitCentreAndSegmentOnTheClearingAccount() {
        FiW3Env e = env();
        e.p.config().values.put(FiLedgerDims.CFG_ENABLED, true); e.p.config().values.put(FiW3Ledgers.CFG_ZERO_BALANCE, true); e.p.config().values.put(FiW3Ledgers.CFG_ZERO_BALANCE_ACCOUNT, "320300");
        e.fiEnv.ledger.post(draft(dr("550100", 60, "PC1", "S1"), dr("550100", 40, "PC2", "S1"), cr("160200", 100, null, null)), "t");
        JournalEntry x = e.fiEnv.store.entries("1000").get(0);
        assertEquals(6, x.lines().size(), "three lines plus one balancing line per bucket");
        Map<String, Long> perPc = new java.util.TreeMap<>();
        for (var l : x.lines()) perPc.merge(l.dims() == null ? "-" : l.dims().profitCentre(), l.debit() - l.credit(), Long::sum);
        assertEquals(0L, perPc.get("PC1")); assertEquals(0L, perPc.get("PC2")); assertEquals(0L, perPc.get("-"));
        assertEquals(0, x.lines().stream().mapToLong(l -> l.debit() - l.credit()).sum());
        assertTrue(e.fiEnv.ledger.verifyChain("1000").ok());
        // one profit centre only: nothing is added
        e.fiEnv.ledger.post(draft(dr("550100", 10, "PC1", "S1"), cr("550100", 10, "PC1", "S1")), "t");
        assertEquals(2, e.fiEnv.store.entries("1000").get(1).lines().size());
    }

    @Test void withoutAUsableClearingAccountAnUnbalancedDocumentIsRefusedAndNothingIsPosted() {
        FiW3Env e = env();
        e.p.config().values.put(FiLedgerDims.CFG_ENABLED, true); e.p.config().values.put(FiW3Ledgers.CFG_ZERO_BALANCE, true);
        assertTrue(assertThrows(LedgerException.class, () -> e.fiEnv.ledger.post(draft(dr("550100", 60, "PC1", null), cr("160200", 60, null, null)), "t")).getMessage().contains("not set"));
        e.p.config().values.put(FiW3Ledgers.CFG_ZERO_BALANCE_ACCOUNT, "150100");
        assertTrue(assertThrows(LedgerException.class, () -> e.fiEnv.ledger.post(draft(dr("550100", 60, "PC1", null), cr("160200", 60, null, null)), "t")).getMessage().contains("reconciliation account"));
        assertEquals(0, e.fiEnv.store.entries("1000").size());
    }
}
