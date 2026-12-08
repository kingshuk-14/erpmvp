package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Clock-in and clock-out (HCM-021). A punch is created by clocking in (web, mobile, a terminal through the API, or entered by HR) and closed by clocking out; times are site-local
 * date-times without time-zone arithmetic. Closed punches are turned into lines of the employee's draft timesheet for a week, split at midnight, which then follows the normal
 * submit and approve rules and the daily-hours cap. Terminal hardware drivers are not built (A-605).
 */
@Service
public class ClockService implements KindService {
    private static final long FUTURE_GRACE_MINUTES = 5;
    private final HcmCore core;
    private final PeopleService people;

    public ClockService(HcmCore core, PeopleService people) { this.core = core; this.people = people; }

    @Override public Set<String> kinds() { return Set.of(PUNCH); }

    private LocalDateTime now() { return LocalDateTime.now(core.clock()).withSecond(0).withNano(0); }

    private static LocalDateTime time(String s, String what) {
        try { return LocalDateTime.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid(what + " looks like 2026-11-19T09:30."); }
    }

    private void ownOrCorrector(Doc emp, Principal by) {
        if (!by.username().equals(Data.str(emp.data(), "userName")) && !by.has("hcm.punch.correct")) throw new PlatformException.Forbidden("You can only record your own time; HR can record it for others.");
    }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        ownOrCorrector(emp, by);
        String in = Data.str(d.data(), "clockIn");
        LocalDateTime t = in == null ? now() : time(in, "Clock in");
        if (t.isAfter(now().plusMinutes(FUTURE_GRACE_MINUTES))) throw new PlatformException.Invalid("Clock in is in the future.");
        for (Doc o : core.byField(PUNCH, "employee", emp.number())) {
            if (o.number().equals(d.number()) || "CANCELLED".equals(o.status())) continue;
            if ("OPEN".equals(o.status())) throw new PlatformException.Conflict("Employee " + emp.number() + " is already clocked in (" + o.number() + " since " + Data.str(o.data(), "clockIn") + ").");
            LocalDateTime a = time(Data.str(o.data(), "clockIn"), "Clock in"), b = time(Data.str(o.data(), "clockOut"), "Clock out");
            if (t.isBefore(b) && t.isAfter(a)) throw new PlatformException.Invalid("Clock in falls inside " + o.number() + " (" + a + " to " + b + ").");
        }
        Doc out = d.put("clockIn", t.toString());
        return Data.str(d.data(), "source") == null ? out.put("source", "WEB") : out;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("cancel".equals(action)) {
            if (Data.str(d.data(), "transferredTo") != null) throw new PlatformException.Conflict("Punch " + d.number() + " is already in timesheet " + Data.str(d.data(), "transferredTo") + "; reject that timesheet first.");
            return d.put("cancelReason", Data.str(p, "reason"));
        }
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        ownOrCorrector(emp, by);
        LocalDateTime in = time(Data.str(d.data(), "clockIn"), "Clock in"), out = Data.str(p, "at") == null ? now() : time(Data.str(p, "at"), "Clock out");
        if (!out.isAfter(in)) throw new PlatformException.Invalid("Clock out must be after clock in (" + in + ").");
        if (out.isAfter(now().plusMinutes(FUTURE_GRACE_MINUTES))) throw new PlatformException.Invalid("Clock out is in the future.");
        long minutes = Duration.between(in, out).toMinutes(), cap = core.config().number(HcmModuleConfig.Keys.MAX_DAILY_HOURS, null) * 60;
        if (minutes > cap) throw new PlatformException.Invalid("A single punch of " + minutes / 60 + " hours is more than the limit of " + cap / 60 + " hours (data-integrity guard, configuration " + HcmModuleConfig.Keys.MAX_DAILY_HOURS + ").");
        return d.put("clockOut", out.toString()).put("minutes", minutes);
    }

    /** Hours per (day, activity) of a closed punch, split at midnight. */
    private static void spread(LocalDateTime in, LocalDateTime out, String activity, Map<String, Long> minutesByDayActivity) {
        LocalDateTime cur = in;
        while (cur.isBefore(out)) {
            LocalDateTime end = cur.toLocalDate().plusDays(1).atTime(LocalTime.MIDNIGHT);
            if (end.isAfter(out)) end = out;
            minutesByDayActivity.merge(cur.toLocalDate() + "|" + activity, Duration.between(cur, end).toMinutes(), Long::sum);
            cur = end;
        }
    }

    /** Puts the closed, not yet transferred punches of the week into the employee's draft timesheet (created if none). Punches that run past the end of the week are left and reported. */
    public Map<String, Object> toTimesheet(String employee, String weekStart, Principal by) {
        Doc emp = core.activeEmployee(employee);
        ownOrCorrector(emp, by);
        LocalDate week = HcmCore.date(weekStart);
        if (week.getDayOfWeek() != DayOfWeek.MONDAY) throw new PlatformException.Invalid("A timesheet week starts on a Monday.");
        LocalDateTime from = week.atStartOfDay(), to = week.plusDays(7).atStartOfDay();
        Map<String, Long> minutes = new TreeMap<>();
        List<Doc> used = new ArrayList<>();
        List<Object> skipped = new ArrayList<>();
        for (Doc pn : core.byField(PUNCH, "employee", emp.number())) {
            if (!"CLOSED".equals(pn.status()) || Data.str(pn.data(), "transferredTo") != null) continue;
            LocalDateTime in = LocalDateTime.parse(Data.str(pn.data(), "clockIn")), out = LocalDateTime.parse(Data.str(pn.data(), "clockOut"));
            if (in.isBefore(from) || !in.isBefore(to)) continue;
            if (out.isAfter(to)) { skipped.add(Data.mapOf("punch", pn.number(), "reason", "runs past the end of the week: cancel it and record two punches")); continue; }
            spread(in, out, Data.str(pn.data(), "activity"), minutes);
            used.add(pn);
        }
        if (used.isEmpty()) throw new PlatformException.Invalid("There are no closed punches in the week of " + week + " waiting for a timesheet." + (skipped.isEmpty() ? "" : " " + skipped.size() + " punch(es) run past the end of the week."));
        Doc sheet = core.byField(TIMESHEET, "employee", emp.number()).stream().filter(t -> week.toString().equals(Data.str(t.data(), "weekStart")) && !"REJECTED".equals(t.status())).findFirst().orElse(null);
        if (sheet != null && !"DRAFT".equals(sheet.status())) throw new PlatformException.Conflict("Timesheet " + sheet.number() + " for that week is " + sheet.status() + "; punches can only be added to a draft.");
        List<Map<String, Object>> lines = new ArrayList<>(sheet == null ? List.of() : Data.lines(sheet.data()));
        long lineNo = lines.size();
        for (Map.Entry<String, Long> e : minutes.entrySet()) {
            String[] k = e.getKey().split("\\|", 2);
            long milli = java.math.BigDecimal.valueOf(e.getValue() * 1000).divide(java.math.BigDecimal.valueOf(60), 0, java.math.RoundingMode.HALF_UP).longValueExact();
            lines.add(Data.mapOf("lineNo", ++lineNo, "date", k[0], "hours", Qty.of(milli), "activity", k[1]));
        }
        Map<String, Object> data = new LinkedHashMap<>(sheet == null ? Data.mapOf("employee", emp.number(), "weekStart", week.toString()) : sheet.data());
        data.put("lines", lines);
        data.put("source", "TIME_CLOCK");
        Doc probe = new Doc(sheet == null ? 0 : sheet.id(), TIMESHEET, sheet == null ? null : sheet.number(), null, "DRAFT", null, null, null, 0, data, by.username(), core.now(), by.username(), core.now(), sheet == null ? 0 : sheet.version());
        Doc checked = people.timesheetBeforeSave(probe, by);
        Doc saved = sheet == null ? core.insert(TIMESHEET, "DRAFT", null, checked.data(), by.username()) : core.save(sheet.withData(checked.data()), by.username());
        for (Doc pn : used) core.save(pn.put("transferredTo", saved.number()), by.username());
        core.audit(by.username(), "PUNCHES_TO_TIMESHEET", TIMESHEET, saved.number(), used.size() + " punch(es)");
        return Data.mapOf("timesheet", saved.number(), "punchesTransferred", (long) used.size(), "lines", (long) Data.lines(saved.data()).size(), "totalHours", Qty.text(Data.lng(saved.data(), "totalHoursMilli")), "skipped", skipped);
    }
}
