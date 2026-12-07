package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.pm.api.DigitalTwinProvider;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 4 acceptance pass for PM: spares requirement and reorder trigger through MM, digital-twin linkage, maintenance cost roll-up against Controlling. */
class PmCloseTest {
    @Test void sparesRequirementOfOrdersAndDuePlansBecomesOneDraftRequisitionAndIsNotRequestedTwice() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();                       // 10 bearings in stock
        f.e.create("pm", PmDocTypes.PLAN, ErpEnv.m("equipment", f.pump.number(), "description", "Overhaul (test)", "kind", "CALENDAR", "intervalDays", 30L, "lastDoneDate", "2026-10-01", "storageLocation", "0001"), List.of(ErpEnv.m("material", f.spare, "qty", 9L, "uom", "EA")));
        f.order(f.pump, "CORRECTIVE", f.spare, 5L);
        Map<String, Object> fc = f.e.spares.forecast("1010", null, f.e.user);
        Map<String, Object> row = ((List<Map<String, Object>>) fc.get("rows")).get(0);
        assertEquals(f.spare, row.get("material"));
        assertEquals(5_000L, Data.lng(row, "openOrdersMilli"));
        assertEquals(9_000L, Data.lng(row, "plansMilli"));
        assertEquals(10_000L, Data.lng(row, "availableMilli"));
        assertEquals(4_000L, Data.lng(row, "shortfallMilli"), "14 needed, 10 promised");
        Doc pr = f.e.spares.requisition("1010", "1000", null, f.e.user);
        assertEquals("DRAFT", pr.status());
        assertEquals(4_000L, com.alphaxine.alphavyne.platform.common.records.Qty.milli(Data.lines(pr.data()).get(0).get("qty")));
        assertEquals(0L, Data.lng(((List<Map<String, Object>>) f.e.spares.forecast("1010", null, f.e.user).get("rows")).get(0), "toRequestMilli"), "the draft requisition already holds the shortfall");
        assertThrows(PlatformException.Invalid.class, () -> f.e.spares.requisition("1010", "1000", null, f.e.user));
        assertTrue(((List<?>) f.e.spares.forecast("1010", 0, f.e.user).get("rows")).size() >= 1);
        assertTrue(((List<?>) f.e.spares.forecast("2020", null, f.e.user).get("rows")).isEmpty(), "other plants are not mixed in");
    }

    @Test void digitalTwinIdentifierIsValidatedUniqueAndResolvedThroughTheProvider() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        Doc a = f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Twinned pump (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "twinId", "dtmi:demo:pump;1"), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Other (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "twinId", "bad id with spaces"), null));
        Doc a2 = f.e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Twinned pump (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "twinId", "TWIN-2"), null);
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.update("pm", PmDocTypes.EQUIPMENT, a2.number(), ErpEnv.m("name", "Twinned pump (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "twinId", "dtmi:demo:pump;1"), List.of(), a2.version(), f.e.user), "one twin, one equipment");
        assertThrows(PlatformException.Invalid.class, () -> f.e.twins.state(f.pump.number()), "no twin on this equipment");
        assertEquals("NO_DATA", f.e.twins.state(a.number()).status());
        Map<String, Object> scope0 = f.e.twins.scope();
        assertEquals("Define a sensor profile", ((List<Map<String, Object>>) scope0.get("rows")).stream().filter(r -> a.number().equals(r.get("equipment"))).findFirst().orElseThrow().get("nextStep"));
        f.e.create("pm", PmDocTypes.SENSORPROFILE, ErpEnv.m("equipment", a.number(), "measure", "VIBRATION", "unit", "mm/s", "warnAbove", 4L, "alarmAbove", 7L), null);
        f.e.predictive.ingest(List.of(new com.alphaxine.alphavyne.pm.internal.service.PredictiveService.Reading(a.number(), "VIBRATION", "4.2", Instant.now(f.e.p.clock()).minusSeconds(600).toString(), "test")), "gateway");
        DigitalTwinProvider.TwinState st = f.e.twins.state(a.number());
        assertEquals("ONLINE", st.status());
        assertTrue(Math.abs(st.values().get("VIBRATION") - 4.2) < 1e-9);
        assertEquals("dtmi:demo:pump;1", st.twinId());
        Map<String, Object> scope = f.e.twins.scope();
        Map<String, Object> row = ((List<Map<String, Object>>) scope.get("rows")).stream().filter(r -> a.number().equals(r.get("equipment"))).findFirst().orElseThrow();
        assertEquals("Ready for predictive monitoring", row.get("nextStep"));
        assertEquals(1L, Data.lng(scope, "readyForPredictive"));
        assertEquals(2L, Data.lng(scope, "twinLinked"), "the two twinned pumps");
        f.e.p.config().values.put("pm.twin.provider", "AZURE");
        assertThrows(PlatformException.Invalid.class, () -> f.e.twins.state(a.number()), "an adapter that is not installed is refused, not guessed");
    }

    @Test void maintenanceCostReportTiesToControllingOnTheEquipmentCostCentre() {
        PmScenarioTest.Fix f = new PmScenarioTest.Fix();
        Doc o = f.order(f.pump, "CORRECTIVE", f.spare, 2L);
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "release", f.e.user);
        f.e.act("pm", PmDocTypes.ORDER, o.number(), "issue_parts", f.e.user);
        f.e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", ErpEnv.m("minutes", 30L, "technician", "T (demo)"), f.e.user);
        Map<String, Object> report = f.e.maintenance.costs("1000");
        long co = ((Number) f.e.costing.actuals("1000", null, null, "CC-MNT").get("total")).longValue();
        assertEquals(co, Data.lng(report, "total"), "the PM cost report and Controlling agree");
        assertEquals(co, Data.lng(((List<Map<String, Object>>) report.get("byCostCentre")).get(0), "total"));
        assertEquals(5_000L + 30_000L, co, "2 bearings at 25.00 and 30 minutes at 600.00 per hour");
    }
}
