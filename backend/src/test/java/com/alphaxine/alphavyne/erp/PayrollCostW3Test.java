package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.co.api.CoPayroll;
import com.alphaxine.alphavyne.co.api.PayrollCostSource;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** CO-069: a posted payroll run becomes cost-centre actuals by the component mapping; everything that cannot be placed refuses the whole transfer. */
class PayrollCostW3Test {
    static CoPsW3Env env(List<PayrollCostSource.Line> lines) {
        CoPsW3Env e = CoPsW3Env.inMemory();
        for (String c : new String[] {"CC-A", "CC-B"}) e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new Change(c, true, Map.of("name", c, "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        e.payrollSources.add(run -> run.equals("PR-1") ? Optional.of(new PayrollCostSource.Run("PR-1", "1000", "INR", LocalDate.parse("2026-11-30"), lines)) : Optional.empty());
        return e;
    }

    static Doc draft(CoPsW3Env e, String run) { return e.create("co", CoPayroll.TRANSFER, m("companyCode", "1000", "payRun", run), null); }

    @Test void nothingIsTransferredWithoutARunAMappingAndTheSwitch() {
        CoPsW3Env e = env(List.of(new PayrollCostSource.Line("E1", "CC-A", "GROSS", 500_000L), new PayrollCostSource.Line("E2", "CC-B", "GROSS", 300_000L)));
        Doc none = draft(e, "PR-9");
        e.p.config().values.put(CoPayroll.CFG_ENABLED, true);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoPayroll.TRANSFER, none.number(), "post", Map.of(), e.user)).getMessage().contains("not available"), "no payroll engine, no run");
        Doc d = draft(e, "PR-1");
        e.p.config().values.put(CoPayroll.CFG_ENABLED, false);
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoPayroll.TRANSFER, d.number(), "post", Map.of(), e.user), "switch off");
        e.p.config().values.put(CoPayroll.CFG_ENABLED, true);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoPayroll.TRANSFER, d.number(), "post", Map.of(), e.user), "GROSS is not mapped");
        assertEquals(0L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, null), "total"));
        assertThrows(PlatformException.Invalid.class, () -> draft(e, "PR-1"), "one transfer per run");
    }

    @Test void aRunIsTransferredPerCostCentreAndElementAndReversed() {
        CoPsW3Env e = env(List.of(new PayrollCostSource.Line("E1", "CC-A", "GROSS", 500_000L), new PayrollCostSource.Line("E2", "CC-A", "GROSS", 250_000L), new PayrollCostSource.Line("E3", "CC-B", "GROSS", 300_000L), new PayrollCostSource.Line("E3", "CC-B", "NETDED", 40_000L)));
        e.refs.create("co", CoPayroll.MAP, new Change("GROSS", true, m("name", "Gross pay", "treatment", "COST", "costElement", "Salaries")), e.user);
        assertThrows(PlatformException.class, () -> e.refs.create("co", CoPayroll.MAP, new Change("BAD", true, m("name", "x", "treatment", "COST")), e.user));
        e.refs.create("co", CoPayroll.MAP, new Change("NETDED", true, m("name", "Deduction", "treatment", "EXCLUDE")), e.user);
        e.p.config().values.put(CoPayroll.CFG_ENABLED, true);
        String head = e.ledgerHead.get();
        Map<String, Object> pv = e.payService.preview("1000", "PR-1");
        assertEquals(1_050_000L, Data.lng(pv, "total"), "excluded lines are not cost");
        assertEquals(40_000L, Data.lng(pv, "excluded"));
        Doc d = e.engine.transition("co", CoPayroll.TRANSFER, draft(e, "PR-1").number(), "post", Map.of(), e.user);
        assertEquals("POSTED", d.status());
        assertEquals(1_050_000L, Data.lng(d.data(), "total"));
        assertEquals(750_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-A"), "total"));
        assertEquals(300_000L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, "CC-B"), "total"));
        assertEquals(head, e.ledgerHead.get(), "the ledger side is the payroll posting itself");
        e.engine.transition("co", CoPayroll.TRANSFER, d.number(), "reverse", m("reason", "Rerun"), e.user);
        assertEquals(0L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, null), "total"));
        draft(e, "PR-1");   // a reversed transfer frees the run
    }

    @Test void aLineWithoutACostCentreOrWithProjectLabourAlsoCostedRefusesTheWholeRun() {
        CoPsW3Env e = env(List.of(new PayrollCostSource.Line("E1", "CC-A", "GROSS", 500_000L), new PayrollCostSource.Line("E2", "", "GROSS", 100_000L)));
        e.refs.create("co", CoPayroll.MAP, new Change("GROSS", true, m("name", "Gross pay", "treatment", "COST", "costElement", "Salaries")), e.user);
        e.p.config().values.put(CoPayroll.CFG_ENABLED, true);
        Doc d = draft(e, "PR-1");
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("co", CoPayroll.TRANSFER, d.number(), "post", Map.of(), e.user)).getMessage().contains("no cost centre"));
        assertEquals(0L, Data.lng(((ErpEnv) e).costing.actuals("1000", null, null, null), "total"), "all or nothing");
        e.p.config().values.put(CoPayroll.CFG_LABOUR_COST, true);
        assertTrue(assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("co", CoPayroll.TRANSFER, d.number(), "post", Map.of(), e.user)).getMessage().contains("twice"));
    }
}
