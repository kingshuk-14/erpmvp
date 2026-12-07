package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.ps.api.PsDocTypes;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** MM-014: a reservation is validated by the module that owns the cost object (project, production order, maintenance order), over the real services. */
class ReservationCostObjectTest {
    Doc reserve(ErpEnv e, String material, String type, String object) {
        return e.create("mm", MmDocTypes.RESV, ErpEnv.m("companyCode", "1000", "plant", "1010", "costObjectType", type, "costObject", object, "requiredDate", "2026-12-01"), List.of(ErpEnv.m("material", material, "qty", 2)));
    }

    static void refused(java.util.concurrent.Callable<Object> x, String part) {
        try { x.call(); } catch (PlatformException.Invalid ex) { assertTrue(ex.getMessage().contains(part), "expected '" + part + "' in: " + ex.getMessage()); return; } catch (Exception ex) { throw new AssertionError("unexpected " + ex, ex); }
        throw new AssertionError("expected a refusal containing '" + part + "'");
    }

    @Test void projectProductionOrderAndMaintenanceOrderAreCheckedAgainstTheirOwnModules() {
        ErpEnv e = ErpEnv.inMemory();
        e.p.config().values.put("mm.reservation.skip_availability_check", true);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-PRJ", true, Map.of("name", "Projects", "activityRatePerHour", 0L, "profitCentre", "PC-1")), e.user);
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        String m = e.material("Reserved item", "EA");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", m, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), List.of());
        Doc prj = e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Plant extension (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"),
                List.of(ErpEnv.m("wbs", "1", "name", "Civil", "budget", 100_000L)));
        assertEquals("OPEN", reserve(e, m, "PROJECT", prj.number()).status());
        refused(() -> reserve(e, m, "PROJECT", "PJ-9999999"), "does not exist");
        refused(() -> reserve(e, m, "PRODUCTION_ORDER", "PRD-9999999"), "Production order PRD-9999999 does not exist");
        refused(() -> reserve(e, m, "MAINTENANCE_ORDER", "MO-9999999"), "Maintenance order MO-9999999 does not exist");
        // a cancelled project takes no reservations
        e.engine.transition("ps", PsDocTypes.PROJECT, prj.number(), "cancel", Map.of(), e.user);
        refused(() -> reserve(e, m, "PROJECT", prj.number()), "material cannot be reserved for it");
        // the project's company must match the reservation's
        Doc other = e.create("ps", PsDocTypes.PROJECT, ErpEnv.m("name", "Other (demo)", "companyCode", "1000", "startDate", "2026-11-01", "endDate", "2027-03-31", "currency", "INR", "costCentre", "CC-PRJ"), List.of(ErpEnv.m("wbs", "1", "name", "X", "budget", 1_000L)));
        assertEquals("1000", other.companyCode());
        assertEquals(1, Data.lines(reserve(e, m, "PROJECT", other.number()).data()).size());
    }
}
