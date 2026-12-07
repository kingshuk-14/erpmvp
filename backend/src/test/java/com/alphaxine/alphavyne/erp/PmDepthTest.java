package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.config.PmModuleConfig;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Maintenance depth over the real services (in-memory stores): calibration shared by QM and PM (QM-006, PM-005), statutory inspections (PM-008), MTBF/MTTR (PM-010), checklist and sign-off with replay-safe entries (PM-009). */
class PmDepthTest {
    static void eq(double expected, Object actual) { eq(expected, actual, ""); }

    static void eq(double expected, Object actual, String msg) { assertTrue(actual instanceof Number n && Math.abs(n.doubleValue() - expected) < 1e-9, msg + " expected " + expected + " but was " + actual); }

    static BigDecimal d(String s) { return new BigDecimal(s); }

    static ErpEnv env(TestEnv.MutableClock clock) {
        ErpEnv e = clock == null ? ErpEnv.inMemory() : ErpEnv.inMemory(clock);
        e.refs.create("co", CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MNT", true, Map.of("name", "Maintenance", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), e.user);
        return e;
    }

    static Doc equipment(ErpEnv e, String name, Object... kv) {
        Map<String, Object> h = ErpEnv.m("name", name, "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT");
        for (int i = 0; i + 1 < kv.length; i += 2) h.put(String.valueOf(kv[i]), kv[i + 1]);
        return e.create("pm", PmDocTypes.EQUIPMENT, h, null);
    }

    static Doc calibrate(ErpEnv e, Doc inst, String on, String found, String left) {
        Map<String, Object> pt = ErpEnv.m("characteristic", "10.000 mm gauge block", "nominal", d("10"), "tolerance", d("0.010"), "asFound", d(found));
        if (left != null) pt.put("asLeft", d(left));
        return e.create("qm", QmDocTypes.CALREC, ErpEnv.m("equipment", inst.number(), "performedOn", on, "performedBy", "Lab (test)", "referenceStandard", "GB-77 (test)"), List.of(pt));
    }

    // ---- QM-006 / PM-005 -----------------------------------------------------------------------------------------------------------------

    @Test void calibrationIsSharedBetweenQualityAndTheAssetRegister() {
        ErpEnv e = env(null);
        Doc cmm = equipment(e, "Micrometer (test)", "calibrationRequired", true, "calibrationIntervalDays", 30L, "category", "gauge");
        assertThrows(PlatformException.Invalid.class, () -> equipment(e, "Bad instrument", "calibrationRequired", true), "an instrument needs an interval");
        assertEquals("NOT_CALIBRATED", e.instruments.find(cmm.number()).orElseThrow().state());
        Doc lotPlan = e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", e.material("Pin", "EA"), "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "ALL"), List.of(ErpEnv.m("characteristic", "Length", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "mm")));
        String material = Data.str(lotPlan.data(), "material");
        e.act("qm", QmDocTypes.PLAN, lotPlan.number(), "activate", e.user);
        java.util.function.Supplier<Doc> newLot = () -> e.engine.get("qm", QmDocTypes.LOT, e.quality.createLot(material, "1010", "GOODS_RECEIPT", "R-" + System.nanoTime(), 5_000L, "u").orElseThrow(), e.user);
        Doc lot1 = newLot.get();
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("qm", QmDocTypes.LOT, lot1.number(), "record", ErpEnv.m("line", 1L, "value", d("10"), "instrument", cmm.number()), e.user), "never calibrated: refused");

        Doc c1 = calibrate(e, cmm, "2026-11-01", "10.002", null);   // today is 2026-11-19 in the test clock
        assertEquals("IN_TOLERANCE", Data.str(c1.data(), "result"));
        var inst = e.instruments.find(cmm.number()).orElseThrow();
        assertEquals(LocalDate.parse("2026-12-01"), inst.nextDue(), "the interval from the calibration date");
        assertEquals("DUE_SOON", inst.state(), "within the 14-day warning");
        assertEquals(c1.number(), inst.lastRecord());
        e.engine.transition("qm", QmDocTypes.LOT, lot1.number(), "record", ErpEnv.m("line", 1L, "value", d("10"), "instrument", cmm.number()), e.user);

        Doc c2 = calibrate(e, cmm, "2026-11-19", "10.050", "10.001");
        assertEquals("ADJUSTED", Data.str(c2.data(), "result"));
        assertEquals(List.of(lot1.number()), c2.data().get("affectedLots"), "the lot measured with the instrument since the last calibration is affected");
        assertNotNull(Data.str(c2.data(), "ncr"));
        assertTrue(Data.str(e.engine.get("qm", QmDocTypes.LOT, lot1.number(), e.user).data(), "calibrationAlert").contains("out of tolerance as found"));
        assertEquals(1, e.calibration.usage(cmm.number()).size());
        assertEquals("VALID", e.instruments.find(cmm.number()).orElseThrow().state());

        Doc c3 = calibrate(e, cmm, "2026-11-19", "10.050", "10.040");
        assertEquals("FAILED", Data.str(c3.data(), "result"));
        assertEquals("LOCKED_OUT", e.instruments.find(cmm.number()).orElseThrow().state());
        e.p.config().values.put(com.alphaxine.alphavyne.qm.internal.config.QmConfig.Keys.BLOCK_OVERDUE, false);
        Doc lot2 = newLot.get();
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("qm", QmDocTypes.LOT, lot2.number(), "record", ErpEnv.m("line", 1L, "value", d("10"), "instrument", cmm.number()), e.user), "a failed instrument is refused even with the overdue switch off");

        List<String> orders = e.pmFlows.calibrationOrders(LocalDate.parse("2026-11-19"), e.user);
        assertEquals(1, orders.size(), "one calibration order for the locked-out instrument");
        assertEquals("CALIBRATION", Data.str(e.engine.get("pm", PmDocTypes.ORDER, orders.get(0), e.user).data(), "type"));
        assertEquals(0, e.pmFlows.calibrationOrders(LocalDate.parse("2026-11-19"), e.user).size(), "not twice while one is open");
        assertThrows(PlatformException.Invalid.class, () -> calibrate(e, equipment(e, "Plain pump"), "2026-11-19", "10", null), "equipment that is not an instrument cannot be calibrated");
        assertEquals(1, e.calibration.schedule().size());
    }

    // ---- PM-008 -------------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Test void statutoryInspectionsFollowTheConfiguredRequirements() {
        ErpEnv e = env(null);
        e.refs.create("pm", PmDocTypes.INSPECTION_REQUIREMENT, new ReferenceService.Change("PV-TEST", true, Map.of("name", "Pressure vessel periodic inspection (test interval)", "jurisdiction", "XX-1", "equipmentClass", "pressure vessel", "intervalDays", 365L, "warnDays", 30L, "authority", "Test authority", "mandatory", true)), e.user);
        Doc vessel = equipment(e, "Air receiver (test)", "category", "pressure vessel", "jurisdiction", "XX-1");
        Doc other = equipment(e, "Air receiver abroad (test)", "category", "Pressure Vessel", "jurisdiction", "YY-2");
        equipment(e, "Lathe (test)", "category", "lathe", "jurisdiction", "XX-1");
        Map<String, Object> r0 = e.compliance.report(null, null, null);
        assertEquals(1, ((List<?>) r0.get("rows")).size(), "only the vessel in jurisdiction XX-1 has this requirement");
        assertEquals("NEVER_INSPECTED", ((Map<String, Object>) ((List<?>) r0.get("rows")).get(0)).get("state"));
        assertEquals(1L, r0.get("mandatoryNonCompliant"));
        assertThrows(PlatformException.Invalid.class, () -> e.create("pm", PmDocTypes.STATINSPECTION, ErpEnv.m("equipment", other.number(), "requirement", "PV-TEST", "inspectedOn", "2026-11-01", "inspector", "X", "outcome", "PASSED"), null), "requirement does not apply to another jurisdiction");
        assertThrows(PlatformException.Invalid.class, () -> e.create("pm", PmDocTypes.STATINSPECTION, ErpEnv.m("equipment", vessel.number(), "requirement", "PV-TEST", "inspectedOn", "2027-01-01", "inspector", "X", "outcome", "PASSED"), null), "future date");
        Doc old = e.create("pm", PmDocTypes.STATINSPECTION, ErpEnv.m("equipment", vessel.number(), "requirement", "PV-TEST", "inspectedOn", "2025-10-01", "inspector", "Inspector A (test)", "outcome", "PASSED", "certificateNumber", "C-1"), null);
        assertEquals("2026-10-01", Data.str(old.data(), "nextDue"));
        assertEquals("OVERDUE", state(e));
        e.create("pm", PmDocTypes.STATINSPECTION, ErpEnv.m("equipment", vessel.number(), "requirement", "PV-TEST", "inspectedOn", "2025-12-15", "inspector", "Inspector B (test)", "outcome", "PASSED"), null);
        assertEquals("DUE_SOON", state(e), "next due 2026-12-15, 30-day warning, today 2026-11-19");
        e.create("pm", PmDocTypes.STATINSPECTION, ErpEnv.m("equipment", vessel.number(), "requirement", "PV-TEST", "inspectedOn", "2026-11-10", "inspector", "Inspector C (test)", "outcome", "PASSED", "validUntil", "2027-03-01"), null);
        assertEquals("COMPLIANT", state(e));
        e.create("pm", PmDocTypes.STATINSPECTION, ErpEnv.m("equipment", vessel.number(), "requirement", "PV-TEST", "inspectedOn", "2026-11-18", "inspector", "Inspector D (test)", "outcome", "FAILED"), null);
        assertEquals("FAILED", state(e));
        assertEquals(1, ((List<?>) e.compliance.report(null, "XX-1", "FAILED").get("rows")).size());
        assertEquals(0, ((List<?>) e.compliance.report(null, "YY-2", null).get("rows")).size());
    }

    @SuppressWarnings("unchecked")
    private static String state(ErpEnv e) { return (String) ((Map<String, Object>) ((List<?>) e.compliance.report(null, null, null).get("rows")).get(0)).get("state"); }

    // ---- PM-010 -------------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Test void mtbfMttrAndAvailabilityComeFromBreakdowns() {
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T08:00:00Z"));
        ErpEnv e = env(clock);
        Doc pump = equipment(e, "Cooling pump (test)", "category", "pump", "twinId", "TWIN-1");
        equipment(e, "Idle press (test)", "category", "press");
        Runnable breakdown = () -> {
            Doc n = e.create("pm", PmDocTypes.NOTIFICATION, ErpEnv.m("equipment", pump.number(), "type", "BREAKDOWN", "description", "Seized (test)", "priority", "HIGH"), null);
            Doc o = e.pmFlows.orderFromNotification(n.number(), null, e.user);
            e.act("pm", PmDocTypes.ORDER, o.number(), "release", e.user);
            e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", Map.of("minutes", d("90")), e.user);
            clock.advance(Duration.ofHours(6));
            e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", Map.of("findings", "Bearing replaced (test)"), e.user);
        };
        breakdown.run();                                   // 08:00 to 14:00
        LocalDate day = LocalDate.parse("2026-11-19");
        Map<String, Object> r1 = e.reliability.report(day, day, null);
        Map<String, Object> row = ((List<Map<String, Object>>) r1.get("rows")).stream().filter(x -> pump.number().equals(x.get("equipment"))).findFirst().orElseThrow();
        assertEquals(1L, row.get("failures"));
        eq(6.0, row.get("repairHours"));
        eq(10.0, row.get("mtbfHours"), "observed 08:00 to midnight = 16 h, minus 6 h of repair");
        eq(6.0, row.get("mttrHours"));
        eq(62.5, row.get("availabilityPercent"));
        clock.advance(Duration.ofHours(1));
        breakdown.run();                                   // 15:00 to 21:00
        Map<String, Object> r2 = e.reliability.report(day, day, "pump");
        Map<String, Object> row2 = ((List<Map<String, Object>>) r2.get("rows")).get(0);
        assertEquals(2L, row2.get("failures"));
        eq(12.0, row2.get("repairHours"));
        eq(2.0, row2.get("mtbfHours"));
        assertEquals(false, row2.get("predictiveCandidate"), "two failures are below the default threshold of three");
        e.p.config().values.put(PmModuleConfig.Keys.CANDIDATE_FAILURES, 2L);
        assertEquals(true, ((List<Map<String, Object>>) e.reliability.report(day, day, "pump").get("rows")).get(0).get("predictiveCandidate"));
        assertEquals(1, ((List<?>) r2.get("rows")).size(), "category filter");
        e.p.config().values.put(PmModuleConfig.Keys.MTTR_BASIS, "LABOUR");
        Map<String, Object> row3 = ((List<Map<String, Object>>) e.reliability.report(day, day, "pump").get("rows")).get(0);
        eq(1.5, row3.get("mttrHours"), "90 minutes of labour per repair");
        assertEquals("TWIN-1", row3.get("twinId"));
    }

    // ---- PM-009 -------------------------------------------------------------------------------------------------------------------------

    @Test void checklistSignOffAndReplayedEntriesApplyOnce() {
        ErpEnv e = env(null);
        Doc pump = equipment(e, "Pump (test)");
        Doc o = e.create("pm", PmDocTypes.ORDER, ErpEnv.m("equipment", pump.number(), "companyCode", "1000", "plant", "1010", "type", "PREVENTIVE", "description", "Service (test)", "plannedDate", "2026-11-20", "checklist", "Isolate power\nReplace bearing\nTest run"), List.of());
        assertEquals(3, Data.lines(Data.mapOf("lines", o.data().get("checklistItems"))).size());
        e.act("pm", PmDocTypes.ORDER, o.number(), "release", e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", Map.of("findings", "x"), e.user), "open checklist steps block completion");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "tick", ErpEnv.m("item", 9L, "done", "YES"), e.user), "no such step");
        for (long i = 1; i <= 3; i++) e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "tick", ErpEnv.m("item", i, "done", "YES", "clientRef", "t" + i), e.user);
        e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", ErpEnv.m("minutes", d("30"), "clientRef", "lab-1"), e.user);
        Doc again = e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", ErpEnv.m("minutes", d("30"), "clientRef", "lab-1"), e.user);   // the phone replays the same entry
        assertEquals(30_000L, Data.lng(again.data(), "labourMinutesMilli"), "applied once");
        Doc more = e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "confirm_labour", ErpEnv.m("minutes", d("15"), "clientRef", "lab-2"), e.user);
        assertEquals(45_000L, Data.lng(more.data(), "labourMinutesMilli"));
        e.p.config().values.put(PmModuleConfig.Keys.REQUIRE_SIGNOFF, true);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", Map.of("findings", "x"), e.user), "sign-off required");
        Doc signed = e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "sign_off", Map.of("name", "A. Technician"), e.user);
        assertEquals("A. Technician", ((Map<?, ?>) signed.data().get("signOff")).get("name"));
        assertEquals("COMPLETED", e.engine.transition("pm", PmDocTypes.ORDER, o.number(), "complete", Map.of("findings", "Done (test)", "clientRef", "c-1"), e.user).status());
    }
}
