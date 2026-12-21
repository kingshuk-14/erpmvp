package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.CsvOut;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.events.api.EventPublisher;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Wave A1 HR reports: utilisation, bench and time evaluation (HCM-052, 095), missing timesheets and reminders (HCM-048), probation and confirmation due (HCM-123) and the ad hoc employee
 * report with CSV export (HCM-097). Every report shows only the people the caller may see (own team, or everyone with hcm.scope.all). Hours are milli-hours; percentages have one decimal.
 * The standard day length and the bench threshold are configuration (hcm.utilisation.*), not constants.
 */
@Service
public class A1Reports {
    public static final String STD_HOURS = "hcm.utilisation.standard_day_hours", BENCH_BELOW = "hcm.utilisation.bench_below_pct";
    private final HcmCore core;
    private final PeopleService people;
    private final ScopeService scope;
    private final EventPublisher events;

    public A1Reports(HcmCore core, PeopleService people, ScopeService scope, EventPublisher events) { this.core = core; this.people = people; this.scope = scope; this.events = events; }

    private long stdMilli() { long h = core.config().number(STD_HOURS, null); return (h <= 0 ? 8 : h) * 1000; }

    private List<Doc> visibleActive(Principal by, String costCentre) {
        List<Doc> out = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) if (scope.canSeeEmployee(by, e.number()) && (costCentre == null || costCentre.isBlank() || costCentre.equals(Data.str(e.data(), "costCentre")))) out.add(e);
        out.sort(java.util.Comparator.comparing(Doc::number));
        return out;
    }

    /** Leave days (half days count 0.5) of the employee inside the period, as half-day units. */
    long leaveHalfDays(String employee, LocalDate from, LocalDate to) {
        long half = 0;
        for (Doc l : core.byField(LEAVE, "employee", employee)) {
            if (!"APPROVED".equals(l.status())) continue;
            LocalDate f = LocalDate.parse(Data.str(l.data(), "fromDate")), t = LocalDate.parse(Data.str(l.data(), "toDate"));
            LocalDate a = f.isBefore(from) ? from : f, b = t.isAfter(to) ? to : t;
            if (a.isAfter(b)) continue;
            half += f.equals(t) && PeopleService.halfDaysOf(l.data()) == 1 ? 1 : people.workingDays(a, b, core.store().find(EMPLOYEE, employee).orElse(null)) * 2;
        }
        return half;
    }

    // ---- utilisation, bench (HCM-052, 095) -------------------------------------------------------------------------------------------

    public Map<String, Object> utilisation(LocalDate from, LocalDate to, String costCentre, Principal by) {
        if (to.isBefore(from) || from.plusDays(366).isBefore(to)) throw new PlatformException.Invalid("Choose a period of at most 366 days.");
        long std = stdMilli(), benchBelow = core.config().number(BENCH_BELOW, null);
        Map<String, long[]> hours = new LinkedHashMap<>();   // employee -> approved, billable, submitted
        for (Doc t : core.all(TIMESHEET)) {
            if (!List.of("APPROVED", "SUBMITTED").contains(t.status())) continue;
            String emp = Data.str(t.data(), "employee");
            for (Map<String, Object> l : Data.lines(t.data())) {
                LocalDate day = LocalDate.parse(Data.str(l, "date"));
                if (day.isBefore(from) || day.isAfter(to)) continue;
                long[] h = hours.computeIfAbsent(emp, k -> new long[3]);
                long m = Data.lng(l, "hoursMilli");
                if ("APPROVED".equals(t.status())) { h[0] += m; if (Data.bool(l, "billable")) h[1] += m; } else h[2] += m;
            }
        }
        List<Object> rows = new ArrayList<>();
        long totAvail = 0, totApproved = 0, totBillable = 0, benchCount = 0;
        for (Doc e : visibleActive(by, costCentre)) {
            LocalDate join = LocalDate.parse(Data.str(e.data(), "joiningDate"));
            LocalDate start = join.isAfter(from) ? join : from;
            if (start.isAfter(to)) continue;
            long wd2 = people.workingDays(start, to, e) * 2 - leaveHalfDays(e.number(), start, to);
            long avail = Math.max(0, wd2) * std / 2;
            long[] h = hours.getOrDefault(e.number(), new long[3]);
            String pct = HcmCore.pct(h[1], avail);
            boolean bench = avail > 0 && h[1] * 100 < avail * benchBelow;
            if (bench) benchCount++;
            totAvail += avail; totApproved += h[0]; totBillable += h[1];
            rows.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "costCentre", Data.str(e.data(), "costCentre"), "grade", Data.str(e.data(), "grade"), "availableMilli", avail, "approvedMilli", h[0], "billableMilli", h[1],
                    "nonBillableMilli", h[0] - h[1], "submittedMilli", h[2], "utilisationPct", pct, "bench", bench));
        }
        return Data.mapOf("from", from.toString(), "to", to.toString(), "standardDayMilli", std, "benchBelowPct", benchBelow, "rows", rows, "availableMilli", totAvail, "approvedMilli", totApproved, "billableMilli", totBillable,
                "utilisationPct", HcmCore.pct(totBillable, totAvail), "benchCount", benchCount);
    }

    /** Monthly time evaluation of one person: every day classified, hours booked, billable, and hours above the standard day. */
    public Map<String, Object> timeEvaluation(String employee, YearMonth month, Principal by) {
        Doc e = core.employee(employee);
        if (!scope.canSeeEmployee(by, employee)) throw new PlatformException.Forbidden("You can see your own time evaluation and those of the people who report to you.");
        long std = stdMilli();
        Set<LocalDate> hol = people.holidays(month.atDay(1), month.atEndOfMonth());
        Set<LocalDate> optional = new java.util.HashSet<>();
        for (Doc h : core.refs(HOLIDAY)) if (Data.bool(h.data(), "optional") && Data.str(h.data(), "date") != null) optional.add(LocalDate.parse(Data.str(h.data(), "date")));
        Map<LocalDate, long[]> booked = new LinkedHashMap<>();   // approved, billable, submitted
        for (Doc t : core.byField(TIMESHEET, "employee", employee)) {
            if (!List.of("APPROVED", "SUBMITTED").contains(t.status())) continue;
            for (Map<String, Object> l : Data.lines(t.data())) {
                LocalDate day = LocalDate.parse(Data.str(l, "date"));
                if (!YearMonth.from(day).equals(month)) continue;
                long[] h = booked.computeIfAbsent(day, k -> new long[3]);
                long m = Data.lng(l, "hoursMilli");
                if ("APPROVED".equals(t.status())) { h[0] += m; if (Data.bool(l, "billable")) h[1] += m; } else h[2] += m;
            }
        }
        Set<LocalDate> leaveDays = new java.util.HashSet<>();
        for (Doc l : core.byField(LEAVE, "employee", employee)) if ("APPROVED".equals(l.status())) for (LocalDate d = LocalDate.parse(Data.str(l.data(), "fromDate")); !d.isAfter(LocalDate.parse(Data.str(l.data(), "toDate"))); d = d.plusDays(1)) leaveDays.add(d);
        List<Object> days = new ArrayList<>();
        long approved = 0, billable = 0, above = 0, working = 0, leave = 0;
        for (LocalDate d = month.atDay(1); !d.isAfter(month.atEndOfMonth()); d = d.plusDays(1)) {
            boolean weekend = !B1Schedule.worksOn(core, e, d);
            String type = weekend ? "WEEKEND" : hol.contains(d) ? "HOLIDAY" : leaveDays.contains(d) ? "LEAVE" : optional.contains(d) ? "OPTIONAL_HOLIDAY" : "WORKING";
            long[] h = booked.getOrDefault(d, new long[3]);
            if ("WORKING".equals(type) || "OPTIONAL_HOLIDAY".equals(type)) { working++; above += Math.max(0, h[0] - std); }
            if ("LEAVE".equals(type)) leave++;
            approved += h[0]; billable += h[1];
            days.add(Data.mapOf("date", d.toString(), "dayType", type, "approvedMilli", h[0], "billableMilli", h[1], "submittedMilli", h[2]));
        }
        return Data.mapOf("employee", employee, "name", Data.str(e.data(), "name"), "month", month.toString(), "standardDayMilli", std, "days", days, "workingDays", working, "leaveDays", leave, "approvedMilli", approved,
                "billableMilli", billable, "aboveStandardMilli", above, "expectedMilli", working * std);
    }

    // ---- missing timesheets (HCM-048) ------------------------------------------------------------------------------------------------

    public List<Map<String, Object>> missingTimesheets(LocalDate weekStart, Principal by) {
        if (weekStart.getDayOfWeek() != DayOfWeek.MONDAY) throw new PlatformException.Invalid("A timesheet week starts on a Monday.");
        LocalDate end = weekStart.plusDays(6);
        Set<String> have = new java.util.HashSet<>();
        Map<String, String> draft = new java.util.HashMap<>();
        for (Doc t : core.all(TIMESHEET)) {
            if (!weekStart.toString().equals(Data.str(t.data(), "weekStart"))) continue;
            if (List.of("SUBMITTED", "APPROVED").contains(t.status())) have.add(Data.str(t.data(), "employee")); else draft.put(Data.str(t.data(), "employee"), t.status());
        }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc e : visibleActive(by, null)) {
            if (have.contains(e.number()) || LocalDate.parse(Data.str(e.data(), "joiningDate")).isAfter(end)) continue;
            long wd = people.workingDays(weekStart, end, e);
            if (wd == 0 || leaveHalfDays(e.number(), weekStart, end) >= wd * 2) continue;   // nothing to book, or on leave the whole week
            String mgr = Data.str(e.data(), "manager");
            out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "costCentre", Data.str(e.data(), "costCentre"), "manager", mgr, "state", draft.getOrDefault(e.number(), "NONE")));
        }
        return out;
    }

    /** Publishes one event per person with a missing timesheet; a notification rule on hcm.employee.timesheet_missing delivers it (nothing is sent unless notifications are on and a rule exists). */
    public Map<String, Object> remindMissing(LocalDate weekStart, Principal by) {
        List<Map<String, Object>> m = missingTimesheets(weekStart, by);
        for (Map<String, Object> r : m) events.publish("hcm.employee.timesheet_missing", null, Data.mapOf("number", Data.str(r, "employee"), "status", "ACTIVE", "weekStart", weekStart.toString(), "dedup", weekStart.toString()));
        core.audit(by.username(), "TIMESHEET_REMINDERS", EMPLOYEE, "*", m.size() + " reminder event(s) for the week of " + weekStart);
        return Data.mapOf("weekStart", weekStart.toString(), "events", (long) m.size());
    }

    // ---- probation (HCM-123) ---------------------------------------------------------------------------------------------------------

    public List<Map<String, Object>> probationDue(Principal by) {
        long warn = core.config().number(HcmModuleConfig.Keys.PROBATION_WARN_DAYS, null);
        LocalDate today = core.today();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc e : visibleActive(by, null)) {
            String pe = Data.str(e.data(), "probationEnd");
            if (pe == null || Data.str(e.data(), "confirmationDate") != null) continue;
            LocalDate end = LocalDate.parse(pe);
            long left = java.time.temporal.ChronoUnit.DAYS.between(today, end);
            if (left > warn) continue;
            out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "manager", Data.str(e.data(), "manager"), "probationEnd", pe, "daysLeft", left, "overdue", left < 0));
        }
        out.sort((a, b) -> Long.compare(Data.lng(a, "daysLeft"), Data.lng(b, "daysLeft")));
        return out;
    }

    /** Daily sweep: one reminder event per employee whose probation is due (the notification rule delivers it to the manager). Idempotent per employee and probation end date. */
    public Map<String, Object> probationSweep(String actor) {
        long warn = core.config().number(HcmModuleConfig.Keys.PROBATION_WARN_DAYS, null);
        LocalDate today = core.today();
        long n = 0;
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            String pe = Data.str(e.data(), "probationEnd");
            if (pe == null || Data.str(e.data(), "confirmationDate") != null) continue;
            if (java.time.temporal.ChronoUnit.DAYS.between(today, LocalDate.parse(pe)) > warn) continue;
            events.publish("hcm.employee.probation_due", null, Data.mapOf("number", e.number(), "status", "ACTIVE", "probationEnd", pe, "dedup", pe));
            n++;
        }
        return Data.mapOf("events", n);
    }

    // ---- ad hoc employee report (HCM-097) ----------------------------------------------------------------------------------------------

    /** Columns an ad hoc report may use: master data an HR user may list. Pay, gender, identity, address and emergency contact are not offered. */
    public static final List<String> COLUMNS = List.of("number", "status", "name", "companyCode", "costCentre", "position", "grade", "department", "manager", "employmentType", "joiningDate", "email", "workCountry", "contractEnd",
            "noticeDays", "probationEnd", "confirmationDate", "lastDay");

    public Map<String, Object> adHoc(List<String> columns, String status, String costCentre, String employmentType, Principal by) {
        List<String> bad = new ArrayList<>();
        for (String c : columns) if (!COLUMNS.contains(c)) bad.add(c);
        if (columns.isEmpty() || !bad.isEmpty()) throw new PlatformException.Invalid(columns.isEmpty() ? "Choose at least one column." : "Not available as a report column: " + String.join(", ", bad) + ".");
        long cap = core.config().number(HcmModuleConfig.Keys.REPORT_ROW_CAP, null);
        List<List<Object>> rows = new ArrayList<>();
        boolean truncated = false;
        for (Doc e : core.all(EMPLOYEE)) {
            if (!scope.canSeeEmployee(by, e.number())) continue;
            if (status != null && !status.isBlank() && !status.equals(e.status())) continue;
            if (costCentre != null && !costCentre.isBlank() && !costCentre.equals(Data.str(e.data(), "costCentre"))) continue;
            if (employmentType != null && !employmentType.isBlank() && !employmentType.equals(Data.str(e.data(), "employmentType"))) continue;
            if (rows.size() >= cap) { truncated = true; break; }
            List<Object> r = new ArrayList<>();
            for (String c : columns) r.add("number".equals(c) ? e.number() : "status".equals(c) ? e.status() : e.data().get(c));
            rows.add(r);
        }
        scope.logRead(EMPLOYEE, "*", "PERSONAL", "hcm.report.adhoc", by);
        return Data.mapOf("columns", columns, "rows", rows, "truncated", truncated, "available", COLUMNS);
    }

    @SuppressWarnings("unchecked")
    public String adHocCsv(List<String> columns, String status, String costCentre, String employmentType, Principal by) {
        Map<String, Object> r = adHoc(columns, status, costCentre, employmentType, by);
        core.audit(by.username(), "HR_REPORT_EXPORT", EMPLOYEE, "*", "columns " + String.join(",", columns) + ", " + ((List<?>) r.get("rows")).size() + " rows");
        return CsvOut.write(columns, (List<List<Object>>) r.get("rows"));
    }
}
