package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CostingApi;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 5 PS-006: project bookings reconcile with Controlling booking by booking, and budget against actual is available per cost centre. */
class PsReconcileTest {
    @Test void everyBookingIsInControllingAtItsOwnAmountAndADriftIsNamed() {
        PsScenarioTest.Fix f = new PsScenarioTest.Fix();
        Doc p = f.project(List.of(PsScenarioTest.Fix.w("1", "Civil", null, 100_000L), PsScenarioTest.Fix.w("2", "Equipment", null, 20_000L)));
        f.e.act("ps", PsDocTypes.PROJECT, p.number(), "release", f.e.user);
        Doc a = f.book(f.pm, p, "1", 60_000L);
        Doc b = f.book(f.pm, p, "2", 5_000L);
        Doc over = f.book(f.pm, p, "1", 50_000L);           // blocked: posted nowhere
        assertEquals("BLOCKED", over.status());
        Map<String, Object> r = f.e.projects.reconcile(p.number());
        assertEquals(true, r.get("reconciled"), r.toString());
        assertEquals(65_000L, Data.lng(r, "psTotal"));
        assertEquals(65_000L, Data.lng(r, "controllingTotal"));
        assertEquals(2L, Data.lng(r, "bookingsChecked"), "the blocked booking is not checked");
        // reversal nets to zero on both sides
        f.e.engine.transition("ps", PsDocTypes.COST, b.number(), "reverse", ErpEnv.m("reason", "booked twice (demo)"), f.pm);
        assertEquals(true, f.e.projects.reconcile(p.number()).get("reconciled"));
        // somebody posts an extra actual against the same source in Controlling: the drift is named
        f.e.costing.record(new CostingApi.Actual("CC-PRJ", "1000", LocalDate.parse("2026-11-20"), "Subcontract (demo)", 1_500L, "INR", a.number(), "Stray posting (test)"), "test");
        Map<String, Object> d = f.e.projects.reconcile(p.number());
        assertFalse((Boolean) d.get("reconciled"));
        assertEquals(1_500L, Data.lng(d, "difference"));
        Map<?, ?> row = (Map<?, ?>) ((List<?>) d.get("differences")).get(0);
        assertEquals(a.number(), row.get("booking"));
        assertEquals(61_500L, Data.lng((Map<String, Object>) row, "controllingAmount"));
    }

    @Test void budgetAgainstActualIsAvailablePerCostCentre() {
        PsScenarioTest.Fix f = new PsScenarioTest.Fix();
        Doc p1 = f.project(List.of(PsScenarioTest.Fix.w("1", "Civil", null, 100_000L)));
        Doc p2 = f.project(List.of(PsScenarioTest.Fix.w("1", "Plant", null, 50_000L)));
        f.e.act("ps", PsDocTypes.PROJECT, p1.number(), "release", f.e.user);
        f.e.act("ps", PsDocTypes.PROJECT, p2.number(), "release", f.e.user);
        f.book(f.pm, p1, "1", 30_000L);
        f.book(f.pm, p2, "1", 10_000L);
        Map<String, Object> v = f.e.projects.costCentreView("1000");
        List<Map<String, Object>> rows = (List<Map<String, Object>>) v.get("rows");
        assertEquals(1, rows.size());
        assertEquals("CC-PRJ", rows.get(0).get("costCentre"));
        assertEquals(150_000L, Data.lng(rows.get(0), "budget"));
        assertEquals(40_000L, Data.lng(rows.get(0), "actual"));
        assertEquals(2, ((List<?>) rows.get(0).get("projects")).size());
        assertTrue(Data.lng(v, "totalBudget") == 150_000L && Data.lng(v, "totalActual") == 40_000L);
    }
}
