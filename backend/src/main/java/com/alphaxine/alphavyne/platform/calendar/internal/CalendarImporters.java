package com.alphaxine.alphavyne.platform.calendar.internal;

import com.alphaxine.alphavyne.platform.calendar.api.CalendarTypes;
import com.alphaxine.alphavyne.platform.records.api.RefKindImporter;
import com.alphaxine.alphavyne.platform.records.api.ReferenceApi;
import org.springframework.stereotype.Component;

/** CSV importers of the shared calendars and their holidays (PLATFORM-094 mechanism): the content is the customer's, nothing ships. */
public final class CalendarImporters {
    private CalendarImporters() {}

    @Component public static class Calendars extends RefKindImporter {
        public Calendars(ReferenceApi refs) { super(refs, kindOf(new CalendarTypes(), CalendarTypes.CALENDAR), "OPS_CALENDAR", "Calendars", 90); }
    }

    @Component public static class Days extends RefKindImporter {
        public Days(ReferenceApi refs) { super(refs, kindOf(new CalendarTypes(), CalendarTypes.CAL_DAY), "OPS_CAL_DAY", "Calendar holidays", 91); }
    }
}
