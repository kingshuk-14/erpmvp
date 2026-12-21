package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.Qty;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Wave A1 people rules: leave balance adjustments and opening balances (HCM-035), resignation with notice, last working day and exit clearance (HCM-067, 068, 124), the skills register (HCM-084).
 * No statutory value is built in: the notice period comes from the employee record or hcm.notice.default_days, clearance tasks from the configured CLEARANCE_TASK templates.
 */
@Service
public class A1Service implements KindService {
    private final HcmCore core;
    private final PeopleService people;

    public A1Service(HcmCore core, PeopleService people) { this.core = core; this.people = people; }

    @Override public Set<String> kinds() { return Set.of(LEAVE_ADJUSTMENT, RESIGNATION, EMPSKILL); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) { case LEAVE_ADJUSTMENT -> adjustmentSave(d); case RESIGNATION -> resignationSave(d, by, creating); default -> skillSave(d, creating); };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (d.kind()) { case LEAVE_ADJUSTMENT -> adjustmentAct(d, action, by); case RESIGNATION -> resignationAct(d, action, p, by); default -> d; };
    }

    // ---- leave adjustments (HCM-035) -----------------------------------------------------------------------------------------------

    private Doc adjustmentSave(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        if (!"ACTIVE".equals(emp.status())) errors.add("Employee " + emp.number() + " has left the company.");
        if (core.ref(LEAVE_TYPE, Data.str(d.data(), "leaveType")).isEmpty()) errors.add("Leave type " + Data.str(d.data(), "leaveType") + " is not an active leave type.");
        long year = Data.lng(d.data(), "year");
        if (year < 2000 || year > 2100) errors.add("The year must be between 2000 and 2100.");
        long milli = Qty.milli(d.data().get("days"));
        if (milli <= 0 || milli % 500 != 0) errors.add("Days must be positive and in half-day steps (0.5, 1, 1.5...).");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        String type = Data.str(d.data(), "adjustmentType");
        long half = milli / 500;
        long signed = List.of("TAKEN_BEFORE", "CORRECTION_SUBTRACT", "ENCASHMENT").contains(type) ? -half : half;
        // In the balance, "taken before go-live" must reduce what is available: usage() adds applied adjustments, so it is stored negative.
        return d.put("halfDays", signed);
    }

    private Doc adjustmentAct(Doc d, String action, Principal by) {
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        if ("apply".equals(action)) {
            if (by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("You cannot adjust your own leave balance.");
            if ("OPENING_BALANCE".equals(Data.str(d.data(), "adjustmentType")))
                for (Doc o : core.byField(LEAVE_ADJUSTMENT, "employee", emp.number()))
                    if (!o.number().equals(d.number()) && "APPLIED".equals(o.status()) && "OPENING_BALANCE".equals(Data.str(o.data(), "adjustmentType")) && Data.str(o.data(), "leaveType").equals(Data.str(d.data(), "leaveType")) && Data.lng(o.data(), "year") == Data.lng(d.data(), "year"))
                        throw new PlatformException.Conflict("An opening balance of " + Data.str(d.data(), "leaveType") + " for " + emp.number() + " in " + Data.lng(d.data(), "year") + " is already applied (" + o.number() + "); reverse it first or use a correction.");
            core.audit(by.username(), "LEAVE_ADJUSTMENT_APPLIED", LEAVE_ADJUSTMENT, d.number(), emp.number() + " " + Data.str(d.data(), "leaveType") + " " + Data.str(d.data(), "adjustmentType") + " " + Data.str(d.data(), "days"));
            return d.put("appliedBy", by.username());
        }
        if ("reverse".equals(action) && by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("You cannot adjust your own leave balance.");
        return d.put("reversalReason", "reverse".equals(action) ? "reversed by " + by.username() : "");
    }

    // ---- resignation (HCM-067, 124) and clearance (HCM-068) ------------------------------------------------------------------

    /** Notice period in days: the employee's contract term, else the configured default; null when neither is set (no shortfall check). */
    Long noticeDays(Doc emp) {
        if (emp.data().get("noticeDays") != null) return Data.lng(emp.data(), "noticeDays");
        long def = core.config().number(HcmModuleConfig.Keys.NOTICE_DAYS_DEFAULT, null);
        return def > 0 ? def : null;
    }

    private Doc resignationSave(Doc d, Principal by, boolean creating) {
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        if (!"ACTIVE".equals(emp.status())) throw new PlatformException.Invalid("Employee " + emp.number() + " has left the company.");
        if (!by.username().equals(Data.str(emp.data(), "userName")) && !by.has(P_RES_HR_PERMISSION)) throw new PlatformException.Forbidden("You can only raise a resignation for yourself; HR raises it for others.");
        List<String> errors = new ArrayList<>();
        LocalDate on = HcmCore.date(Data.str(d.data(), "submittedOn"));
        String req = Data.str(d.data(), "requestedLastDay");
        if (req != null && HcmCore.date(req).isBefore(on)) errors.add("The requested last day is before the date of resignation.");
        if (creating) for (Doc o : core.byField(RESIGNATION, "employee", emp.number()))
            if (List.of("DRAFT", "SUBMITTED", "MANAGER_APPROVED", "APPROVED").contains(o.status())) errors.add("Employee " + emp.number() + " already has an open resignation (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Long n = noticeDays(emp);
        Map<String, Object> m = new LinkedHashMap<>(d.data());
        if (n != null) { m.put("noticeDays", n); m.put("earliestLastDay", on.plusDays(n).toString()); } else { m.remove("noticeDays"); m.remove("earliestLastDay"); }
        return d.withData(m);
    }

    static final String P_RES_HR_PERMISSION = "hcm.resignation.hr";

    private Doc resignationAct(Doc d, String action, Map<String, Object> p, Principal by) {
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        boolean self = by.username().equals(Data.str(emp.data(), "userName"));
        switch (action) {
            case "approve": case "reject": {
                if (self) throw new PlatformException.Forbidden("You cannot decide your own resignation.");
                Doc me = core.employeeOf(by).orElse(null);
                if (!core.isAll(by) && (me == null || !core.teamOf(me.number()).contains(emp.number()))) throw new PlatformException.Forbidden("Only the line manager (or HR) decides a resignation.");
                if ("reject".equals(action)) return d.put("decidedBy", by.username()).put("decisionReason", Data.str(p, "reason"));
                LocalDate last = HcmCore.date(Data.str(p, "lastDay"));
                if (last.isBefore(HcmCore.date(Data.str(d.data(), "submittedOn")))) throw new PlatformException.Invalid("The last working day is before the date of resignation.");
                return d.put("managerLastDay", last.toString()).put("decidedBy", by.username());
            }
            case "hrapprove": {
                if (self) throw new PlatformException.Forbidden("You cannot approve your own last working day.");
                LocalDate last = HcmCore.date(Data.str(p, "lastDay"));
                String earliest = Data.str(d.data(), "earliestLastDay");
                boolean buyout = Boolean.TRUE.equals(p.get("buyout"));
                if (last.isBefore(HcmCore.date(Data.str(d.data(), "submittedOn")))) throw new PlatformException.Invalid("The last working day is before the date of resignation.");
                if (earliest != null && last.isBefore(HcmCore.date(earliest)) && !buyout)
                    throw new PlatformException.Invalid("The last working day " + last + " is before the end of the notice period (" + earliest + "). Record the shortfall as waived or bought out to approve it.");
                Doc out = d.put("approvedLastDay", last.toString()).put("buyout", buyout).put("hrDecidedBy", by.username());
                return makeClearance(out, emp, last, by);
            }
            case "complete": {
                LocalDate last = HcmCore.date(Data.str(d.data(), "approvedLastDay"));
                if (core.today().isBefore(last)) throw new PlatformException.Conflict("The last working day is " + last + "; employment cannot be ended before it.");
                List<String> open = new ArrayList<>();
                for (Doc t : core.byField(TASK, "source", d.number())) if ("OPEN".equals(t.status()) && Data.bool(t.data(), "mandatory")) open.add(t.number() + " " + Data.str(t.data(), "title"));
                if (!open.isEmpty()) throw new PlatformException.Conflict("Mandatory clearance tasks are still open: " + String.join("; ", open) + ".");
                Doc ended = people.employeeTerminate(emp, Data.mapOf("lastDay", last.toString(), "reason", "Resignation " + d.number()), by);
                core.save(ended.withStatus("TERMINATED"), by.username());
                return d;
            }
            default: return d;
        }
    }

    /** Creates one OFFBOARDING task per configured clearance template; templates whose owner cannot be resolved are listed on the resignation. */
    private Doc makeClearance(Doc d, Doc emp, LocalDate last, Principal by) {
        String fallback = HcmCore.nz(core.config().string(HcmModuleConfig.Keys.ONB_FALLBACK, null));
        java.util.Set<String> have = new java.util.HashSet<>();
        for (Doc t : core.byField(TASK, "source", d.number())) have.add(Data.str(t.data(), "phase") + "|" + Data.str(t.data(), "title"));
        List<Object> unowned = new ArrayList<>();
        for (Doc t : core.refs(R_CLEARANCE_TASK).stream().sorted(java.util.Comparator.comparing(Doc::number)).toList()) {
            Map<String, Object> f = t.data();
            String area = Data.str(f, "area"), assignee = Data.str(f, "assignee");
            if ("MANAGER".equals(area) && Data.str(emp.data(), "manager") != null) assignee = Data.str(core.employee(Data.str(emp.data(), "manager")).data(), "userName");
            if (assignee == null || assignee.isBlank()) assignee = fallback.isBlank() ? null : fallback;
            String title = "Clearance (" + area + "): " + Data.str(f, "name") + " for " + emp.number();
            if (have.contains(area + "|" + title)) continue;
            if (assignee == null) { unowned.add(Data.mapOf("template", t.number(), "name", Data.str(f, "name"))); continue; }
            core.insert(TASK, "OPEN", null, Data.mapOf("title", title, "assignee", assignee, "employee", emp.number(), "dueDate", last.plusDays(Data.lng(f, "offsetDays")).toString(), "category", "OFFBOARDING",
                    "source", d.number(), "phase", area, "mandatory", Data.bool(f, "mandatory"), "kind", "OTHER"), by.username());
        }
        return d.put("unownedClearance", unowned);
    }

    // ---- skills register (HCM-084) -------------------------------------------------------------------------------------------------

    private Doc skillSave(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        core.activeEmployee(Data.str(d.data(), "employee"));
        long level = Data.lng(d.data(), "level");
        if (level < 1 || level > 5) errors.add("The level is 1 (basic) to 5 (expert).");
        if (core.ref(R_SKILL, Data.str(d.data(), "skill")).isEmpty()) errors.add("Skill " + Data.str(d.data(), "skill") + " is not an active skill.");
        if (Data.str(d.data(), "certExpiry") != null && Data.str(d.data(), "certification") == null) errors.add("A certification valid-until date needs the certification name.");
        if (creating) for (Doc o : core.byField(EMPSKILL, "employee", Data.str(d.data(), "employee")))
            if ("ACTIVE".equals(o.status()) && Data.str(o.data(), "skill").equals(Data.str(d.data(), "skill")) && !o.number().equals(d.number())) errors.add("The employee already has an active entry for this skill (" + o.number() + "); edit or archive it.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Searchable skills matrix for staffing: people with a skill at or above a level, certificates expiring, optionally only those free (below the bench threshold utilisation is a separate report). */
    public List<Map<String, Object>> skillSearch(String skill, long minLevel, boolean certValidOnly, Principal by, ScopeService scope) {
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDate today = core.today();
        for (Doc s : core.all(EMPSKILL, "ACTIVE")) {
            if (skill != null && !skill.isBlank() && !skill.equalsIgnoreCase(Data.str(s.data(), "skill"))) continue;
            if (Data.lng(s.data(), "level") < minLevel) continue;
            String exp = Data.str(s.data(), "certExpiry");
            boolean expired = exp != null && LocalDate.parse(exp).isBefore(today);
            if (certValidOnly && expired) continue;
            Doc e = core.employee(Data.str(s.data(), "employee"));
            if (!"ACTIVE".equals(e.status()) || !scope.canSeeEmployee(by, e.number())) continue;
            out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "position", Data.str(e.data(), "position"), "costCentre", Data.str(e.data(), "costCentre"), "skill", Data.str(s.data(), "skill"),
                    "level", Data.lng(s.data(), "level"), "verified", Data.bool(s.data(), "verified"), "certification", Data.str(s.data(), "certification"), "certExpiry", exp, "certExpired", expired));
        }
        out.sort((a, b) -> Long.compare(Data.lng(b, "level"), Data.lng(a, "level")));
        return out;
    }
}
