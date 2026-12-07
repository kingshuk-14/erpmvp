package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.pm.api.PmDocTypes;
import com.alphaxine.alphavyne.pm.internal.service.PredictiveService.Reading;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Predictive maintenance (PM-003): sensor ingestion, threshold and trend rules, the stub model, and the maintenance notifications they raise. Clock fixed at 2026-11-19. */
class PmPredictiveTest {
    static Doc pump(ErpEnv e) { return e.create("pm", PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Pump P-1 (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT"), null); }

    static Doc profile(ErpEnv e, Doc eq, Object... kv) {
        Map<String, Object> h = ErpEnv.m("equipment", eq.number(), "measure", "VIBRATION", "unit", "mm/s", "warnAbove", 4L, "alarmAbove", 7L, "trendWindow", 4L, "trendSlopePerDay", new java.math.BigDecimal("0.5"));
        for (int i = 0; i + 1 < kv.length; i += 2) h.put(String.valueOf(kv[i]), kv[i + 1]);
        return e.create("pm", PmDocTypes.SENSORPROFILE, h, null);
    }

    static Reading r(String eq, String v, String at) { return new Reading(eq, "VIBRATION", v, at, "gateway-test"); }

    static List<Doc> predictiveNotifications(ErpEnv e) {
        List<Doc> out = new ArrayList<>();
        for (Doc n : e.engine.list("pm", PmDocTypes.NOTIFICATION, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(PmDocTypes.NOTIFICATION), e.user)) if ("PREDICTIVE".equals(Data.str(n.data(), "source"))) out.add(n);
        return out;
    }

    static Doc level(ErpEnv e, String lvl) { return predictiveNotifications(e).stream().filter(n -> Data.str(n.data(), "alertKey").endsWith("|" + lvl)).findFirst().orElseThrow(() -> new AssertionError("no " + lvl + " alert")); }

    @Test void readingsAreValidatedAndIngestionIsIdempotent() {
        ErpEnv e = ErpEnv.inMemory();
        Doc eq = pump(e);
        assertThrows(PlatformException.Invalid.class, () -> profile(e, eq, "warnAbove", 8L), "warn must be below alarm");
        assertThrows(PlatformException.Invalid.class, () -> profile(e, eq, "trendWindow", 2L), "trend needs 3 readings");
        profile(e, eq);
        assertThrows(PlatformException.Invalid.class, () -> profile(e, eq), "one active profile per equipment and measure");
        assertThrows(PlatformException.Invalid.class, () -> e.create("pm", PmDocTypes.SENSORREADING, ErpEnv.m("equipment", eq.number(), "measure", "VIBRATION", "value", 1L, "readingAt", "2026-11-19T00:00:00Z"), null), "readings only through ingestion");
        Map<String, Object> res = e.predictive.ingest(List.of(r(eq.number(), "1.2", "2026-11-18T10:00:00Z"), r(eq.number(), "abc", "2026-11-18T11:00:00Z"), r("EQ-NOPE", "1", "2026-11-18T11:00:00Z"),
                r(eq.number(), "1.3", "2026-11-18T12:00:00Z"), r(eq.number(), "1.3", "2026-11-18T12:00:00Z"), r(eq.number(), "1", "2026-12-30T12:00:00Z"), new Reading(eq.number(), "TEMPERATURE", "50", "2026-11-18T12:00:00Z", null)), "integration");
        assertEquals(2L, ((Number) res.get("accepted")).longValue());
        assertEquals(1L, ((Number) res.get("duplicates")).longValue());
        assertEquals(4, ((List<?>) res.get("rejected")).size(), "bad number, unknown equipment, future, no profile for the measure");
        assertEquals(0, predictiveNotifications(e).size(), "normal readings raise nothing");
        Map<String, Object> again = e.predictive.ingest(List.of(r(eq.number(), "1.2", "2026-11-18T10:00:00Z")), "integration");
        assertEquals(0L, ((Number) again.get("accepted")).longValue(), "replaying the same reading adds nothing");
    }

    @Test void warnAlarmAndTrendRaiseOneNotificationEachAndEscalateWithoutRepeating() {
        ErpEnv e = ErpEnv.inMemory();
        Doc eq = pump(e);
        profile(e, eq);
        // a steady rise inside the normal band: the trend rule fires (about 0.8 mm/s per day over the window) before any level is crossed
        e.predictive.ingest(List.of(r(eq.number(), "1.0", "2026-11-14T00:00:00Z"), r(eq.number(), "1.8", "2026-11-15T00:00:00Z"), r(eq.number(), "2.6", "2026-11-16T00:00:00Z"), r(eq.number(), "3.4", "2026-11-17T00:00:00Z")), "integration");
        List<Doc> ns = predictiveNotifications(e);
        assertEquals(1, ns.size());
        assertTrue(Data.str(ns.get(0).data(), "alertKey").endsWith("|TREND"), Data.str(ns.get(0).data(), "alertKey"));
        assertEquals("REQUEST", Data.str(ns.get(0).data(), "type"), "never a BREAKDOWN, so MTBF is not distorted");
        assertEquals("NORMAL", Data.str(ns.get(0).data(), "priority"));
        assertEquals("OPEN", ns.get(0).status());
        assertTrue(Data.str(ns.get(0).data(), "evidence").contains("days to the alarm level"));
        // the same state again: no second notification
        e.predictive.ingest(List.of(r(eq.number(), "3.7", "2026-11-17T06:00:00Z")), "integration");
        assertEquals(1, predictiveNotifications(e).size());
        // crossing warn escalates
        e.predictive.ingest(List.of(r(eq.number(), "4.4", "2026-11-18T00:00:00Z")), "integration");
        assertEquals(2, predictiveNotifications(e).size());
        assertEquals("HIGH", Data.str(level(e, "WARN").data(), "priority"));
        e.predictive.ingest(List.of(r(eq.number(), "4.6", "2026-11-18T06:00:00Z")), "integration");
        assertEquals(2, predictiveNotifications(e).size(), "an equal open alert is not raised again");
        // alarm
        e.predictive.ingest(List.of(r(eq.number(), "7.2", "2026-11-19T00:00:00Z")), "integration");
        List<Doc> all = predictiveNotifications(e);
        assertEquals(3, all.size());
        assertEquals("URGENT", Data.str(level(e, "ALARM").data(), "priority"));
        // once the alarm notification is closed, a new alarm reading raises again
        for (Doc n : all) e.engine.transition("pm", PmDocTypes.NOTIFICATION, n.number(), "close", Map.of("rootCause", "Bearing wear"), e.user);
        e.predictive.ingest(List.of(r(eq.number(), "7.5", "2026-11-19T01:00:00Z")), "integration");
        assertEquals(4, predictiveNotifications(e).size());
        // a failed-state report: reliability counts only BREAKDOWN notifications
        assertEquals(0, e.reliability.report(null, null, null).get("rows") instanceof List<?> l ? l.stream().filter(x -> ((Map<?, ?>) x).get("failures") instanceof Number n && n.intValue() > 0).count() : -1);
    }

    @Test void statusShowsTrendDaysToAlarmAndTheModelScoreAndProviderChoiceIsConfig() {
        ErpEnv e = ErpEnv.inMemory();
        Doc eq = pump(e);
        profile(e, eq);
        e.predictive.ingest(List.of(r(eq.number(), "2.0", "2026-11-15T00:00:00Z"), r(eq.number(), "2.5", "2026-11-16T00:00:00Z"), r(eq.number(), "3.0", "2026-11-17T00:00:00Z"), r(eq.number(), "3.5", "2026-11-18T00:00:00Z")), "integration");
        @SuppressWarnings("unchecked") Map<String, Object> row = ((List<Map<String, Object>>) e.predictive.status(null).get("rows")).get(0);
        assertEquals("TREND", row.get("state"));
        PmDepthTest.eq(0.5, row.get("slopePerDay"));
        PmDepthTest.eq(7.0, row.get("daysToAlarm"), "(7 - 3.5) / 0.5");
        assertEquals(4L, ((Number) row.get("readings")).longValue());
        assertNotNull(row.get("rationale"));
        long p = ((Number) row.get("probabilityBp")).longValue();
        assertTrue(p > 0 && p < 7000, "the stub model scores this rising but far-from-alarm series below the alert threshold: " + p);
        // lower the alert threshold: the model alone now raises an alert for a series that crosses no level and no trend rule
        Doc eq2 = pump(e);
        profile(e, eq2, "trendSlopePerDay", null);
        e.p.config().values.put("pm.predictive.probability_alert_bp", 1000L);
        e.predictive.ingest(List.of(r(eq2.number(), "3.0", "2026-11-15T00:00:00Z"), r(eq2.number(), "3.2", "2026-11-16T00:00:00Z"), r(eq2.number(), "3.5", "2026-11-17T00:00:00Z"), r(eq2.number(), "3.8", "2026-11-18T00:00:00Z")), "integration");
        List<Doc> ns = predictiveNotifications(e).stream().filter(n -> eq2.number().equals(Data.str(n.data(), "equipment"))).toList();
        assertEquals(1, ns.size());
        assertTrue(Data.str(ns.get(0).data(), "alertKey").endsWith("|PREDICTED"));
        e.p.config().values.put("pm.predictive.provider", "NO-SUCH");
        assertThrows(PlatformException.Invalid.class, () -> e.predictive.status(null), "an unknown provider is refused, never replaced silently");
        e.p.config().values.put("pm.predictive.use_model", false);
        e.p.config().values.put("pm.predictive.provider", "STUB");
        assertEquals(0L, ((Number) ((Map<?, ?>) ((List<?>) e.predictive.status(eq.number()).get("rows")).get(0)).get("probabilityBp")).longValue(), "model scoring switched off");
    }
}
