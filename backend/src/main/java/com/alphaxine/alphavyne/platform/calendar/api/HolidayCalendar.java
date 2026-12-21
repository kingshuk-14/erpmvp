package com.alphaxine.alphavyne.platform.calendar.api;

import java.time.LocalDate;
import java.util.Set;

/** The shared calendar as other modules read it (PLATFORM-033/094): the non-optional holidays of a named calendar. Fails (not found) when the calendar does not exist, so a caller never counts with a calendar that is missing. */
public interface HolidayCalendar {
    Set<LocalDate> holidayDates(String calendar, LocalDate from, LocalDate to);
}
