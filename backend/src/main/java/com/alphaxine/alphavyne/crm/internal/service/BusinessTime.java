package com.alphaxine.alphavyne.crm.internal.service;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.Set;

/** Working-time arithmetic for SLA clocks (CRM-032): days worked, daily window, time zone and holidays all come from a calendar the administrator maintains; nothing is built in. */
public final class BusinessTime {
    private final Set<DayOfWeek> days;
    private final LocalTime start, end;
    private final ZoneId zone;
    private final Set<LocalDate> holidays;

    public BusinessTime(Set<DayOfWeek> days, LocalTime start, LocalTime end, ZoneId zone, Set<LocalDate> holidays) {
        if (days.isEmpty() || !end.isAfter(start)) throw new IllegalArgumentException("A business calendar needs working days and an end time after the start time.");
        this.days = days; this.start = start; this.end = end; this.zone = zone; this.holidays = holidays;
    }

    /** Parses the calendar's stored text fields; throws IllegalArgumentException with a readable message for bad input. */
    public static BusinessTime parse(String workdays, String startTime, String endTime, String zone, String holidays) {
        Set<DayOfWeek> d = new HashSet<>();
        try {
            for (String s : workdays.split("[,\\s]+")) if (!s.isBlank()) d.add(DayOfWeek.valueOf(switch (s.trim().toUpperCase()) { case "MON" -> "MONDAY"; case "TUE" -> "TUESDAY"; case "WED" -> "WEDNESDAY"; case "THU" -> "THURSDAY"; case "FRI" -> "FRIDAY"; case "SAT" -> "SATURDAY"; case "SUN" -> "SUNDAY"; default -> s.trim().toUpperCase(); }));
            Set<LocalDate> h = new HashSet<>();
            if (holidays != null) for (String s : holidays.split("[,\\s]+")) if (!s.isBlank()) h.add(LocalDate.parse(s.trim()));
            return new BusinessTime(d, LocalTime.parse(startTime.trim()), LocalTime.parse(endTime.trim()), ZoneId.of(zone.trim()), h);
        } catch (RuntimeException e) { throw new IllegalArgumentException("The business calendar is not valid: " + e.getMessage()); }
    }

    private boolean works(LocalDate d) { return days.contains(d.getDayOfWeek()) && !holidays.contains(d); }

    /** The instant {@code minutes} of working time after {@code from}. */
    public Instant add(Instant from, long minutes) {
        ZonedDateTime t = from.atZone(zone);
        long left = minutes;
        for (int guard = 0; guard < 4000; guard++) {
            LocalDate day = t.toLocalDate();
            if (works(day)) {
                ZonedDateTime open = day.atTime(start).atZone(zone), close = day.atTime(end).atZone(zone);
                if (t.isBefore(open)) t = open;
                if (t.isBefore(close)) {
                    long room = Duration.between(t, close).toMinutes();
                    if (left <= room) return t.plusMinutes(left).toInstant();
                    left -= room;
                }
            }
            t = day.plusDays(1).atStartOfDay(zone);
        }
        throw new IllegalStateException("No working time within about eleven years; check the calendar.");
    }

    /** Working minutes between two instants (0 if {@code to} is not after {@code from}). */
    public long between(Instant from, Instant to) {
        if (!to.isAfter(from)) return 0;
        long total = 0;
        ZonedDateTime a = from.atZone(zone), b = to.atZone(zone);
        for (LocalDate day = a.toLocalDate(); !day.isAfter(b.toLocalDate()); day = day.plusDays(1)) {
            if (!works(day)) continue;
            ZonedDateTime open = day.atTime(start).atZone(zone), close = day.atTime(end).atZone(zone);
            ZonedDateTime s = a.isAfter(open) ? a : open, e = b.isBefore(close) ? b : close;
            if (e.isAfter(s)) total += Duration.between(s, e).toMinutes();
        }
        return total;
    }
}
