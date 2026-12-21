package com.alphaxine.alphavyne.platform.calendar.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Shared calendar master (PLATFORM-033): named calendars and their holidays, for every module that counts working days. The holidays are the customer's own entries (A-1206): none ship. */
@Component
public class CalendarTypes implements DocTypeProvider {
    public static final String MODULE = "calendar", CALENDAR = "CALENDAR", CAL_DAY = "CAL_DAY", FISCAL_VARIANT = "FISCAL_VARIANT";

    @Override public List<DocType> docTypes() { return List.of(); }

    @Override public List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, FISCAL_VARIANT, "Fiscal year variants (PLATFORM-032): the month the year starts, how many periods and special periods it has, and whether the year carries the number of the calendar year it starts or ends in. Enter your own; none ship. Posting rules stay in Finance",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("startMonth", "First month of the fiscal year (1 to 12)", Type.NUMBER, true), new Field("periods", "Regular periods (monthly = 12; fewer than 12 are consecutive months from the start, the last one takes the rest)", Type.NUMBER, true),
                                new Field("specialPeriods", "Special (closing) periods after the regular ones", Type.NUMBER, false), new Field("yearLabel", "Year number = calendar year in which the fiscal year STARTS or ENDS (START or END)", Type.TEXT, true)), "fiscalvariant"),
                new RefKind(MODULE, CALENDAR, "Calendars (PLATFORM-033): a named working calendar, for example one per location. Enter your own; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("weekend", "Weekly days off, comma-separated MON..SUN (blank = SAT,SUN)", Type.TEXT, false), new Field("note", "Note", Type.TEXT, false)), "calendar"),
                new RefKind(MODULE, CAL_DAY, "Calendar days (PLATFORM-033/094): a holiday of a calendar. Enter or import your own; none ship",
                        List.of(Field.ref("calendar", "Calendar", true, CALENDAR), new Field("date", "Date", Type.DATE, true), new Field("name", "Name", Type.TEXT, true), new Field("optional", "Optional (restricted) holiday: shown, but still a working day", Type.BOOL, false)), "calendarday"));
    }
}
