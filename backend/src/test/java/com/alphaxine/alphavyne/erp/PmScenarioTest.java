package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Plant maintenance over the real services (in-memory stores and ledger): equipment hierarchy, due plans, breakdown flow, spares through stock and ledger, labour and spares in Controlling, cost per equipment. */
class PmScenarioTest {
    static final class Fix {
        final ErpEnv e;
        final String spare;
        final Doc pump, motor;

        Fix() { this(ErpEnv.inMemory()); }

        Fix(ErpEnv env) {
            this.e = env;
            spare = e.material("Bearing", "EA");
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MNT", true, Map.of("name", "Maintenance", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", spare, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
            Doc mv = e.create("mm", MmDocTypes.MOVE, ErpEnv.m("movementType", "INITIAL_STOCK", "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", spare, "qty", 10L, "unitPrice", 2_500L)));
            e.act("mm", MmDocTypes.MOVE, mv.number(), "post", e.user);
            pump = e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Cooling pump (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "meterUnit", "hours"), null);
            motor = e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Pump motor (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "parent", pump.number()), null);
        }

        Doc order(Doc eq, String type, Object... lineKv) {
            return e.create("pm", PmDocTypes.ORDER, ErpEnv.m("equipment", eq.number(), "companyCode", "1000", "plant", "1010", "storageLocation", "0001", "type", type, "description", "Replace bearing (test)", "plannedDate", "2026-11-20"),
                    lineKv.length == 0 ? List.of() : List.of(ErpEnv.m("material", lineKv[0], "qty", lineKv[1], "uom", "EA")));
        }
    }

    @Test void hierarchyCannotLoopAndTheMeterOnlyGoesForward() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("pm", PmDocTypes.EQUIPMENT, f.pump.number(), ErpEnv.m("name", "Cooling pump (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "parent", f.motor.number()), List.of(), f.pump.version(), f.e.user), "the pump cannot be part of its own motor");
        f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, f.pump.number(), "record_meter", ErpEnv.m("reading", 400L), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, f.pump.number(), "record_meter", ErpEnv.m("reading", 399L), f.e.user));
        f.e.act("pm", PmDocTypes.EQUIPMENT, f.motor.number(), "deactivate", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.order(f.motor, "CORRECTIVE"), "no order on equipment that is out of service");
    }

    @Test void duePlansBecomeOrdersOnceAndCompletionMovesTheNextDueDate() {
        Fix f = new Fix();
        Doc cal = f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Quarterly lubrication (test)", "kind", "CALENDAR", "intervalDays", 30L, "lastDoneDate", "2026-10-01", "storageLocation", "0001"), List.of(ErpEnv.m("material", f.spare, "qty", 2L, "uom", "EA")));
        assertEquals("2026-10-31", cal.data().get("nextDueDate"));
        Doc met = f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Overhaul every 500 hours (test)", "kind", "METER", "intervalMeter", 500L, "lastDoneMeter", 0L), null);
        assertEquals(500_000L, Data.lng(met.data(), "nextDueMeterMilli"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "x", "kind", "CALENDAR"), null), "needs an interval");
        assertTrue(f.e.pmFlows.generateDue(LocalDate.parse("2026-10-30"), f.e.user).isEmpty());
        List<String> made = f.e.pmFlows.generateDue(LocalDate.parse("2026-11-20"), f.e.user);
        assertEquals(1, made.size(), "the meter plan is not due yet");
        assertTrue(f.e.pmFlows.generateDue(LocalDate.parse("2026-11-20"), f.e.user).isEmpty(), "an open order exists: not generated twice");
        Doc o = f.e.engine.get("pm", PmDocTypes.ORDER, made.get(0), f.e.user);
        assertEquals("PREVENTIVE", o.data().get("type"));
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "issue_parts", f.e.user);
        assertEquals(5_000L, f.e.ledgerBalance.applyAsLong("510600"), "2 x 25.00 consumed");
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("pm", PmDocTypes.ORDER, o.number(), "issue_parts", f.e.user), "already issued");
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", ErpEnv.m("minutes", 90L, "technician", "R. Iyer (demo)"), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("pm", PmDocTypes.ORDER, o.number(), "cancel", f.e.user), "cost is booked");
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", ErpEnv.m("findings", "Greased, no wear (test)"), f.e.user);
        Doc planAfter = f.e.engine.get("pm", PmDocTypes.PLAN, cal.number(), f.e.user);
        assertEquals(LocalDate.now(f.e.p.clock()).plusDays(30).toString(), planAfter.data().get("nextDueDate"), "the next due date follows the completion");
        Doc settled = f.e.act("pm", PmDocTypes.ORDER, o.number(), "settle", f.e.user);
        assertEquals(5_000L + 90_000L, Data.lng(settled.data(), "totalCost"), "spares 50.00 + 90 minutes at 600.00 per hour");
        Map<String, Object> act = f.e.costing.actuals("1000", null, null, "CC-MNT");
        assertEquals(95_000L, ((Number) act.get("total")).longValue(), "Controlling carries both on the equipment's cost centre");
        // the meter plan falls due when the reading passes the threshold
        f.e.engine.transition("pm", PmDocTypes.EQUIPMENT, f.pump.number(), "record_meter", ErpEnv.m("reading", 520L), f.e.user);
        assertEquals(1, f.e.pmFlows.generateDue(LocalDate.parse("2026-11-21"), f.e.user).size());
    }

    @Test void breakdownNotificationToOrderToRootCauseAndTheCostReport() {
        Fix f = new Fix();
        Doc n = f.e.create("pm", PmDocTypes.NOTIFICATION, ErpEnv.m("equipment", f.pump.number(), "type", "BREAKDOWN", "description", "Bearing noise, seized (test)", "priority", "URGENT", "reportedBy", "operator"), null);
        Doc o = f.e.pmFlows.orderFromNotification(n.number(), "0001", f.e.user);
        assertEquals("BREAKDOWN", o.data().get("type"));
        assertEquals("ORDERED", f.e.engine.get("pm", PmDocTypes.NOTIFICATION, n.number(), f.e.user).status());
        assertThrows(PlatformException.Conflict.class, () -> f.e.pmFlows.orderFromNotification(n.number(), "0001", f.e.user), "one order per notification");
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", ErpEnv.m("minutes", 30L), f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", ErpEnv.m("findings", "Bearing replaced (test)"), f.e.user);
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "settle", f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.e.act("pm", PmDocTypes.NOTIFICATION, n.number(), "close", f.e.user), "the root cause is mandatory");
        assertEquals("CLOSED", f.e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "close", ErpEnv.m("rootCause", "Lack of lubrication (test)"), f.e.user).status());
        Doc withParts = f.order(f.pump, "CORRECTIVE", f.spare, 20L);   // more than the 10 in stock
        f.e.act("pm", PmDocTypes.ORDER, withParts.number(), "release", f.e.user);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.act("pm", PmDocTypes.ORDER, withParts.number(), "issue_parts", f.e.user)).getMessage().contains("in stock"));
        Map<String, Object> rep = f.e.maintenance.costs("1000");
        assertEquals(1, ((List<?>) rep.get("rows")).size());
        @SuppressWarnings("unchecked") Map<String, Object> row = (Map<String, Object>) ((List<?>) rep.get("rows")).get(0);
        assertEquals(30_000L, ((Number) row.get("labour")).longValue());
        assertEquals(2L, ((Number) row.get("orders")).longValue());
        assertEquals(1L, ((Number) row.get("breakdowns")).longValue());
    }
}
