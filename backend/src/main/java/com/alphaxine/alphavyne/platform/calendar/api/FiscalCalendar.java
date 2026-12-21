package com.alphaxine.alphavyne.platform.calendar.api;

import java.time.LocalDate;
import java.util.Map;

/** Fiscal year and period of a date under a fiscal year variant (PLATFORM-032): {fiscalYear, period, from, to, yearFrom, yearTo, specialPeriods}. Fails (not found, invalid) when the variant is missing or malformed. */
public interface FiscalCalendar {
    Map<String, Object> fiscalPeriod(String variant, LocalDate date);
}
