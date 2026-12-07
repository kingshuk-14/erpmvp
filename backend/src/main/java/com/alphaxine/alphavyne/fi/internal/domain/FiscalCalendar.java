package com.alphaxine.alphavyne.fi.internal.domain;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Fiscal calendar of a company: 12 calendar-month periods starting in {@code startMonth} (4 = April, the Indian default;
 * 1 = calendar year). The fiscal year is named by the calendar year in which it starts. Period ids are "YYYY-MM".
 */
public final class FiscalCalendar {
    private FiscalCalendar() {}

    public static final int DEFAULT_START_MONTH = 4;

    public static int fiscalYearOf(LocalDate d) { return fiscalYearOf(d, DEFAULT_START_MONTH); }

    public static int fiscalYearOf(LocalDate d, int startMonth) {
        return d.getMonthValue() >= startMonth ? d.getYear() : d.getYear() - 1;
    }

    public static String periodIdOf(LocalDate d) {
        return YearMonth.from(d).toString();   // ISO: 2026-11
    }

    /** "26-27" for an April fiscal year starting in 2026; "26" for a calendar-year company. */
    public static String fyShort(int startYear) { return fyShort(startYear, DEFAULT_START_MONTH); }

    public static String fyShort(int startYear, int startMonth) {
        return startMonth == 1 ? String.format("%02d", startYear % 100) : String.format("%02d-%02d", startYear % 100, (startYear + 1) % 100);
    }

    public static List<FiscalPeriod> periodsOf(int startYear) { return periodsOf(startYear, DEFAULT_START_MONTH); }

    public static List<FiscalPeriod> periodsOf(int startYear, int startMonth) {
        List<FiscalPeriod> out = new ArrayList<>(12);
        YearMonth m = YearMonth.of(startYear, startMonth);
        for (int i = 0; i < 12; i++) {
            out.add(new FiscalPeriod(m.plusMonths(i).toString(), startYear, PeriodStatus.OPEN));
        }
        return out;
    }

    public static LocalDate firstDay(int startYear, int startMonth) { return YearMonth.of(startYear, startMonth).atDay(1); }

    public static LocalDate lastDay(int startYear, int startMonth) { return YearMonth.of(startYear, startMonth).plusMonths(11).atEndOfMonth(); }
}
