package com.alphaxine.alphavyne.gapw1;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.erp.ErpEnv;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.calendar.Ics;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.calendar.internal.SharedCalendarService;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** PLATFORM-033/094 (mechanism)/119: shared calendars, working days and the ICS file. Demo dates only. */
public class W1CalendarTest {
    @Test void calendarWorkingDaysAndIcs() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var st = e.p.records().of("calendar");
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        st.insert(new Doc(0, "ref.CALENDAR", "TEST1", null, "ACTIVE", null, null, null, 0, new java.util.LinkedHashMap<>(Map.of("name", "Test calendar (demo)", "weekend", "FRI,SAT")), "t", at, "t", at, 0));
        st.insert(new Doc(0, "ref.CALENDAR", "TEST2", null, "ACTIVE", null, null, null, 0, new java.util.LinkedHashMap<>(Map.of("name", "Default weekend (demo)")), "t", at, "t", at, 0));
        for (String[] h : new String[][] {{"H1", "2026-12-24", "Demo day, one", "false"}, {"H2", "2026-12-28", "Demo optional", "true"}})
            st.insert(new Doc(0, "ref.CAL_DAY", h[0], null, "ACTIVE", null, null, null, 0, new java.util.LinkedHashMap<>(Map.of("calendar", "TEST1", "date", h[1], "name", h[2], "optional", Boolean.parseBoolean(h[3]))), "t", at, "t", at, 0));
        var svc = new SharedCalendarService(e.p.records(), e.p.clock());
        assertEquals(2, svc.holidays("TEST1", LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)).size());
        // 2026-12-24 is a Thursday; FRI and SAT are the days off here
        assertFalse(svc.isWorkingDay("TEST1", LocalDate.of(2026, 12, 24)), "holiday");
        assertFalse(svc.isWorkingDay("TEST1", LocalDate.of(2026, 12, 25)), "Friday is a weekly day off in this calendar");
        assertTrue(svc.isWorkingDay("TEST1", LocalDate.of(2026, 12, 28)), "an optional holiday stays a working day");
        assertTrue(svc.isWorkingDay("TEST2", LocalDate.of(2026, 12, 25)), "the default weekend is SAT,SUN");
        // 21 to 27 December 2026: Mon..Sun; TEST1 off: Thu 24 (holiday), Fri 25, Sat 26 -> 4 working days
        assertEquals(4, svc.workingDays("TEST1", LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27)));
        assertEquals(5, svc.workingDays("TEST2", LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27)));
        assertThrows(PlatformException.NotFound.class, () -> svc.holidays("NOPE", LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31)));
        Map<String, Object> ics = svc.ics("TEST1", 2026);
        String body = (String) ics.get("content");
        assertEquals("text/calendar", ics.get("mediaType"));
        assertTrue(body.startsWith("BEGIN:VCALENDAR\r\n") && body.endsWith("END:VCALENDAR\r\n"));
        assertTrue(body.contains("DTSTART;VALUE=DATE:20261224") && body.contains("DTEND;VALUE=DATE:20261225"));
        assertTrue(body.contains("SUMMARY:Demo day\\, one"), "commas are escaped");
    }

    @Test void fiscalVariantsGiveYearAndPeriodWithoutAnyBuiltInContent() {
        var e = ErpEnv.inMemory(new TestEnv.MutableClock(Instant.parse("2026-12-09T05:00:00Z")));
        var st = e.p.records().of("calendar");
        Instant at = Instant.parse("2026-12-01T00:00:00Z");
        for (String[] v : new String[][] {{"APR", "4", "12", "END"}, {"APRS", "4", "12", "START"}, {"CAL", "1", "4", "START"}, {"BAD", "4", "5", "END"}})
            st.insert(new Doc(0, "ref.FISCAL_VARIANT", v[0], null, "ACTIVE", null, null, null, 0, new java.util.LinkedHashMap<>(Map.of("name", v[0] + " (demo)", "startMonth", Long.parseLong(v[1]), "periods", Long.parseLong(v[2]), "yearLabel", v[3])), "t", at, "t", at, 0));
        var svc = new SharedCalendarService(e.p.records(), e.p.clock());
        assertThrows(PlatformException.NotFound.class, () -> svc.fiscalPeriod("NONE", LocalDate.of(2026, 5, 1)));
        var a = svc.fiscalPeriod("APR", LocalDate.of(2026, 5, 20));
        assertEquals(2027, a.get("fiscalYear"), "April start, named by the year it ends in");
        assertEquals(2, a.get("period"));
        assertEquals("2026-05-01", a.get("from"));
        assertEquals("2026-05-31", a.get("to"));
        assertEquals(2025, svc.fiscalPeriod("APRS", LocalDate.of(2026, 2, 3)).get("fiscalYear"), "February 2026 belongs to the year that started in April 2025");
        assertEquals(12, svc.fiscalPeriod("APR", LocalDate.of(2027, 3, 31)).get("period"));
        var q = svc.fiscalPeriod("CAL", LocalDate.of(2026, 11, 15));
        assertEquals(4, q.get("period"));
        assertEquals("2026-10-01", q.get("from"));
        assertThrows(PlatformException.Invalid.class, () -> svc.fiscalPeriod("BAD", LocalDate.of(2026, 5, 1)));
        // Finance lookup: fails closed with no variant chosen, and with a variant that does not exist
        e.p.config().values.put(com.alphaxine.alphavyne.fi.internal.service.FiscalPeriodLookup.VARIANT, "");
        var lookup = new com.alphaxine.alphavyne.fi.internal.service.FiscalPeriodLookup(e.p.config(), svc);
        assertThrows(PlatformException.Conflict.class, () -> lookup.of(LocalDate.of(2026, 5, 1)));
        e.p.config().values.put(com.alphaxine.alphavyne.fi.internal.service.FiscalPeriodLookup.VARIANT, "NONE");
        assertThrows(PlatformException.NotFound.class, () -> lookup.of(LocalDate.of(2026, 5, 1)));
        e.p.config().values.put(com.alphaxine.alphavyne.fi.internal.service.FiscalPeriodLookup.VARIANT, "APR");
        assertEquals(2027, lookup.of(LocalDate.of(2026, 5, 1)).get("fiscalYear"));
    }

    @Test void icsFoldsLongLinesAndEscapes() {
        String body = Ics.calendar("T", "n;m", List.of(new Ics.AllDay("u@x", LocalDate.of(2026, 1, 1), "x".repeat(200), "a\nb")), Instant.parse("2026-01-01T00:00:00Z"));
        for (String line : body.split("\r\n")) assertTrue(line.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= 75, line);
        assertTrue(body.contains("X-WR-CALNAME:n\\;m") && body.contains("DESCRIPTION:a\\nb"));
    }
}
