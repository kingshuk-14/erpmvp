package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.R_ACCRUAL_RULE;
import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.R_WORK_SCHEDULE;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;

/**
 * Wave B1 rules the leave and time code asks about: which days are working days for a person (work schedule, HCM-039) and how many days a leave type gives them (accrual rules, HCM-033).
 * Both are off until their switch is on and a schedule or rule is entered; with them off the old behaviour (Monday to Friday, flat entitlement) is unchanged. No pattern or entitlement is built in (A-21).
 */
final class B1Schedule {
    private B1Schedule() {}

    /** Whether the weekday of the date is a working day of the person, before holidays and leave. */
    static boolean worksOn(HcmCore core, Doc employee, LocalDate d) {
        Doc sch = scheduleOf(core, employee);
        if (sch == null) return d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY;
        String dow = d.getDayOfWeek().name().substring(0, 3);
        if (HcmCore.csv(Data.str(sch.data(), "weekdays").toUpperCase(Locale.ROOT)).contains(dow)) return true;
        if (d.getDayOfWeek() == DayOfWeek.SATURDAY) {
            int nth = (d.getDayOfMonth() - 1) / 7 + 1;   // the first Saturday of the month is 1
            return HcmCore.csv(Data.str(sch.data(), "saturdays")).contains(String.valueOf(nth));
        }
        return false;
    }

    private static Doc scheduleOf(HcmCore core, Doc employee) {
        if (employee == null || !core.config().bool(HcmB1Config.SCHEDULES, null)) return null;
        String code = Data.str(employee.data(), "workSchedule");
        return code == null ? null : core.ref(R_WORK_SCHEDULE, code).orElse(null);
    }

    /** Whole months of service of the person at the date (from the first stint's joining date). */
    static long tenureMonths(Doc employee, LocalDate asOf) {
        String j = Data.str(employee.data(), "originalJoiningDate") != null ? Data.str(employee.data(), "originalJoiningDate") : Data.str(employee.data(), "joiningDate");
        return j == null ? 0 : Math.max(0, ChronoUnit.MONTHS.between(LocalDate.parse(j), asOf));
    }

    /** The annual days an accrual rule gives the person for the leave type as of the date, or null when no rule applies (the type's flat entitlement then stands). 0 while the waiting period runs. */
    static Long annualDaysByRule(HcmCore core, Doc leaveType, Doc employee, LocalDate asOf) {
        if (employee == null || !core.config().bool(HcmB1Config.ACCRUAL_RULES, null)) return null;
        long months = tenureMonths(employee, asOf);
        String grade = Data.str(employee.data(), "grade");
        Doc best = null;
        for (Doc r : core.refs(R_ACCRUAL_RULE)) {
            if (!leaveType.number().equals(Data.str(r.data(), "leaveType"))) continue;
            long min = Data.lng(r.data(), "minTenureMonths");
            Long max = r.data().get("maxTenureMonths") == null ? null : Data.lng(r.data(), "maxTenureMonths");
            String g = Data.str(r.data(), "grade");
            if (months < min || (max != null && months > max) || (g != null && !g.equals(grade))) continue;
            if (best == null || rank(r) > rank(best)) best = r;
        }
        if (best == null) return null;
        long waiting = best.data().get("waitingMonths") == null ? 0 : Data.lng(best.data(), "waitingMonths");
        return months < waiting ? 0L : Data.lng(best.data(), "annualDays");
    }

    /** The more specific rule wins: a grade rule over a general one, then the later tenure band. */
    private static long rank(Doc r) { return (Data.str(r.data(), "grade") != null ? 1_000_000L : 0) + Data.lng(r.data(), "minTenureMonths"); }

    static List<String> unused() { return List.of(); }
}
