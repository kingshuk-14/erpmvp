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
            case HcmDocTypes.EMPLOYEE -> "changejob".equals(action) ? employeeChangeJob(d, p, by) : employeeTerminate(d, p, by);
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
            for (String k : new String[] {"position", "grade", "costCentre", "manager", "positionCode"}) if (!java.util.Objects.equals(Data.str(old, k), Data.str(d.data(), k))) changes.add(k + ": " + Data.str(old, k) + " to " + Data.str(d.data(), k));
            String a0 = Data.str(old, "siteAccess"), a1 = Data.str(d.data(), "siteAccess");
            if (a1 != null && !a1.equals(a0) && List.of("REQUESTED", "REVOKED").contains(a1)) core.dispatch("ACCESS_CONTROL", "Site access " + a1 + " for " + d.number(), Data.str(d.data(), "name") + ", " + Data.str(d.data(), "employmentType"), "site access", HcmDocTypes.EMPLOYEE, d.number(), by.username());
            if (!changes.isEmpty()) history(d.number(), core.today().toString(), changes.size() == 1 && changes.get(0).startsWith("manager") ? "MANAGER_CHANGE" : "OTHER", String.join("; ", changes), by.username());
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
        date(Data.str(d.data(), "joiningDate"));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return CountryData.validate(core, d);
    }

    private Map<String, Object> oldData(Doc d) { return store().find(HcmDocTypes.EMPLOYEE, d.number()).map(Doc::data).orElse(Map.of()); }

    void history(String employee, String effective, String type, String summary, String actor) {
        core.insert(HcmDocTypes.JOBHISTORY, "RECORDED", null, Data.mapOf("employee", employee, "effectiveDate", effective, "changeType", type, "summary", summary), actor);
    }

    /** Transfer, promotion or manager change with an effective date: updates the employee and writes the job history. */
    public Doc employeeChangeJob(Doc d, Map<String, Object> p, Principal by) {
        LocalDate eff = date(Data.str(p, "effectiveDate"));
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        List<String> changes = new ArrayList<>();
        for (String k : new String[] {"positionCode", "position", "grade", "costCentre", "manager"}) {
            String v = Data.str(p, k);
            if (v != null && !v.equals(Data.str(m, k))) { changes.add(k + ": " + Data.str(m, k) + " to " + v); m.put(k, v); }
        }
        if (changes.isEmpty()) throw new PlatformException.Invalid("Nothing changes: give a new position, cost centre or manager.");
        if (eff.isBefore(date(Data.str(d.data(), "joiningDate")))) throw new PlatformException.Invalid("The effective date is before the joining date.");
        Doc changed = employeeValidate(d.withData(m), false);
        history(d.number(), eff.toString(), Data.str(p, "changeType"), String.join("; ", changes) + (Data.str(p, "reason") == null ? "" : " (" + Data.str(p, "reason") + ")"), by.username());
        return changed;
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
            if (d != null && !d.isBlank()) out.add(date(d));
        }
        String s = config.string(HcmModuleConfig.Keys.HOLIDAYS, null);
        if (s != null) for (String t : s.split(",")) if (!t.isBlank()) out.add(date(t.trim()));
        return out;
    }

    /** The working week is Monday to Friday minus the configured holidays; no country's weekend or calendar is built in. */
    long workingDays(LocalDate from, LocalDate to) {
        Set<LocalDate> hol = holidays();
        long n = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) if (d.getDayOfWeek() != DayOfWeek.SATURDAY && d.getDayOfWeek() != DayOfWeek.SUNDAY && !hol.contains(d)) n++;
        return n;
    }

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
        long days = errors.isEmpty() ? workingDays(from, to) : 0;
        if (errors.isEmpty() && days == 0) errors.add("The period contains no working days.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("days", days);
        return d.withData(m);
    }

    /** Days of the type taken (approved) and waiting (submitted) by the employee in the year. */
    long[] usage(String employee, String type, int year, String exceptNumber) {
        long taken = 0, pending = 0;
        for (Doc r : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE).data("employee", employee).limit(5000))) {
            if (r.number().equals(exceptNumber) || !type.equals(Data.str(r.data(), "leaveType")) || LocalDate.parse(Data.str(r.data(), "fromDate")).getYear() != year) continue;
            if ("APPROVED".equals(r.status())) taken += Data.lng(r.data(), "days"); else if ("SUBMITTED".equals(r.status())) pending += Data.lng(r.data(), "days");
        }
        return new long[] {taken, pending};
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
                if (lt.data().get("annualDays") != null) {
                    long[] u = usage(emp.number(), lt.number(), from.getYear(), d.number());
                    long entitled = entitledAsOf(lt, from.getYear(), from, emp), carried = carriedUsable(lt, emp, from.getYear(), from, d.number());
                    long avail = entitled + carried - u[0] - u[1], want = Data.lng(d.data(), "days");
                    if (want > avail) throw new PlatformException.Invalid("Balance of " + lt.number() + " in " + from.getYear() + ": " + entitled + " accrued by " + from + (carried > 0 ? " plus " + carried + " carried over" : "") + ", " + u[0] + " taken, " + u[1] + " waiting for approval; " + want + " requested.");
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
        int firstMonth = 1;
        if (Boolean.TRUE.equals(leaveType.data().get("proRata")) && employee != null && Data.str(employee.data(), "joiningDate") != null) {
            LocalDate join = LocalDate.parse(Data.str(employee.data(), "joiningDate"));
            if (join.getYear() > year) return 0;
            if (join.getYear() == year) firstMonth = join.getMonthValue();
        }
        int lastMonth = "MONTHLY".equals(Data.str(leaveType.data(), "accrual")) ? (asOf.getYear() < year ? 0 : asOf.getYear() > year ? 12 : asOf.getMonthValue()) : 12;
        int months = Math.max(0, lastMonth - firstMonth + 1);
        return firstMonth == 1 && lastMonth == 12 ? annual : annual * months / 12;
    }

    /** Unused days of the previous year's entitlement, up to the type's carry-over limit (days carried from two years back lapse). */
    long carryIn(Doc leaveType, Doc employee, int year) {
        long cap = Data.lng(leaveType.data(), "carryOverDays");
        if (cap <= 0 || leaveType.data().get("annualDays") == null) return 0;
        long[] u = usage(employee.number(), leaveType.number(), year - 1, null);
        return Math.min(cap, Math.max(0, entitledAsOf(leaveType, year - 1, LocalDate.of(year - 1, 12, 31), employee) - u[0] - u[1]));
    }

    /** Carried days a request starting on {@code asOf} can still use. If the type lets carried days lapse after a month of the new year, a request starting later can use only
     *  the carried days that earlier requests of the year have already consumed (those still count against the balance), never the unused rest. */
    long carriedUsable(Doc leaveType, Doc employee, int year, LocalDate asOf, String exceptNumber) {
        long carried = carryIn(leaveType, employee, year), months = Data.lng(leaveType.data(), "carryOverExpiryMonths");
        if (carried == 0 || months < 1 || months > 12) return carried;
        LocalDate expiry = LocalDate.of(year, (int) months, 1).with(java.time.temporal.TemporalAdjusters.lastDayOfMonth());
        if (!asOf.isAfter(expiry)) return carried;
        long usedByExpiry = 0;
        for (Doc r : store().list(RecordStore.Query.of(HcmDocTypes.LEAVE).data("employee", employee.number()).limit(5000))) {
            if (r.number().equals(exceptNumber) || !leaveType.number().equals(Data.str(r.data(), "leaveType")) || !List.of("APPROVED", "SUBMITTED").contains(r.status())) continue;
            LocalDate f = LocalDate.parse(Data.str(r.data(), "fromDate"));
            if (f.getYear() == year && !f.isAfter(expiry)) usedByExpiry += Data.lng(r.data(), "days");
        }
        return Math.min(carried, usedByExpiry);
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
                    "carriedIn", carried, "carriedExpired", carriedAll - carried, "taken", u[0], "pending", u[1], "available", ent == null ? "unlimited" : String.valueOf(accrued + carried - u[0] - u[1])));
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
        List<Map<String, Object>> lines = Data.lines(d.data());
        for (Map<String, Object> l : lines) {
            i++;
            LocalDate day = date(Data.str(l, "date"));
            if (day.isBefore(week) || day.isAfter(week.plusDays(6))) errors.add("Line " + i + ": " + day + " is outside the week of " + week + ".");
            long h = Qty.milli(l.get("hours"));
            if (h <= 0) errors.add("Line " + i + ": hours must be positive.");
            l.put("hoursMilli", h);
            perDay.merge(day, h, Long::sum);
        }
        perDay.forEach((k, v) -> { if (v > max) errors.add(k + ": " + Qty.text(v) + " hours is more than the daily limit of " + Qty.text(max) + " (data-integrity guard, configuration " + HcmModuleConfig.Keys.MAX_DAILY_HOURS + ")."); });
        for (Doc o : store().list(RecordStore.Query.of(HcmDocTypes.TIMESHEET).data("employee", emp.number()).limit(2000)))
            if (!o.number().equals(d.number()) && Data.str(o.data(), "weekStart").equals(week.toString()) && !"REJECTED".equals(o.status())) errors.add("Timesheet " + o.number() + " already covers the week of " + week + ".");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Map<String, Object> m = new LinkedHashMap<>(d.data()); m.put("lines", lines); m.put("totalHoursMilli", lines.stream().mapToLong(l -> Data.lng(l, "hoursMilli")).sum());
        return d.withData(m);
    }

    public Doc timesheetTransition(Doc d, String action, Map<String, Object> p, Principal by) {
        Doc emp = employee(Data.str(d.data(), "employee"));
        if ("submit".equals(action) && Data.lines(d.data()).isEmpty()) throw new PlatformException.Invalid("Record at least one line before submitting.");
        if (("approve".equals(action) || "reject".equals(action)) && by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("You cannot decide your own timesheet.");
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
