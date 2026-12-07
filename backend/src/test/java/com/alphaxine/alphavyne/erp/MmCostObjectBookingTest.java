package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pp.api.PpDocTypes;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-014 / CO-007: a goods issue to a project, production order or maintenance order is booked as actual cost by the module that owns the object, in the transaction of the issue (in-memory real services and ledger). */
class MmCostObjectBookingTest {
    static Doc issue(ErpEnv e, String type, String object, String wbs, String material, long qty) {
        Map<String, Object> h = ErpEnv.m("movementType", "ISSUE_COST_OBJECT", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR", "costObject", object, "costObjectType", type);
        if (wbs != null) h.put("wbs", wbs);
        Doc mv = e.create("mm", MmDocTypes.MOVE, h, List.of(ErpEnv.m("material", material, "qty", qty)));
        return e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
    }

    @Test void anIssueToAProjectBecomesAProjectCostBookingOnTheWbsElementAndAnActualOnTheProjectCostCentre() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), f.e.user);
        Doc prj = f.e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"),
                List.of(ErpEnv.m("wbs", "1", "name", "Civil", "budget", 50_000L), ErpEnv.m("wbs", "2", "name", "Tiny", "budget", 10_000L)));
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "PROJECT", prj.number(), "1", f.goods, 1), "a planned project takes no cost until it is released");
        f.e.act("ps", PsDocTypes.PROJECT, prj.number(), "release", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "PROJECT", prj.number(), null, f.goods, 1), "the WBS element is required");
        Doc mv = issue(f.e, "PROJECT", prj.number(), "1", f.goods, 5);
        assertEquals(20_000L, Data.lng(mv.data(), "costBooked"), "5 pieces at the moving-average cost 40.00");
        List<Doc> bookings = f.e.p.records().of("ps").list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number()));
        assertEquals(1, bookings.size());
        Doc b = bookings.get(0);
        assertEquals("POSTED", b.status());
        assertEquals(20_000L, b.amount());
        assertEquals("1", Data.str(b.data(), "wbs"));
        assertEquals("MATERIAL_CONSUMPTION", Data.str(b.data(), "costElement"));
        assertTrue(Data.str(b.data(), "source").contains(mv.number()));
        Map<String, Object> act = ((ErpEnv) f.e).costing.actuals("1000", null, null, "CC-PRJ");
        assertEquals(20_000L, ((Number) act.get("total")).longValue(), "Controlling sees it on the project cost centre");
        Map<String, Object> report = f.e.projects.budgetVsActual(prj.number());
        assertEquals(20_000L, ((Number) report.get("totalActual")).longValue(), "the project's actual cost includes the issue");
        // budget control: WBS 2 has 100.00, an issue of 5 x 40.00 would exceed it and the block cannot park a physical issue: refused, nothing moves
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "PROJECT", prj.number(), "2", f.goods, 5), "over the budget of the WBS element");
        assertEquals(1, f.e.p.records().of("ps").list(RecordStore.Query.of(PsDocTypes.COST).data("project", prj.number())).size());
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "PROJECT", prj.number(), "9", f.goods, 1), "a WBS element that is not in the project");
        // with the block off the overrun is booked and flagged
        f.e.p.config().values.put("ps.budget.block_overrun", false);
        issue(f.e, "PROJECT", prj.number(), "2", f.goods, 5);
        Doc over = f.e.p.records().of("ps").list(RecordStore.Query.of(PsDocTypes.COST).data("wbs", "2")).get(0);
        assertEquals(Boolean.TRUE, over.data().get("overBudget"));
    }

    @Test void anIssueToAProductionOrderAddsToItsIssuedValueAndWorkInProgress() {
        PpScenarioTest.Fix f = new PpScenarioTest.Fix(SalesExtEnv.inMemory());
        Doc o = f.e.create("pp", PpDocTypes.PRODORDER, ErpEnv.m("material", f.fg, "plant", "1010", "companyCode", "1000", "storageLocation", "0001", "qty", 10L, "docDate", "2026-11-20", "currency", "INR"), null);
        f.act(o, "release");
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "PRODUCTION_ORDER", "PRD-9999999", null, f.a, 1), "an order that does not exist");
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("140300"));
        long consumption = f.e.ledgerBalance.applyAsLong("510600");
        Doc mv = issue(f.e, "PRODUCTION_ORDER", o.number(), null, f.a, 3);
        assertEquals(3_000L, Data.lng(mv.data(), "costBooked"), "3 housings at 10.00");
        assertEquals(3_000L, f.e.ledgerBalance.applyAsLong("140300"), "posted to work in process (production event), not to the consumption account");
        assertEquals(consumption, f.e.ledgerBalance.applyAsLong("510600"), "the consumption account did not move");
        Doc after = f.get(o);
        assertEquals(3_000L, Data.lng(after.data(), "issuedValue"));
        assertEquals(3_000L, Data.lng(after.data(), "materialsIssuedValue"));
        assertEquals(1, ((List<?>) after.data().get("materialsIssues")).size());
        // the order's own issue adds to the same figure; work in process and issued value stay in step with the ledger
        f.act(o, "issue");
        assertEquals(25_000L + 3_000L, f.e.ledgerBalance.applyAsLong("140300"));
        assertEquals(25_000L + 3_000L, Data.lng(f.get(o).data(), "issuedValue"));
        // settlement clears work in process including the Materials issue
        f.act(o, "confirm", "operation", 10L, "minutes", 48L);
        f.act(o, "receive", "qty", 10L);
        f.act(o, "complete");
        f.act(o, "settle");
        assertEquals(0L, f.e.ledgerBalance.applyAsLong("140300"), "work in process is cleared, the Materials issue included");
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "PRODUCTION_ORDER", o.number(), null, f.a, 1), "a settled order takes no more material");
    }

    @Test void anIssueToAMaintenanceOrderAddsPartsCostAndAnActualOnTheEquipmentCostCentre() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix(SalesExtEnv.inMemory());
        Doc o = f.order(f.pump, "CORRECTIVE");
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> issue(f.e, "MAINTENANCE_ORDER", "MO-9999999", null, f.spare, 1));
        long consumption = f.e.ledgerBalance.applyAsLong("510600");
        Doc mv = issue(f.e, "MAINTENANCE_ORDER", o.number(), null, f.spare, 2);
        assertEquals(5_000L, Data.lng(mv.data(), "costBooked"), "2 bearings at 25.00");
        Doc after = f.e.engine.get("pm", PmDocTypes.ORDER, o.number(), f.e.user);
        assertEquals(5_000L, Data.lng(after.data(), "partsValue"));
        assertEquals(1, ((List<?>) after.data().get("materialsIssues")).size());
        Map<String, Object> act = ((ErpEnv) f.e).costing.actuals("1000", null, null, "CC-MNT");
        assertEquals(5_000L, ((Number) act.get("total")).longValue(), "spares are an actual of the equipment's cost centre");
        assertEquals(consumption + 5_000L, f.e.ledgerBalance.applyAsLong("510600"), "the issue posted to consumption");
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", ErpEnv.m("findings", "Replaced (test)"), f.e.user);
        Doc settled = f.e.act("pm", PmDocTypes.ORDER, o.number(), "settle", f.e.user);
        assertEquals(5_000L, Data.lng(settled.data(), "totalCost"), "the order's total cost includes the Materials issue");
    }
}
