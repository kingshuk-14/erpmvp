package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Wave B1 time and attendance: ATTENDANCE, ATTREG (HCM-050) and COMPOFF (HCM-040), with the monthly attendance report. Every threshold is configuration (A-21). */
@Service
public class B1TimeService implements KindService {
    private final HcmCore core;
    private final PeopleService people;
    private final ScopeService scope;

    public B1TimeService(HcmCore core, PeopleService people, ScopeService scope) { this.core = core; this.people = people; this.scope = scope; }

    @Override public Set<String> kinds() { return Set.of(ATTENDANCE, ATTREG, COMPOFF); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        B1Gate.require(core, d.kind());
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        if (creating) requesterRight(emp, by, d.kind());
        return switch (d.kind()) {
            case ATTENDANCE -> attendanceSave(d, emp, creating);
            case ATTREG -> regSave(d, emp, creating);
            default -> compSave(d, emp, creating);
        };
    }

    /** Own records, or HR (hcm.scope.all) for anyone; a manager enters for their team. */
    private void requesterRight(Doc emp, Principal by, String kind) {
        if (core.isAll(by)) return;
        Doc me = core.employeeOf(by).orElse(null);
        if (me != null && (me.number().equals(emp.number()) || core.teamFor(by, "hcm." + kind).contains(emp.number()))) return;
        throw new PlatformException.Forbidden("You can enter this for yourself or your team; HR enters it for anyone.");
    }

    private static LocalTime time(String v, String what, List<String> errors) {
        if (v == null) return null;
        try { return LocalTime.parse(v); } catch (Exception e) { errors.add(what + " must be a time like 09:30."); return null; }
    }

    private Doc attendanceSave(Doc d, Doc emp, boolean creating) {
        List<String> errors = new ArrayList<>();
        LocalDate date = LocalDate.parse(Data.str(d.data(), "date"));
        if (date.isAfter(core.today())) errors.add("Attendance cannot be recorded for a future date.");
        LocalTime in = time(Data.str(d.data(), "clockIn"), "Clock in", errors), out = time(Data.str(d.data(), "clockOut"), "Clock out", errors);
        if (in != null && out != null && !out.isAfter(in)) errors.add("Clock out must be after clock in.");
        if (out != null && in == null) errors.add("Clock out needs a clock in.");
        for (Doc o : core.byField(ATTENDANCE, "employee", emp.number()))
            if (!o.number().equals(d.number()) && Data.str(o.data(), "date").equals(date.toString())) errors.add("Attendance of " + emp.number() + " for " + date + " already exists (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String lateAfter = core.config().string(HcmB1Config.LATE_AFTER, null);
        boolean late = false;
        if (in != null && lateAfter != null && !lateAfter.isBlank()) late = in.isAfter(LocalTime.parse(lateAfter.trim()));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        m.put("lateMark", late);
        if (in != null && out != null) m.put("minutes", ChronoUnit.MINUTES.between(in, out));
        if (m.get("source") == null) m.put("source", "MANUAL");
        return d.withData(m);
    }

    private Doc regSave(Doc d, Doc emp, boolean creating) {
        List<String> errors = new ArrayList<>();
        LocalDate date = LocalDate.parse(Data.str(d.data(), "date"));
        if (date.isAfter(core.today()) && "REGULARISE".equals(Data.str(d.data(), "requestType"))) errors.add("A regularisation is for a day that has passed.");
        long max = core.config().number(HcmB1Config.MAX_REGULARISE_DAYS, null);
        if (creating && max > 0 && ChronoUnit.DAYS.between(date, core.today()) > max) errors.add("A request can reach back " + max + " days at most.");
        LocalTime in = time(Data.str(d.data(), "clockIn"), "Clock in", errors), out = time(Data.str(d.data(), "clockOut"), "Clock out", errors);
        if (in != null && out != null && !out.isAfter(in)) errors.add("Clock out must be after clock in.");
        if ("REGULARISE".equals(Data.str(d.data(), "requestType")) && in == null) errors.add("A regularisation needs the clock-in time.");
        if (creating) for (Doc o : core.byField(ATTREG, "employee", emp.number()))
            if ("SUBMITTED".equals(o.status()) && Data.str(o.data(), "date").equals(date.toString())) errors.add("There is already an open request for " + date + " (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc compSave(Doc d, Doc emp, boolean creating) {
        List<String> errors = new ArrayList<>();
        LocalDate day = LocalDate.parse(Data.str(d.data(), "workDate"));
        if (day.isAfter(core.today())) errors.add("Compensatory time is claimed for a day already worked.");
        BigDecimal hours = new BigDecimal(String.valueOf(d.data().get("hours")));
        if (hours.signum() <= 0 || hours.compareTo(BigDecimal.valueOf(24)) > 0) errors.add("Hours must be between 0 and 24.");
        if (people.isWorkingDay(day, emp)) errors.add(day + " is a normal working day for " + emp.number() + "; compensatory time is for a day off or a holiday.");
        if (creating) for (Doc o : core.byField(COMPOFF, "employee", emp.number()))
            if (!o.number().equals(d.number()) && List.of("SUBMITTED", "APPROVED").contains(o.status()) && Data.str(o.data(), "workDate").equals(day.toString())) errors.add("A claim for " + day + " already exists (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        B1Gate.require(core, d.kind());
        if (ATTENDANCE.equals(d.kind())) return d;
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        if ("cancel".equals(action)) { requesterRight(emp, by, d.kind()); return d; }
        // deciding: a manager of the person (or a substitute or matrix manager), or HR; never one's own request
        if (core.employeeOf(by).map(m -> m.number().equals(emp.number())).orElse(false)) throw new PlatformException.Forbidden("You cannot decide your own request.");
        if (!core.isAll(by) && !core.teamFor(by, "hcm." + d.kind()).contains(emp.number())) throw new PlatformException.Forbidden("You decide only for your own team.");
        if ("reject".equals(action)) return d.put("decisionNote", Data.str(p, "reason"));
        return ATTREG.equals(d.kind()) ? regApprove(d, emp, by) : compApprove(d, emp, by);
    }

    private Doc regApprove(Doc d, Doc emp, Principal by) {
        String type = Data.str(d.data(), "requestType");
        Map<String, Object> m = Data.mapOf("employee", emp.number(), "date", Data.str(d.data(), "date"), "clockIn", Data.str(d.data(), "clockIn"), "clockOut", Data.str(d.data(), "clockOut"),
                "mode", "WFH".equals(type) ? "WFH" : "ON_DUTY".equals(type) ? "ON_DUTY" : "OFFICE", "source", "REGULARISED");
        Doc existing = core.byField(ATTENDANCE, "employee", emp.number()).stream().filter(o -> Data.str(o.data(), "date").equals(Data.str(d.data(), "date"))).findFirst().orElse(null);
        if (existing == null) {
            Doc rec = new Doc(0, ATTENDANCE, "", null, "RECORDED", null, null, null, 0, m, by.username(), null, by.username(), null, 0);
            Doc saved = attendanceSave(rec, emp, true);
            core.insert(ATTENDANCE, "RECORDED", null, saved.data(), by.username());
        } else {
            Map<String, Object> merged = new LinkedHashMap<>(existing.data());
            merged.putAll(m);
            core.save(attendanceSave(existing.withData(merged), emp, false), by.username());
        }
        core.audit(by.username(), "ATTREG_APPROVED", ATTREG, d.number(), emp.number() + " " + Data.str(d.data(), "date") + " " + type);
        return d;
    }

    private Doc compApprove(Doc d, Doc emp, Principal by) {
        BigDecimal hours = new BigDecimal(String.valueOf(d.data().get("hours")));
        long full = core.config().number(HcmB1Config.COMPOFF_FULL_HOURS, null), half = core.config().number(HcmB1Config.COMPOFF_HALF_HOURS, null);
        String days = full > 0 && hours.compareTo(BigDecimal.valueOf(full)) >= 0 ? "1" : half > 0 && hours.compareTo(BigDecimal.valueOf(half)) >= 0 ? "0.5" : null;
        if (days == null) throw new PlatformException.Conflict("The hours do not reach the configured threshold (hcm.compoff.full_day_hours / half_day_hours are policy values; none is built in, A-21).");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("days", days);
        long expiry = core.config().number(HcmB1Config.COMPOFF_EXPIRY_DAYS, null);
        if (expiry > 0) m.put("expiresOn", core.today().plusDays(expiry).toString());
        String lt = core.config().string(HcmB1Config.COMPOFF_LEAVE_TYPE, null);
        if (lt != null && !lt.isBlank()) {
            if (core.ref(LEAVE_TYPE, lt.trim()).isEmpty()) throw new PlatformException.Conflict("hcm.compoff.leave_type names " + lt + ", which is not a leave type.");
            Doc adj = core.insert(LEAVE_ADJUSTMENT, "APPLIED", null, Data.mapOf("employee", emp.number(), "leaveType", lt.trim(), "year", (long) core.today().getYear(), "adjustmentType", "GRANT", "days", days,
                    "halfDays", "1".equals(days) ? 2L : 1L, "reason", "Compensatory time for " + Data.str(d.data(), "workDate") + " (" + d.number() + ")", "appliedBy", by.username()), by.username());
            m.put("adjustment", adj.number());
        }
        core.audit(by.username(), "COMPOFF_APPROVED", COMPOFF, d.number(), emp.number() + " " + days + " day(s)");
        return d.withData(merge(d.data(), m));
    }

    private static Map<String, Object> merge(Map<String, Object> a, Map<String, Object> b) { Map<String, Object> m = new LinkedHashMap<>(a); m.putAll(b); return m; }

    /** Monthly attendance per visible employee: days recorded by mode, late marks, regularised days and working days with neither a record nor approved leave. */
    public List<Map<String, Object>> monthlyReport(Principal by, String month) {
        B1Gate.requireKey(core, "hcm.attendance.enabled", "Attendance");
        YearMonth ym = YearMonth.parse(month);
        LocalDate first = ym.atDay(1), last = ym.atEndOfMonth().isAfter(core.today()) ? core.today() : ym.atEndOfMonth();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE)) {
            if (!"ACTIVE".equals(e.status()) || !scope.canSeeEmployee(by, e.number())) continue;
            long office = 0, wfh = 0, duty = 0, late = 0, reg = 0, missing = 0;
            java.util.Set<String> have = new java.util.HashSet<>();
            for (Doc a : core.byField(ATTENDANCE, "employee", e.number())) {
                String dt = Data.str(a.data(), "date");
                if (!dt.startsWith(month)) continue;
                have.add(dt);
                switch (Data.str(a.data(), "mode")) { case "WFH" -> wfh++; case "ON_DUTY", "CLIENT_SITE" -> duty++; default -> office++; }
                if (Boolean.TRUE.equals(a.data().get("lateMark"))) late++;
                if ("REGULARISED".equals(Data.str(a.data(), "source"))) reg++;
            }
            List<Doc> leaves = core.byField(LEAVE, "employee", e.number());
            for (LocalDate x = first; !x.isAfter(last); x = x.plusDays(1)) {
                if (!people.isWorkingDay(x, e) || have.contains(x.toString())) continue;
                final LocalDate day = x;
                boolean onLeave = leaves.stream().anyMatch(l -> "APPROVED".equals(l.status()) && !day.isBefore(LocalDate.parse(Data.str(l.data(), "fromDate"))) && !day.isAfter(LocalDate.parse(Data.str(l.data(), "toDate"))));
                if (!onLeave) missing++;
            }
            rows.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "office", office, "wfh", wfh, "onDuty", duty, "lateMarks", late, "regularised", reg, "noRecord", missing));
        }
        return rows;
    }
}
