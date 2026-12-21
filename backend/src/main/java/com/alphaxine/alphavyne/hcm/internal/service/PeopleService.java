package com.alphaxine.alphavyne.hcm.internal.service;

import com.alphaxine.alphavyne.hcm.api.HcmDocTypes;
import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.co.api.CostRateApi;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.config.api.ConfigApi;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Employees, leave and timesheets. Leave days are Monday to Friday minus the holidays in configuration (no holiday calendar or weekend rule of any country is built in).
 * Nobody can decide their own request: the employee record names the login the person uses.
 */
@Service
public class PeopleService implements KindService {
    private final HcmCore core;
    private final OrgDirectory org;
    private final ConfigApi config;

    public PeopleService(HcmCore core, OrgDirectory org) { this.core = core; this.org = org; this.config = core.config(); }

    RecordStore store() { return core.store(); }

    private Doc employee(String number) { return core.employee(number); }

    private static LocalDate date(String s) {
        try { return LocalDate.parse(s); } catch (DateTimeParseException | NullPointerException e) { throw new PlatformException.Invalid("Dates look like 2026-11-30."); }
    }

    @Override public Set<String> kinds() { return Set.of(HcmDocTypes.EMPLOYEE, HcmDocTypes.LEAVE, HcmDocTypes.TIMESHEET); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case HcmDocTypes.EMPLOYEE -> employeeBeforeSave(d, by, creating);
            case HcmDocTypes.LEAVE -> leaveBeforeSave(d, by);
            default -> timesheetBeforeSave(d, by);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (d.kind()) {
            case HcmDocTypes.EMPLOYEE -> switch (action) {
                case "changejob" -> employeeChangeJob(d, p, by);
                case "confirm" -> confirm(d, p, by);
                case "extendprobation" -> extendProbation(d, p, by);
                default -> employeeTerminate(d, p, by);
            };
            case HcmDocTypes.LEAVE -> leaveTransition(d, action, p, by);
            default -> timesheetTransition(d, action, p, by);
        };
    }

    // ---- employee --------------------------------------------------------------------------------------------------------------------------

    public Doc employeeBeforeSave(Doc d, Principal by, boolean creating) {
        d = employeeValidate(d, creating);
        if (creating) {
            history(d.number(), core.today().toString(), "HIRE", "Joined " + Data.str(d.data(), "position") + " in cost centre " + Data.str(d.data(), "costCentre"), by.username());
        } else {
            Map<String, Object> old = oldData(d);
            List<String> changes = new ArrayList<>();
            Map<String, Object> structured = new LinkedHashMap<>();
            for (String k : TRACKED) if (!java.util.Objects.equals(Data.str(old, k), Data.str(d.data(), k))) { changes.add(k + ": " + Data.str(old, k) + " to " + Data.str(d.data(), k)); structured.put(k, change(Data.str(old, k), Data.str(d.data(), k))); }
            String a0 = Data.str(old, "siteAccess"), a1 = Data.str(d.data(), "siteAccess");
            if (a1 != null && !a1.equals(a0) && List.of("REQUESTED", "REVOKED").contains(a1)) core.dispatch("ACCESS_CONTROL", "Site access " + a1 + " for " + d.number(), Data.str(d.data(), "name") + ", " + Data.str(d.data(), "employmentType"), "site access", HcmDocTypes.EMPLOYEE, d.number(), by.username());
            if (!changes.isEmpty()) history(d.number(), core.today().toString(), changes.size() == 1 && changes.get(0).startsWith("manager") ? "MANAGER_CHANGE" : "OTHER", String.join("; ", changes), by.username(), structured);
        }
        return d;
    }

    Doc employeeValidate(Doc d, boolean creating) {   // returns the document with the parsed country data added
        List<String> errors = new ArrayList<>();
        String type = Data.str(d.data(), "employmentType");
        String cEnd = Data.str(d.data(), "contractEnd");
        if (!"PERMANENT".equals(type) && cEnd == null) errors.add("Contract and contingent workers need a contract end date.");
        if (cEnd != null && date(cEnd).isBefore(date(Data.str(d.data(), "joiningDate")))) errors.add("The contract ends before the joining date.");
        String posCode = Data.str(d.data(), "positionCode");
        if (posCode != null) {
            Doc pos = store().find(HcmDocTypes.POSITION, posCode).orElse(null);
            if (pos == null || !"ACTIVE".equals(pos.status())) errors.add("Position " + posCode + " is not an active position.");
            else if (core.incumbents(posCode, d.number()) >= Data.lng(pos.data(), "headcount") && (creating || !posCode.equals(Data.str(oldData(d), "positionCode"))))
                errors.add("Position " + posCode + " is full: " + Data.lng(pos.data(), "headcount") + " approved, " + core.incumbents(posCode, d.number()) + " filled.");
        }
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        String mgr = Data.str(d.data(), "manager");
        if (mgr != null) {
            Set<String> seen = new HashSet<>();
            String cur = mgr;
            while (cur != null) {
                if (cur.equals(d.number()) || !seen.add(cur)) { errors.add("The reporting line would contain a cycle."); break; }
                Optional<Doc> m = store().find(HcmDocTypes.EMPLOYEE, cur);
                if (m.isEmpty()) { errors.add("Manager " + cur + " does not exist."); break; }
                if (cur.equals(mgr) && !"ACTIVE".equals(m.get().status())) { errors.add("Manager " + cur + " has left the company."); break; }
                cur = Data.str(m.get().data(), "manager");
            }
        }
        LocalDate joined = date(Data.str(d.data(), "joiningDate"));
        String pe = Data.str(d.data(), "probationEnd");
        if (pe != null && date(pe).isBefore(joined)) errors.add("The probation end date is before the joining date.");
        if (pe == null && creating && "PERMANENT".equals(type) && config.number(HcmModuleConfig.Keys.PROBATION_MONTHS, null) > 0)   // HCM-123: only when the customer has set a probation length
            d = d.put("probationEnd", joined.plusMonths(config.number(HcmModuleConfig.Keys.PROBATION_MONTHS, null)).toString());
        if (d.data().get("noticeDays") != null && Data.lng(d.data(), "noticeDays") < 0) errors.add("The notice period cannot be negative.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return CountryData.validate(core, d);
    }

    private Map<String, Object> oldData(Doc d) { return store().find(HcmDocTypes.EMPLOYEE, d.number()).map(Doc::data).orElse(Map.of()); }

    /** The employee fields whose change is kept in the job history, with what they were (HCM-002: lets the data be shown as of a date). */
    static final String[] TRACKED = {"position", "grade", "costCentre", "manager", "positionCode", "department", "orgUnit", "jobCode"};

    static Map<String, Object> change(String from, String to) { return Data.mapOf("from", from == null ? "" : from, "to", to == null ? "" : to); }

    void history(String employee, String effective, String type, String summary, String actor) { history(employee, effective, type, summary, actor, null); }

    /** @param changes field to {from, to}; written with the entry so a later as-of query can step back through it (entries written before wave B1 have none). */
    void history(String employee, String effective, String type, String summary, String actor, Map<String, Object> changes) {
        Map<String, Object> m = Data.mapOf("employee", employee, "effectiveDate", effective, "changeType", type, "summary", summary);
        if (changes != null && !changes.isEmpty()) m.put("changes", changes);
        core.insert(HcmDocTypes.JOBHISTORY, "RECORDED", null, m, actor);
    }

    /** Transfer, promotion or manager change with an effective date: updates the employee and writes the job history. */
    public Doc employeeChangeJob(Doc d, Map<String, Object> p, Principal by) {
        LocalDate eff = date(Data.str(p, "effectiveDate"));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<String> changes = new ArrayList<>();
        Map<String, Object> structured = new LinkedHashMap<>();
        for (String k : new String[] {"positionCode", "position", "grade", "costCentre", "manager", "orgUnit", "jobCode"}) {
            String v = Data.str(p, k);
            if (v != null && !v.equals(Data.str(m, k))) { changes.add(k + ": " + Data.str(m, k) + " to " + v); structured.put(k, change(Data.str(m, k), v)); m.put(k, v); }
        }
        if (changes.isEmpty()) throw new PlatformException.Invalid("Nothing changes: give a new position, cost centre or manager.");
        if (eff.isBefore(date(Data.str(d.data(), "joiningDate")))) throw new PlatformException.Invalid("The effective date is before the joining date.");
        Doc changed = employeeValidate(d.withData(m), false);
        history(d.number(), eff.toString(), Data.str(p, "changeType"), String.join("; ", changes) + (Data.str(p, "reason") == null ? "" : " (" + Data.str(p, "reason") + ")"), by.username(), structured);
        return changed;
    }

    /** HCM-123: confirmation after probation: stamps the date and writes the job history. */
    Doc confirm(Doc d, Map<String, Object> p, Principal by) {
        LocalDate eff = date(Data.str(p, "effectiveDate"));
        if (Data.str(d.data(), "confirmationDate") != null) throw new PlatformException.Conflict(d.number() + " was already confirmed on " + Data.str(d.data(), "confirmationDate") + ".");
        if (eff.isBefore(date(Data.str(d.data(), "joiningDate")))) throw new PlatformException.Invalid("The confirmation date is before the joining date.");
        history(d.number(), eff.toString(), "CONFIRMATION", "Employment confirmed" + (Data.str(p, "note") == null ? "" : ": " + Data.str(p, "note")), by.username());
        return d.put("confirmationDate", eff.toString());
    }

    Doc extendProbation(Doc d, Map<String, Object> p, Principal by) {
        LocalDate end = date(Data.str(p, "newEnd"));
        if (Data.str(d.data(), "confirmationDate") != null) throw new PlatformException.Conflict(d.number() + " is already confirmed.");
        String cur = Data.str(d.data(), "probationEnd");
        if (cur != null && !end.isAfter(date(cur))) throw new PlatformException.Invalid("The new probation end date must be later than the current one (" + cur + ").");
        history(d.number(), core.today().toString(), "PROBATION_EXTENDED", "Probation extended to " + end + ": " + Data.str(p, "reason"), by.username());
        return d.put("probationEnd", end.toString());
    }

    public Doc employeeTerminate(Doc d, Map<String, Object> p, Principal by) {
        LocalDate last = date(Data.str(p, "lastDay"));
        if (last.isBefore(LocalDate.parse(Data.str(d.data(), "joiningDate")))) throw new PlatformException.Invalid("The last working day is before the joining date.");
        long reports = store().list(RecordStore.Query.of(HcmDocTypes.EMPLOYEE).status("ACTIVE").data("manager", d.number()).limit(500)).size();
        if (reports > 0) throw new PlatformException.Conflict(d.number() + " still has " + reports + " active direct report(s); give them a new manager first.");
        history(d.number(), last.toString(), "TERMINATION", "Employment ended" + (Data.str(p, "reason") == null ? "" : ": " + Data.str(p, "reason")), by.username());
        Doc out = d.put("lastDay", last.toString()).put("terminationReason", Data.str(p, "reason") == null ? "" : Data.str(p, "reason"));
        String access = Data.str(d.data(), "siteAccess");
        if ("GRANTED".equals(access) || "REQUESTED".equals(access)) {
            core.dispatch("ACCESS_CONTROL", "Site access REVOKED for " + d.number(), "Employment ended on " + last, "site access", HcmDocTypes.EMPLOYEE, d.number(), by.username());
            return out.put("siteAccess", "REVOKED");
        }
        return out;
    }

    // ---- leave -----------------------------------------------------------------------------------------------------------------------------

    /** Holidays: the active HOLIDAY records plus, for compatibility, the legacy setting hcm.leave.holidays. Nothing is built in. */
    Set<LocalDate> holidays() {
        Set<LocalDate> out = new HashSet<>();
        for (Doc h : store().list(RecordStore.Query.of("ref." + HcmDocTypes.HOLIDAY).status("ACTIVE").limit(5000))) {
            String d = Data.str(h.data(), "date");
            if (d != null && !d.isBlank() && !Data.bool(h.data(), "optional")) out.add(date(d));   // HCM-038: an optional (restricted) holiday is a working day for leave counting
        }
        String s = config.string(HcmModuleConfig.Keys.HOLIDAYS, null);
        if (s != null) for (String t : s.split(",")) if (!t.isBlank()) out.add(date(t.trim()));
        return out;
    }

    private com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar calendar;

    /** Optional (HCM calendar adoption, hcm.calendar.code): the shared calendar. */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setCalendar(com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar calendar) { this.calendar = calendar; }

    public PeopleService withCalendar(com.alphaxine.alphavyne.platform.calendar.api.HolidayCalendar calendar) { this.calendar = calendar; return this; }

    /** Holidays for counting between two dates: HCM's own list, or the shared calendar named by hcm.calendar.code (fails closed when it is named but unavailable). */
    public Set<LocalDate> holidays(LocalDate from, LocalDate to) {
        String code = config.string(com.alphaxine.alphavyne.hcm.internal.config.HcmW2Config.CALENDAR, null);
        if (code == null || code.isBlank()) return holidays();
        if (calendar == null) throw new PlatformException.Conflict("hcm.calendar.code names the shared calendar " + code + " but the calendar module is not available.");
        return calendar.holidayDates(code.trim(), from, to);
    }

    /** The working week is Monday to Friday minus the configured holidays; no country's weekend or calendar is built in. */
    long workingDays(LocalDate from, LocalDate to) { return workingDays(from, to, null); }

    /** As {@link #workingDays(LocalDate, LocalDate)} for one person: with hcm.schedule.enabled and a work schedule on the employee (HCM-039) the schedule says which weekdays work. */
    public long workingDays(LocalDate from, LocalDate to, Doc employee) {
        Set<LocalDate> hol = holidays(from, to);
        long n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (B1Schedule.worksOn(core, employee, d) && !hol.contains(d)) n++;
        return n;
    }

    /** Whether the date is a working day for the person (schedule and holidays). */
    public boolean isWorkingDay(LocalDate d, Doc employee) { return B1Schedule.worksOn(core, employee, d) && !holidays(d, d).contains(d); }

    private Optional<Doc> leaveType(String code) { return store().find("ref." + HcmDocTypes.LEAVE_TYPE, code).filter(t -> "ACTIVE".equals(t.status())); }

    /** People can raise requests only for themselves; holders of the decide permission (managers, HR) may raise them for others. */
    void ownOrDecider(Doc emp, Principal by, String decidePermission) {
        if (!by.username().equals(Data.str(emp.data(), "userName")) && !by.has(decidePermission)) throw new PlatformException.Forbidden("You can only raise this for yourself.");
    }

    public Doc leaveBeforeSave(Doc d, Principal by) {
        List<String> errors = new ArrayList<>();
        Doc emp = employee(Data.str(d.data(), "employee"));
        ownOrDecider(emp, by, HcmDocTypes.P_LEAVE_DECIDE);
        if (!"ACTIVE".equals(emp.status())) errors.add("Employee " + emp.number() + " has left the company.");
        LocalDate from = date(Data.str(d.data(), "fromDate")), to = date(Data.str(d.data(), "toDate"));
        if (to.isBefore(from)) errors.add("The last day is before the first day.");
        if (from.getYear() != to.getYear()) errors.add("Split a request that runs over a year end into two requests.");
        if (leaveType(Data.str(d.data(), "leaveType")).isEmpty()) errors.add("Leave type " + Data.str(d.data(), "leaveType") + " is not an active leave type.");
        long days = errors.isEmpty() ? workingDays(from, to, emp) : 0;
        if (errors.isEmpty() && days == 0) errors.add("The period contains no working days.");
        String part = Data.str(d.data(), "dayPart");
        boolean hourly = "HOURS".equals(part);
        long minutes = hourly ? Data.lng(d.data(), "minutes") : 0;
        if (hourly) {   // HCM-037: hourly leave is minutes on one working day; the balance is charged in half days (see usage)
            long dayMin = Math.max(1, config.number(HcmModuleConfig.Keys.HOURS_PER_DAY, null)) * 60;
            if (!config.bool(HcmModuleConfig.Keys.HOURLY, null)) errors.add("Hourly leave is not switched on (hcm.leave.hourly_enabled).");
            else if (!from.equals(to)) errors.add("Hourly leave is on a single day: the first and last day must be the same.");
            if (minutes < 15 || minutes >= dayMin) errors.add("Hourly leave is 15 minutes up to less than a full day (" + dayMin + " minutes); use a whole day or a half day instead.");
        }
        boolean half = part != null && !"FULL".equals(part) && !hourly;
        if (half) {   // HCM-037: a half day is one working day taken as a first or second half; off by default (hcm.leave.half_day_enabled)
            if (!config.bool(HcmModuleConfig.Keys.HALF_DAY, null)) errors.add("Half-day leave is not switched on (hcm.leave.half_day_enabled).");
            else if (!from.equals(to)) errors.add("A half day is a single day: the first and last day must be the same.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("days", days);
        // an hourly request carries the half days it is rounded up to for calendars and the timesheet cross-check; the balance uses the exact minutes (usage)
        m.put("halfDays", hourly ? Math.max(1, ceilDiv(minutes * 2, halfDayMinutes() * 2)) : half ? 1L : days * 2);
        return d.withData(m);
    }

    static long ceilDiv(long a, long b) { return (a + b - 1) / b; }

    /** Minutes in half a standard working day (HCM-037). */
    long halfDayMinutes() { return Math.max(1, config.number(HcmModuleConfig.Keys.HOURS_PER_DAY, null)) * 30; }

    /** Half days an hourly request adds to the balance, given the person's other approved and waiting hourly leave of the type and year (HCM-037). */
    long hourlyWant(String employee, String type, int year, String exceptNumber, long minutes) {
        long takenMin = 0, pendingMin = 0, h = halfDayMinutes();
        for (Doc r : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE).data("employee", employee).limit(5000))) {
            if (r.number().equals(exceptNumber) || !hourlyRequest(r.data()) || !type.equals(Data.str(r.data(), "leaveType")) || LocalDate.parse(Data.str(r.data(), "fromDate")).getYear() != year) continue;
            if ("APPROVED".equals(r.status())) takenMin += Data.lng(r.data(), "minutes"); else if ("SUBMITTED".equals(r.status())) pendingMin += Data.lng(r.data(), "minutes");
        }
        return Math.max(0, ceilDiv(takenMin + pendingMin + minutes, h) - ceilDiv(takenMin, h) - ceilDiv(pendingMin, h));
    }

    private static boolean hourlyRequest(Map<String, Object> data) { return "HOURS".equals(Data.str(data, "dayPart")); }

    /** Half-day units of a leave request (HCM-037): a request saved before half days existed has none and counts twice its whole days. */
    static long halfDaysOf(Map<String, Object> data) { return data.get("halfDays") != null ? Data.lng(data, "halfDays") : Data.lng(data, "days") * 2; }

    /** Whole days as a long when even, else a decimal text (1.5): with no half-day leave every figure keeps its old long type. */
    static Object dayText(long half) { return half % 2 == 0 ? (Object) (half / 2) : (Object) (half / 2 + ".5"); }

    /** Half-day units taken (approved) and waiting (submitted) by the employee in the year, plus applied balance adjustments of the type and year in [2] (HCM-035). */
    long[] usage(String employee, String type, int year, String exceptNumber) {
        long taken = 0, pending = 0, takenMin = 0, pendingMin = 0;
        for (Doc r : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE).data("employee", employee).limit(5000))) {
            if (r.number().equals(exceptNumber) || !type.equals(Data.str(r.data(), "leaveType")) || LocalDate.parse(Data.str(r.data(), "fromDate")).getYear() != year) continue;
            if (hourlyRequest(r.data())) { if ("APPROVED".equals(r.status())) takenMin += Data.lng(r.data(), "minutes"); else if ("SUBMITTED".equals(r.status())) pendingMin += Data.lng(r.data(), "minutes"); continue; }
            if ("APPROVED".equals(r.status())) taken += halfDaysOf(r.data()); else if ("SUBMITTED".equals(r.status())) pending += halfDaysOf(r.data());
        }
        taken += ceilDiv(takenMin, halfDayMinutes());   // hourly leave: rounded up to half days once over the year, not per request (HCM-037)
        pending += ceilDiv(pendingMin, halfDayMinutes());
        long adj = 0;
        for (Doc a : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE_ADJUSTMENT).status("APPLIED").data("employee", employee).limit(5000)))
            if (type.equals(Data.str(a.data(), "leaveType")) && Data.lng(a.data(), "year") == year) adj += Data.lng(a.data(), "halfDays");
        return new long[] {taken, pending, adj};
    }

    public Doc leaveTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        Doc emp = employee(Data.str(d.data(), "employee"));
        switch (action) {
            case "submit": {
                LocalDate from = LocalDate.parse(Data.str(d.data(), "fromDate")), to = LocalDate.parse(Data.str(d.data(), "toDate"));
                for (Doc o : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE).data("employee", emp.number()).limit(5000)))
                    if (!o.number().equals(d.number()) && List.of("SUBMITTED", "APPROVED").contains(o.status()) && !LocalDate.parse(Data.str(o.data(), "fromDate")).isAfter(to) && !LocalDate.parse(Data.str(o.data(), "toDate")).isBefore(from))
                        throw new PlatformException.Invalid("The period overlaps " + o.number() + " (" + o.status() + ").");
                Doc lt = leaveType(Data.str(d.data(), "leaveType")).orElseThrow(() -> new PlatformException.Invalid("Leave type is not active."));
                SpecialLeave.check(core, lt, emp, d);   // HCM-041: eligibility rules of statutory and special leave types (off by default)
                if (lt.data().get("annualDays") != null) {
                    long[] u = usage(emp.number(), lt.number(), from.getYear(), d.number());
                    long entitled = entitledAsOf(lt, from.getYear(), from, emp), carried = carriedUsable(lt, emp, from.getYear(), from, d.number());
                    long avail = (entitled + carried) * 2 + u[2] - u[0] - u[1], want = hourlyRequest(d.data()) ? hourlyWant(emp.number(), lt.number(), from.getYear(), d.number(), Data.lng(d.data(), "minutes")) : halfDaysOf(d.data());
                    if (want > avail) throw new PlatformException.Invalid("Balance of " + lt.number() + " in " + from.getYear() + ": " + entitled + " accrued by " + from + (carried > 0 ? " plus " + carried + " carried over" : "") + (u[2] != 0 ? ", adjusted by " + dayText(u[2]) : "") + ", " + dayText(u[0]) + " taken, " + dayText(u[1]) + " waiting for approval; " + dayText(want) + " requested.");
                }
                return d;
            }
            case "approve": case "reject":
                if (by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("You cannot decide your own leave request.");
                return d.put("decidedBy", by.username()).put("decisionReason", Data.str(p, "reason") == null ? "" : Data.str(p, "reason"));
            case "cancel":
                if ("APPROVED".equals(d.status()) && !LocalDate.parse(Data.str(d.data(), "fromDate")).isAfter(LocalDate.now())) throw new PlatformException.Conflict("Leave that has started cannot be cancelled here.");
                return d;
            default: return d;
        }
    }

    /** Days available to the type in the year as of a date: the whole year for UPFRONT (default), one twelfth per month elapsed (rounded down) for MONTHLY.
     *  With the type's proRata flag on, only the months from the employee's joining month count (the joining month whole, rounded down); a joiner after the year has nothing in it. */
    long entitledAsOf(Doc leaveType, int year, LocalDate asOf, Doc employee) {
        long annual = Data.lng(leaveType.data(), "annualDays");
        Long ruled = B1Schedule.annualDaysByRule(core, leaveType, employee, asOf.getYear() == year ? asOf : LocalDate.of(year, 12, 31));   // HCM-033: tenure and grade rules, when switched on
        if (ruled != null) annual = ruled;
        int firstMonth = 1;
        if (proRata(leaveType) && employee != null && Data.str(employee.data(), "joiningDate") != null) {
            LocalDate join = LocalDate.parse(Data.str(employee.data(), "joiningDate"));
            if (join.getYear() > year) return 0;
            if (join.getYear() == year) firstMonth = join.getMonthValue();
        }
        int lastMonth = "MONTHLY".equals(Data.str(leaveType.data(), "accrual")) ? (asOf.getYear() < year ? 0 : asOf.getYear() > year ? 12 : asOf.getMonthValue()) : 12;
        int months = Math.max(0, lastMonth - firstMonth + 1);
        return firstMonth == 1 && lastMonth == 12 ? annual : annual * months / 12;
    }

    /** A-742: the leave type's own Pro-rata field when set, else the configured policy default (pilot: on). */
    boolean proRata(Doc leaveType) {
        Object own = leaveType.data().get("proRata");
        return own != null ? Boolean.TRUE.equals(own) : config.bool(HcmModuleConfig.Keys.LEAVE_PRO_RATA, null);
    }

    /** A-742: the month of the new year at the end of which carried days lapse: the type's own value when set, else the configured default (pilot: 3, i.e. 31 March); 0 = never. */
    long carryExpiryMonth(Doc leaveType) {
        return leaveType.data().get("carryOverExpiryMonths") != null ? Data.lng(leaveType.data(), "carryOverExpiryMonths") : config.number(HcmModuleConfig.Keys.LEAVE_CARRY_EXPIRY_MONTHS, null);
    }

    /** Unused days of the previous year's entitlement, up to the type's carry-over limit (days carried from two years back lapse). */
    long carryIn(Doc leaveType, Doc employee, int year) {
        long cap = Data.lng(leaveType.data(), "carryOverDays");
        if (cap <= 0 || leaveType.data().get("annualDays") == null) return 0;
        long[] u = usage(employee.number(), leaveType.number(), year - 1, null);
        return Math.min(cap, Math.max(0, (entitledAsOf(leaveType, year - 1, LocalDate.of(year - 1, 12, 31), employee) * 2 + u[2] - u[0] - u[1]) / 2));
    }

    /** Carried days a request starting on {@code asOf} can still use. If the type lets carried days lapse after a month of the new year, a request starting later can use only
     *  the carried days that earlier requests of the year have already consumed (those still count against the balance), never the unused rest. */
    long carriedUsable(Doc leaveType, Doc employee, int year, LocalDate asOf, String exceptNumber) {
        long carried = carryIn(leaveType, employee, year), months = carryExpiryMonth(leaveType);
        if (carried == 0 || months < 1 || months > 12) return carried;
        LocalDate expiry = LocalDate.of(year, (int) months, 1).with(java.time.temporal.TemporalAdjusters.lastDayOfMonth());
        if (!asOf.isAfter(expiry)) return carried;
        long usedByExpiry = 0;
        for (Doc r : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE).data("employee", employee.number()).limit(5000))) {
            if (r.number().equals(exceptNumber) || !leaveType.number().equals(Data.str(r.data(), "leaveType")) || !List.of("APPROVED", "SUBMITTED").contains(r.status())) continue;
            LocalDate f = LocalDate.parse(Data.str(r.data(), "fromDate"));
            if (f.getYear() == year && !f.isAfter(expiry)) usedByExpiry += halfDaysOf(r.data());
        }
        return Math.min(carried, (usedByExpiry + 1) / 2);
    }

    public Map<String, Object> leaveBalance(String employee, int year) { return leaveBalance(employee, year, false); }

    /** @param statutory true for a statutory report: DEMO leave types (the demo seed) are left out. Every row says whether it is a demo record. */
    public Map<String, Object> leaveBalance(String employee, int year, boolean statutory) {
        Doc emp = employee(employee);
        List<Object> rows = new ArrayList<>();
        for (Doc t : store().list(RecordStore.Query.of("ref." + HcmDocTypes.LEAVE_TYPE).status("ACTIVE").limit(200))) {
            boolean demo = Boolean.TRUE.equals(t.data().get("demo"));
            if (statutory && demo) continue;
            long[] u = usage(employee, t.number(), year, null);
            Object ent = t.data().get("annualDays");
            LocalDate asOf = core.today();
            long accrued = ent == null ? 0 : entitledAsOf(t, year, asOf, emp), carriedAll = ent == null ? 0 : carryIn(t, emp, year), carried = ent == null ? 0 : carriedUsable(t, emp, year, asOf, null);
            rows.add(Data.mapOf("leaveType", t.number(), "name", Data.str(t.data(), "name"), "demo", demo, "entitled", ent == null ? "unlimited" : String.valueOf(entitledAsOf(t, year, LocalDate.of(year, 12, 31), emp)), "accrued", ent == null ? "unlimited" : String.valueOf(accrued),
                    "carriedIn", carried, "carriedExpired", carriedAll - carried, "taken", dayText(u[0]), "pending", dayText(u[1]), "adjusted", dayText(u[2]),
                    "available", ent == null ? "unlimited" : String.valueOf(dayText((accrued + carried) * 2 + u[2] - u[0] - u[1]))));
        }
        return Data.mapOf("employee", employee, "year", (long) year, "statutory", statutory, "rows", rows);
    }

    // ---- timesheet -------------------------------------------------------------------------------------------------------------------------

    public Doc timesheetBeforeSave(Doc d, Principal by) {
        List<String> errors = new ArrayList<>();
        Doc emp = employee(Data.str(d.data(), "employee"));
        ownOrDecider(emp, by, HcmDocTypes.P_TS_DECIDE);
        if (!"ACTIVE".equals(emp.status())) errors.add("Employee " + emp.number() + " has left the company.");
        LocalDate week = date(Data.str(d.data(), "weekStart"));
        if (week.getDayOfWeek() != DayOfWeek.MONDAY) errors.add("A timesheet week starts on a Monday.");
        long max = config.number(HcmModuleConfig.Keys.MAX_DAILY_HOURS, null) * 1000;
        Map<LocalDate, Long> perDay = new HashMap<>();
        int i = 0;
        long billableMilli = 0;
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            i++;
            LocalDate day = date(Data.str(l, "date"));
            if (day.isBefore(week) || day.isAfter(week.plusDays(6))) errors.add("Line " + i + ": " + day + " is outside the week of " + week + ".");
            long h = Qty.milli(l.get("hours"));
            if (h <= 0) errors.add("Line " + i + ": hours must be positive.");
            l.put("hoursMilli", h);
            String at = Data.str(l, "activityType");
            Doc type = at == null ? null : core.ref(HcmDocTypes.R_ACTIVITY_TYPE, at).orElse(null);
            if (at != null && type == null) errors.add("Line " + i + ": activity type " + at + " is not an active activity type.");
            if (config.bool(HcmModuleConfig.Keys.TS_BILLABLE_REQUIRED, null) && (at == null || (l.get("billable") == null && type != null && type.data().get("billable") == null)))
                errors.add("Line " + i + ": an activity type is required (hcm.timesheet.billable_required).");
            Object bl = l.get("billable") != null ? l.get("billable") : type == null ? null : type.data().get("billable");
            boolean billable = Boolean.TRUE.equals(bl) || "true".equalsIgnoreCase(String.valueOf(bl));
            if (bl != null) l.put("billable", billable);   // HCM-047: stamped on the line so a later change of the activity type does not alter an approved sheet. Left unset when neither the line nor the activity type says: the billing run (A-1341, ps) then falls back to the utilisation rules instead of reading "not billable"
            if (billable) billableMilli += h;
            perDay.merge(day, h, Long::sum);
        }
        perDay.forEach((k, v) -> { if (v > max) errors.add(k + ": " + Qty.text(v) + " hours is more than the daily limit of " + Qty.text(max) + " (data-integrity guard, configuration " + HcmModuleConfig.Keys.MAX_DAILY_HOURS + ")."); });
        for (Doc o : store().list(RecordStore.Query.of(HcmDocTypes.TIMESHEET).data("employee", emp.number()).limit(2000)))
            if (!o.number().equals(d.number()) && Data.str(o.data(), "weekStart").equals(week.toString()) && !"REJECTED".equals(o.status())) errors.add("Timesheet " + o.number() + " already covers the week of " + week + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines); m.put("totalHoursMilli", lines.stream().mapToLong(l -> Data.lng(l, "hoursMilli")).sum()); m.put("billableHoursMilli", billableMilli);
        return d.withData(m);
    }

    public Doc timesheetTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        Doc emp = employee(Data.str(d.data(), "employee"));
        if ("submit".equals(action) && Data.lines(d.data()).isEmpty()) throw new PlatformException.Invalid("Record at least one line before submitting.");
        if ("submit".equals(action) && d.data().containsKey("pmApprovals")) { Map<String, Object> m = new LinkedHashMap<>(d.data()); m.remove("pmApprovals"); d = d.withData(m); }   // a resubmitted sheet is approved again
        if (("approve".equals(action) || "reject".equals(action)) && by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("You cannot decide your own timesheet.");
        if ("pmapprove".equals(action) || "pmreject".equals(action)) return projectManagerDecision(d, emp, action, p, by);
        if ("approve".equals(action) && config.bool(HcmModuleConfig.Keys.TS_PM_APPROVAL, null)) {
            List<String> open = new ArrayList<>(projectsOf(d));
            open.removeAll(pmApproved(d));
            if (!open.isEmpty()) throw new PlatformException.Invalid("The project manager of " + String.join(", ", open) + " has not approved the hours booked to it (hcm.timesheet.project_manager_approval).");
        }
        if ("approve".equals(action)) {
            // WP-04: while the margin basis is HOURS the approved hours are valued at the cost rate of the employee's grade, so a person without a grade cannot have hours approved: the
            // alternative is a project margin that silently leaves their hours out. The grade is stamped on the timesheet so later changes of the employee do not alter an approved sheet.
            String grade = Data.str(emp.data(), "grade");
            if (CostRateApi.hoursBasis(config)) {
                if (grade == null || grade.isBlank()) throw new PlatformException.Invalid("Employee " + emp.number() + " has no grade, so the hours of timesheet " + d.number() + " cannot be costed. Set the grade on the employee (it must match a cost rate under Admin Console, Controlling, Cost rates) and approve again.");
                return d.put("decidedBy", by.username()).put("gradeAtApproval", grade.trim());
            }
            return d.put("decidedBy", by.username());
        }
        return "reject".equals(action) ? d.put("decidedBy", by.username()) : d;
    }

    // ---- project manager approval (HCM-046) --------------------------------------------------------------------------------------------

    /** The projects booked on a sheet: the part before the slash of an activity written PJ-nnn/WBS. */
    static List<String> projectsOf(Doc ts) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (Map<String, Object> l : Data.lines(ts.data())) { String a = Data.str(l, "activity"); if (a != null && a.startsWith("PJ-")) out.add(a.contains("/") ? a.substring(0, a.indexOf('/')) : a); }
        return new ArrayList<>(out);
    }

    @SuppressWarnings("unchecked")
    static List<String> pmApproved(Doc ts) {
        List<String> out = new ArrayList<>();
        if (ts.data().get("pmApprovals") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m && m.get("project") != null) out.add(String.valueOf(m.get("project")));
        return out;
    }

    /** The manager named on the PS project (a login or an employee number), read from the PS record store; null when the project or its manager is not recorded. Fail closed: nobody else may decide for the project. */
    String projectManager(String project) {
        try { return core.stores().of("ps").find("PROJECT", project).map(p -> Data.str(p.data(), "manager")).orElse(null); }
        catch (RuntimeException e) { return null; }
    }

    private Doc projectManagerDecision(Doc d, Doc emp, String action, Map<String, Object> p, Principal by) {
        if (!config.bool(HcmModuleConfig.Keys.TS_PM_APPROVAL, null)) throw new PlatformException.Conflict("Project manager approval is not switched on (hcm.timesheet.project_manager_approval).");
        String project = Data.str(p, "project");
        if (!projectsOf(d).contains(project)) throw new PlatformException.Invalid("Timesheet " + d.number() + " has no hours booked to " + project + ".");
        String pm = projectManager(project);
        String myNumber = core.employeeOf(by).map(Doc::number).orElse("");
        if (pm == null || !(pm.equals(by.username()) || pm.equals(myNumber))) throw new PlatformException.Forbidden("Only the project manager of " + project + " decides the hours booked to it" + (pm == null ? " (no project manager is recorded on the project)." : "."));
        if (by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("You cannot decide your own timesheet.");
        if ("pmreject".equals(action)) return d.put("decidedBy", by.username());
        List<Object> list = new ArrayList<>(d.data().get("pmApprovals") instanceof List<?> l ? l : List.of());
        if (!pmApproved(d).contains(project)) list.add(Data.mapOf("project", project, "by", by.username(), "at", core.now().toString()));
        return d.put("pmApprovals", list);
    }

    // ---- structure -------------------------------------------------------------------------------------------------------------------------

    /** Reporting structure (managers first, indented by depth) and active headcount per cost centre of a company. */
    public Map<String, Object> orgChart(String company) {
        List<Doc> all = store().list(RecordStore.Query.of(HcmDocTypes.EMPLOYEE).status("ACTIVE").limit(50000)).stream().filter(e -> company.equals(Data.str(e.data(), "companyCode"))).toList();
        Map<String, List<Doc>> kids = new TreeMap<>();
        Set<String> numbers = new HashSet<>();
        all.forEach(e -> numbers.add(e.number()));
        List<Doc> roots = new ArrayList<>();
        for (Doc e : all) { String m = Data.str(e.data(), "manager"); if (m == null || !numbers.contains(m)) roots.add(e); else kids.computeIfAbsent(m, k -> new ArrayList<>()).add(e); }
        List<Object> rows = new ArrayList<>();
        for (Doc r : roots) walk(r, 0, kids, rows);
        Map<String, Long> byCc = new TreeMap<>();
        all.forEach(e -> byCc.merge(Data.str(e.data(), "costCentre"), 1L, Long::sum));
        List<Object> hc = new ArrayList<>();
        byCc.forEach((k, v) -> hc.add(Data.mapOf("costCentre", k, "headcount", v)));
        return Data.mapOf("company", company, "rows", rows, "headcount", hc, "total", (long) all.size());
    }

    private void walk(Doc e, int depth, Map<String, List<Doc>> kids, List<Object> rows) {
        List<Doc> k = kids.getOrDefault(e.number(), List.of());
        rows.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "position", Data.str(e.data(), "position"), "depth", (long) depth, "reports", (long) k.size(), "costCentre", Data.str(e.data(), "costCentre")));
        for (Doc c : k) if (depth < 30) walk(c, depth + 1, kids, rows);
    }
}
