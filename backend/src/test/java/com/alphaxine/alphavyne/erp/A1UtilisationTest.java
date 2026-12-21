package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.co.api.CoDocTypes;
import com.alphaxine.alphavyne.hcm.api.LabourHoursApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.ps.api.PsA1;
import com.alphaxine.alphavyne.ps.internal.service.UtilisationService;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** CO-048 utilisation, bench and billable analysis over in-memory stores and a stand-in for the HCM hand-off. */
class A1UtilisationTest {
    static Map<String, Object> m(Object... kv) { return ErpEnv.m(kv); }

    static LabourHoursApi.Entry h(String emp, String date, String activity, long hours, String grade) { return new LabourHoursApi.Entry(emp, LocalDate.parse(date), activity, hours * 1000, "TS-" + emp + date, grade); }

    @Test void hoursAreClassifiedByRuleCapacityIsOptionalAndUnratedHoursAreNeverCostedAtZero() {
        A1Env e = A1Env.inMemory();
        e.refs.create("ps", PsA1.UTIL_CATEGORY, new Change("R-CLIENT", true, m("name", "Client projects", "utilClass", "BILLABLE", "activityPrefix", "PJ-")), e.user);
        e.refs.create("ps", PsA1.UTIL_CATEGORY, new Change("R-BENCH", true, m("name", "Bench", "utilClass", "BENCH", "activityPrefix", "INT-BENCH")), e.user);
        e.refs.create("ps", PsA1.UTIL_CATEGORY, new Change("R-INT", true, m("name", "Internal", "utilClass", "NON_BILLABLE", "activityPrefix", "INT-")), e.user);
        e.refs.create("co", CoDocTypes.COST_RATE, new Change("G3", true, m("grade", "G3", "costPerHour", 50_000L, "currency", "INR", "validFrom", "2026-01-01")), e.user);
        assertThrows(PlatformException.class, () -> e.refs.create("ps", PsA1.UTIL_CATEGORY, new Change("R-BAD", true, m("name", "x", "utilClass", "IDLE", "activityPrefix", "X")), e.user));
        List<LabourHoursApi.Entry> entries = List.of(h("E1", "2026-11-02", "PJ-1/1.1", 6, "G3"), h("E1", "2026-11-03", "INT-TRAIN", 2, "G3"), h("E1", "2026-11-04", "INT-BENCH", 8, "G3"),
                h("E2", "2026-11-02", "PJ-2", 8, null), h("E2", "2026-11-03", "MISC", 4, "G9"));
        UtilisationService u = new UtilisationService(e.p.records(), (prefix, from, to) -> entries, e.costRates, e.p.config());
        Map<String, Object> r = u.analyse(null, LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-06"));
        @SuppressWarnings("unchecked") List<Map<String, Object>> people = (List<Map<String, Object>>) r.get("people");
        Map<String, Object> e1 = people.get(0), e2 = people.get(1);
        assertEquals(6_000L, Data.lng(e1, "billableHoursMilli")); assertEquals(2_000L, Data.lng(e1, "nonBillableHoursMilli")); assertEquals(8_000L, Data.lng(e1, "benchHoursMilli"));
        assertEquals(false, r.get("capacityConfigured")); assertNull(e1.get("utilisationBp"));
        assertEquals(8_000L, Data.lng(e2, "billableHoursMilli")); assertEquals(4_000L, Data.lng(e2, "unclassifiedHoursMilli"), "no rule matches MISC");
        assertEquals(12_000L, Data.lng(e2, "unratedHoursMilli"), "no grade and an unknown grade are unrated, not free");
        @SuppressWarnings("unchecked") Map<String, Object> bc = (Map<String, Object>) e1.get("benchCostByCurrency");
        assertEquals(400_000L, Data.lng(bc, "INR"));   // 8 h bench at 500.00 per hour
        // capacity configured: 5 working days of 8 hours in the range
        e.p.config().values.put(PsA1.CFG_HOURS_PER_DAY, 8L);
        Map<String, Object> r2 = u.analyse(null, LocalDate.parse("2026-11-02"), LocalDate.parse("2026-11-06"));
        @SuppressWarnings("unchecked") Map<String, Object> p1 = ((List<Map<String, Object>>) r2.get("people")).get(0);
        assertEquals(40_000L, Data.lng(p1, "capacityHoursMilli")); assertEquals(1_500L, Data.lng(p1, "utilisationBp")); assertEquals(24_000L, Data.lng(p1, "unloggedHoursMilli"));
        @SuppressWarnings("unchecked") Map<String, Object> bc2 = (Map<String, Object>) p1.get("benchCostByCurrency");
        assertEquals(400_000L + 1_200_000L, Data.lng(bc2, "INR"), "bench hours plus 24 unlogged hours");
        assertEquals(1, ((List<?>) r2.get("byGrade")).stream().filter(x -> "G3".equals(((Map<?, ?>) x).get("grade"))).count());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> u.analyse(null, LocalDate.parse("2026-11-06"), LocalDate.parse("2026-11-01"))).getMessage().contains("not before"));
    }
}
