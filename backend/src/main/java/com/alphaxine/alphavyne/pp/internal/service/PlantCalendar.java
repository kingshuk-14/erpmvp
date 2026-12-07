package com.alphaxine.alphavyne.pp.internal.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/** The working calendar of one plant: Monday to Friday (Saturday optional by configuration) minus the plant's holidays. Pure logic, no stores. */
public final class PlantCalendar {
    public static final PlantCalendar WEEKDAYS = new PlantCalendar(Set.of(), false);
    private final Set<LocalDate> holidays;
    private final boolean saturdayWorking;

    public PlantCalendar(Set<LocalDate> holidays, boolean saturdayWorking) { this.holidays = Set.copyOf(holidays); this.saturdayWorking = saturdayWorking; }

    public boolean isWorkday(LocalDate d) {
        DayOfWeek w = d.getDayOfWeek();
        if (w == DayOfWeek.SUNDAY || (w == DayOfWeek.SATURDAY && !saturdayWorking)) return false;
        return !holidays.contains(d);
    }

    /** The date itself when it is a working day, otherwise the next working day. */
    public LocalDate workday(LocalDate d) {
        int guard = 0;
        while (!isWorkday(d)) { d = d.plusDays(1); if (++guard > 3660) throw new IllegalStateException("No working day within ten years; check the holiday list."); }
        return d;
    }

    public LocalDate nextWorkday(LocalDate d) { return workday(d.plusDays(1)); }

    /** The date itself when it is a working day, otherwise the previous working day. */
    public LocalDate previousOrSame(LocalDate d) {
        int guard = 0;
        while (!isWorkday(d)) { d = d.minusDays(1); if (++guard > 3660) throw new IllegalStateException("No working day within ten years; check the holiday list."); }
        return d;
    }

    public LocalDate previousWorkday(LocalDate d) { return previousOrSame(d.minusDays(1)); }

    /** {@code n} working days before {@code d} (the date is first moved back to a working day). */
    public LocalDate minusWorkdays(LocalDate d, long n) {
        d = previousOrSame(d);
        for (long i = 0; i < n; i++) d = previousWorkday(d);
        return d;
    }

    public LocalDate plusWorkdays(LocalDate d, long n) {
        d = workday(d);
        for (long i = 0; i < n; i++) d = nextWorkday(d);
        return d;
    }

    /** Working days from {@code from} to {@code to} inclusive, at least one. */
    public long workdaysBetween(LocalDate from, LocalDate to) {
        long n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (isWorkday(d)) n++;
        return Math.max(1, n);
    }
}
