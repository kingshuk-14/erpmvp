package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.fi.api.FiW2;
import com.alphaxine.alphavyne.fi.api.GrIrBalanceProvider;
import com.alphaxine.alphavyne.fi.internal.service.FiGrIrService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** FI-045: old GR/IR balances from Materials Management are proposed and cleared once, by a journal, behind a switch. */
class FiGrIrW2Test {
    @Test @SuppressWarnings("unchecked") void oldBalancesAreProposedAndClearedOnceAndOnlyWhenConfigured() {
        FinCoW2Env e = FinCoW2Env.inMemory();
        GrIrBalanceProvider mm = (company, asOf) -> List.of(new GrIrBalanceProvider.Item("PO-1", 1, "V1", "INR", 40_000L, LocalDate.parse("2026-06-01"), 200),
                new GrIrBalanceProvider.Item("PO-2", 1, "V1", "INR", 10_000L, LocalDate.parse("2026-11-20"), 20), new GrIrBalanceProvider.Item("PO-3", 2, "V2", "USD", 5_000L, LocalDate.parse("2026-01-01"), 300));
        FiGrIrService svc = new FiGrIrService(List.of(mm), e.p.records(), e.p.config(), e.p.org(), e.fiEnv.ledger);
        LocalDate asOf = LocalDate.parse("2026-12-20");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> svc.proposal("1000", asOf)).getMessage().contains("not set"));
        e.p.config().values.put(FiW2.CFG_GRIR_MIN_AGE, 90L);
        Map<String, Object> p = svc.proposal("1000", asOf);
        assertEquals(40_000L, p.get("total"));
        assertEquals(1, ((List<?>) p.get("rows")).size());
        assertEquals(1, ((List<?>) p.get("notCleared")).size(), "the dollar line is not cleared here");
        assertThrows(PlatformException.Conflict.class, () -> svc.post("1000", asOf, "u"), "off");
        e.p.config().values.put(FiW2.CFG_GRIR_ENABLED, true);
        assertThrows(PlatformException.Invalid.class, () -> svc.post("1000", asOf, "u"), "accounts unset");
        e.p.config().values.put(FiW2.CFG_GRIR_ACCOUNT, "230600");
        e.p.config().values.put(FiW2.CFG_GRIR_OFFSET, "510500");
        svc.post("1000", asOf, "u");
        assertEquals(40_000L, e.ledgerBalance.applyAsLong("230600"));
        assertEquals(-40_000L, e.ledgerBalance.applyAsLong("510500"));
        assertThrows(PlatformException.Conflict.class, () -> svc.post("1000", asOf, "u"), "the same line is not cleared twice");
        assertThrows(PlatformException.Conflict.class, () -> new FiGrIrService(List.of(), e.p.records(), e.p.config(), e.p.org(), e.fiEnv.ledger).proposal("1000", asOf), "no provider fails closed");
    }
}
