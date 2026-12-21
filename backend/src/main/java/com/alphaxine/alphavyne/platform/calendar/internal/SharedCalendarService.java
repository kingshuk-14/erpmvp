package com.alphaxine.alphavyne.platform.calendar.internal;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.calendar.Ics;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.common.records.RecordStores;
import com.alphaxine.alphavyne.platform.calendar.api.CalendarTypes;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The shared calendar master (PLATFORM-033, mechanism of 094, ICS output of 119): holidays and weekly days off per named calendar. Reads only the ops reference data. */
@Service
public class SharedCalendarService implements com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar, com.alphaxine.alphavyne.platform.calendar.api.FiscalCalendar {
    private final RecordStores stores;
    private final Clock clock;

    public SharedCalendarService(RecordStores stores, Clock clock) { this.stores = stores; this.clock = clock; }

    private RecordStore store() { return stores.of(CalendarTypes.MODULE); }

    private Doc calendar(String code) {
        return store().find("ref." + CalendarTypes.CALENDAR, code).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("Calendar " + code + " does not exist or is switched off."));
    }

    static Set<DayOfWeek> weekend(Doc cal) {
        String w = Data.str(cal.data(), "weekend");
        if (w == null || w.isBlank()) return EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
        Set<DayOfWeek> out = EnumSet.noneOf(DayOfWeek.class);
        for (String p : w.split(",")) {
            String t = p.trim().toUpperCase(Locale.ROOT);
            if (t.isEmpty()) continue;
            try { out.add(DayOfWeek.valueOf(switch (t) { case "MON" -> "MONDAY"; case "TUE" -> "TUESDAY"; case "WED" -> "WEDNESDAY"; case "THU" -> "THURSDAY"; case "FRI" -> "FRIDAY"; case "SAT" -> "SATURDAY"; case "SUN" -> "SUNDAY"; default -> t; })); }
            catch (IllegalArgumentException e) { throw new PlatformException.Invalid("Calendar weekly days off '" + t + "' is not MON..SUN."); }
        }
        return out;
    }

    @Override @Transactional(readOnly = true)
    public Set<LocalDate> holidayDates(String calendar, LocalDate from, LocalDate to) {
        Set<LocalDate> out = new java.util.HashSet<>();
        for (Map<String, Object> h : holidays(calendar, from, to)) if (!Boolean.TRUE.equals(h.get("optional"))) out.add(LocalDate.parse((String) h.get("date")));
        return out;
    }

    /** Holidays of one calendar between two dates (inclusive), by date. Optional holidays are included and flagged. */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> holidays(String calendar, LocalDate from, LocalDate to) {
        calendar(calendar);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc d : store().list(RecordStore.Query.of("ref." + CalendarTypes.CAL_DAY).status("ACTIVE").data("calendar", calendar).limit(5000))) {
            LocalDate day = LocalDate.parse(Data.str(d.data(), "date"));
            if (day.isBefore(from) || day.isAfter(to)) continue;
            out.add(Data.mapOf("code", d.number(), "date", day.toString(), "name", Data.str(d.data(), "name"), "optional", Data.bool(d.data(), "optional")));
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("date"))));
        return out;
    }

    @Transactional(readOnly = true)
    public boolean isWorkingDay(String calendar, LocalDate day) {
        Doc cal = calendar(calendar);
        if (weekend(cal).contains(day.getDayOfWeek())) return false;
        return holidays(calendar, day, day).stream().allMatch(h -> Boolean.TRUE.equals(h.get("optional")));
    }

    /** Working days between two dates, both inclusive. */
    @Transactional(readOnly = true)
    public int workingDays(String calendar, LocalDate from, LocalDate to) {
        if (to.isBefore(from)) throw new PlatformException.Invalid("The end date is before the start date.");
        if (from.plusYears(5).isBefore(to)) throw new PlatformException.Invalid("At most five years at a time.");
        Doc cal = calendar(calendar);
        Set<DayOfWeek> we = weekend(cal);
        Set<String> off = new java.util.HashSet<>();
        for (Map<String, Object> h : holidays(calendar, from, to)) if (!Boolean.TRUE.equals(h.get("optional"))) off.add(String.valueOf(h.get("date")));
        int n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (!we.contains(d.getDayOfWeek()) && !off.contains(d.toString())) n++;
        return n;
    }

    /** The holidays of one year as an iCalendar file: filename, media type and content (the shape of the other calendar downloads). */
    @Transactional(readOnly = true)
    public Map<String, Object> ics(String calendar, int year) {
        Doc cal = calendar(calendar);
        List<Ics.AllDay> days = new ArrayList<>();
        for (Map<String, Object> h : holidays(calendar, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)))
            days.add(new Ics.AllDay(calendar + "-" + h.get("code") + "@alphavyne", LocalDate.parse(String.valueOf(h.get("date"))), String.valueOf(h.get("name")), Boolean.TRUE.equals(h.get("optional")) ? "Optional holiday" : "Holiday"));
        String body = Ics.calendar("Calendar", Data.str(cal.data(), "name"), days, Instant.now(clock));
        return Data.mapOf("filename", calendar + "-" + year + ".ics", "mediaType", "text/calendar", "content", body);
    }

    /** Fiscal year and period of a date under a fiscal year variant (PLATFORM-032): reference data only, no posting rule. Periods are equal blocks of months, so the number of regular periods must divide 12. */
    @Override @Transactional(readOnly = true)
    public Map<String, Object> fiscalPeriod(String variant, LocalDate date) {
        Doc v = store().find("ref." + CalendarTypes.FISCAL_VARIANT, variant).filter(d -> "ACTIVE".equals(d.status())).orElseThrow(() -> new PlatformException.NotFound("Fiscal year variant " + variant + " does not exist or is inactive."));
        long start = Data.lng(v.data(), "startMonth"), periods = Data.lng(v.data(), "periods");
        String label = String.valueOf(Data.str(v.data(), "yearLabel")).toUpperCase(Locale.ROOT);
        if (start < 1 || start > 12) throw new PlatformException.Invalid("Fiscal year variant " + variant + ": the first month must be 1 to 12.");
        if (periods < 1 || periods > 12 || 12 % periods != 0) throw new PlatformException.Invalid("Fiscal year variant " + variant + ": the regular periods must divide 12 (12, 6, 4, 3, 2 or 1).");
        if (!label.equals("START") && !label.equals("END")) throw new PlatformException.Invalid("Fiscal year variant " + variant + ": the year number is START or END.");
        int startYear = date.getMonthValue() >= start ? date.getYear() : date.getYear() - 1;
        int monthsIn = (date.getMonthValue() - (int) start + 12) % 12;
        int per = (int) (12 / periods);
        int index = monthsIn / per + 1;
        LocalDate yearStart = LocalDate.of(startYear, (int) start, 1);
        LocalDate from = yearStart.plusMonths((long) (index - 1) * per), to = from.plusMonths(per).minusDays(1);
        int label2 = label.equals("START") || start == 1 ? startYear : startYear + 1;
        return Data.mapOf("variant", variant, "fiscalYear", label2, "period", index, "from", from.toString(), "to", to.toString(), "yearFrom", yearStart.toString(), "yearTo", yearStart.plusYears(1).minusDays(1).toString(), "specialPeriods", Data.lng(v.data(), "specialPeriods"));
    }
}
