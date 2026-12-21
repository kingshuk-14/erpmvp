package com.alphaxine.alphavyne.platform.calendar.internal;

import com.alphaxine.alphavyne.platform.calendar.api.CalendarPermissions;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Reading the shared calendars; they are maintained as reference data (Admin Console > Module configuration > ops, or the importers). */
@RestController
@RequestMapping("/api/ops/calendars")
public class CalendarController {
    private final SharedCalendarService calendars;

    public CalendarController(SharedCalendarService calendars) { this.calendars = calendars; }

    @GetMapping("/fiscal/{variant}/period")
    @RequirePermission(CalendarPermissions.USE)
    public Map<String, Object> fiscalPeriod(@PathVariable("variant") String variant, @RequestParam("date") String date) { return calendars.fiscalPeriod(variant, LocalDate.parse(date)); }

    @GetMapping("/{code}/holidays")
    @RequirePermission(CalendarPermissions.USE)
    public List<Map<String, Object>> holidays(@PathVariable("code") String code, @RequestParam("year") int year) { return calendars.holidays(code, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)); }

    @GetMapping("/{code}/working-days")
    @RequirePermission(CalendarPermissions.USE)
    public Map<String, Object> workingDays(@PathVariable("code") String code, @RequestParam("from") String from, @RequestParam("to") String to) {
        return Map.of("calendar", code, "from", from, "to", to, "workingDays", calendars.workingDays(code, LocalDate.parse(from), LocalDate.parse(to)));
    }

    @GetMapping("/{code}/ics")
    @RequirePermission(CalendarPermissions.USE)
    public Map<String, Object> ics(@PathVariable("code") String code, @RequestParam("year") int year) { return calendars.ics(code, year); }
}
