package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Employee and manager self-service (HCM-004): my profile, my team and one inbox of everything waiting for me. The records themselves are acted on through the normal screens. */
@Service
public class SelfService {
    private final HcmCore core;
    private final PeopleService people;

    public SelfService(HcmCore core, PeopleService people) { this.core = core; this.people = people; }

    private Doc me(Principal by) { return core.employeeOf(by).orElseThrow(() -> new PlatformException.NotFound("Your login (" + by.username() + ") is not linked to an active employee record. HR links it through the employee's login name.")); }

    public Map<String, Object> profile(Principal by) {
        Doc e = me(by);
        Doc mgr = Data.str(e.data(), "manager") == null ? null : core.employee(Data.str(e.data(), "manager"));
        long reports = core.byField(EMPLOYEE, "manager", e.number()).stream().filter(x -> "ACTIVE".equals(x.status())).count();
        return Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "position", Data.str(e.data(), "position"), "costCentre", Data.str(e.data(), "costCentre"), "companyCode", Data.str(e.data(), "companyCode"),
                "emergencyContact", Data.str(e.data(), "emergencyContact"), "homeAddress", Data.str(e.data(), "homeAddress"), "joiningDate", Data.str(e.data(), "joiningDate"), "email", Data.str(e.data(), "email"), "phone", Data.str(e.data(), "phone"), "manager", mgr == null ? null : mgr.number(), "managerName", mgr == null ? null : Data.str(mgr.data(), "name"),
                "directReports", reports, "leaveBalance", people.leaveBalance(e.number(), core.today().getYear()).get("rows"), "openTasks", (long) core.byField(TASK, "assignee", by.username()).stream().filter(t -> "OPEN".equals(t.status())).count());
    }

    /** The personal contact data an employee may change themselves; everything else about the record stays with HR. */
    public static final java.util.List<String> SELF_EDITABLE = List.of("phone", "emergencyContact", "homeAddress");

    public Map<String, Object> updateContact(Principal by, Map<String, Object> changes) {
        Doc e = me(by);
        List<String> errors = new ArrayList<>();
        Map<String, Object> data = new java.util.LinkedHashMap<>(e.data());
        for (Map.Entry<String, Object> c : changes.entrySet()) {
            if (!SELF_EDITABLE.contains(c.getKey())) { errors.add("You cannot change " + c.getKey() + " yourself; ask HR."); continue; }
            String v = c.getValue() == null ? "" : String.valueOf(c.getValue()).trim();
            if (v.length() > 200) errors.add(c.getKey() + " is longer than 200 characters.");
            else if (v.matches(".*[<>].*")) errors.add(c.getKey() + " cannot contain markup.");
            else if ("phone".equals(c.getKey()) && !v.isEmpty() && !v.matches("[0-9+()\\- ]{5,30}")) errors.add("The phone number can hold digits, spaces, + ( ) and - only (5 to 30 characters).");
            else if (v.isEmpty()) data.remove(c.getKey()); else data.put(c.getKey(), v);
        }
        if (changes.isEmpty()) errors.add("Nothing to change.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        core.save(e.withData(data), by.username());
        core.audit(by.username(), "EMPLOYEE_SELF_UPDATE", EMPLOYEE, e.number(), "Contact data changed by the employee: " + String.join(", ", changes.keySet()));
        return profile(by);
    }

    public List<Map<String, Object>> team(Principal by) {
        Doc e = me(by);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : core.byField(EMPLOYEE, "manager", e.number())) if ("ACTIVE".equals(r.status())) out.add(Data.mapOf("employee", r.number(), "name", Data.str(r.data(), "name"), "position", Data.str(r.data(), "position"),
                "onLeaveToday", core.byField(LEAVE, "employee", r.number()).stream().anyMatch(l -> "APPROVED".equals(l.status()) && !LocalDate.parse(Data.str(l.data(), "fromDate")).isAfter(core.today()) && !LocalDate.parse(Data.str(l.data(), "toDate")).isBefore(core.today()))));
        return out;
    }

    /**
     * Who is away when, for the people the caller may see (own team; everyone with hcm.scope.all): approved and submitted leave overlapping [from, to] and the number of people away per
     * working day. At most 62 days.
     */
    public Map<String, Object> leaveCalendar(Principal by, LocalDate from, LocalDate to) {
        if (to.isBefore(from) || from.plusDays(62).isBefore(to)) throw new PlatformException.Invalid("Choose a period of at most 62 days.");
        Doc me = core.employeeOf(by).orElse(null);
        boolean all = by.has(com.alphaxine.alphavyne.hcm.api.HcmPermissions.SCOPE_ALL);
        java.util.Set<String> visible = new java.util.LinkedHashSet<>();
        if (all) for (Doc e : core.all(EMPLOYEE, "ACTIVE")) visible.add(e.number());
        else if (me != null) { visible.add(me.number()); visible.addAll(core.teamFor(by, "hcm.LEAVE")); }
        List<String> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) days.add(d.toString());
        Map<String, Long> away = new java.util.LinkedHashMap<>();
        days.forEach(d -> away.put(d, 0L));
        Map<String, List<Map<String, Object>>> byEmp = new java.util.TreeMap<>();
        for (Doc l : core.all(LEAVE)) {
            if (!List.of("APPROVED", "SUBMITTED").contains(l.status()) || !visible.contains(Data.str(l.data(), "employee"))) continue;
            LocalDate f = LocalDate.parse(Data.str(l.data(), "fromDate")), t = LocalDate.parse(Data.str(l.data(), "toDate"));
            if (f.isAfter(to) || t.isBefore(from)) continue;
            byEmp.computeIfAbsent(Data.str(l.data(), "employee"), k -> new ArrayList<>()).add(Data.mapOf("leave", l.number(), "leaveType", Data.str(l.data(), "leaveType"), "fromDate", f.toString(), "toDate", t.toString(), "status", l.status()));
            if ("APPROVED".equals(l.status())) for (LocalDate d = f.isBefore(from) ? from : f; !d.isAfter(t) && !d.isAfter(to); d = d.plusDays(1))
                if (d.getDayOfWeek().getValue() <= 5) away.merge(d.toString(), 1L, Long::sum);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        byEmp.forEach((e, ls) -> rows.add(Data.mapOf("employee", e, "name", Data.str(core.employee(e).data(), "name"), "leaves", ls)));
        return Data.mapOf("from", from.toString(), "to", to.toString(), "days", days, "rows", rows, "awayPerDay", away, "people", (long) visible.size());
    }

    private static Map<String, Object> item(String type, Doc d, String summary, String employee, String due) {
        return Data.mapOf("type", type, "kind", d.kind(), "number", d.number(), "summary", summary, "employee", employee, "due", due, "status", d.status());
    }

    /** Everything waiting for the person: approvals of their team, assessments and tasks they owe, trainings, feedback requests, surveys. */
    public List<Map<String, Object>> inbox(Principal by) {
        List<Map<String, Object>> out = new ArrayList<>();
        Doc me = core.employeeOf(by).orElse(null);
        java.util.Set<String> team = me == null ? java.util.Set.of() : core.teamOf(me.number());
        java.util.Set<String> leaveTeam = core.teamFor(by, "hcm.LEAVE"), sheetTeam = core.teamFor(by, "hcm.TIMESHEET");
        String n = me == null ? "-" : me.number();
        for (Doc l : core.all(LEAVE, "SUBMITTED")) if (leaveTeam.contains(Data.str(l.data(), "employee")) && by.has(P_LEAVE_DECIDE)) out.add(item("Leave to decide", l, Data.str(l.data(), "leaveType") + " " + Data.str(l.data(), "fromDate") + " to " + Data.str(l.data(), "toDate") + " (" + Data.lng(l.data(), "days") + " days)", Data.str(l.data(), "employee"), Data.str(l.data(), "fromDate")));
        for (Doc t : core.all(TIMESHEET, "SUBMITTED")) if (sheetTeam.contains(Data.str(t.data(), "employee")) && by.has(P_TS_DECIDE)) out.add(item("Timesheet to decide", t, "Week of " + Data.str(t.data(), "weekStart"), Data.str(t.data(), "employee"), Data.str(t.data(), "weekStart")));
        for (Doc r : core.all(REVIEW)) {
            if (n.equals(Data.str(r.data(), "employee")) && "DRAFT".equals(r.status())) out.add(item("Self-assessment due", r, "Review cycle " + Data.str(r.data(), "cycle"), n, null));
            if (n.equals(Data.str(r.data(), "reviewer")) && "SELF_DONE".equals(r.status())) out.add(item("Manager assessment due", r, "Review of " + Data.str(r.data(), "employee"), Data.str(r.data(), "employee"), null));
        }
        for (Doc p : core.all(CPLAN)) if (n.equals(Data.str(p.data(), "planner")) && List.of("DRAFT", "REJECTED").contains(p.status())) out.add(item("Compensation plan to complete", p, "Worksheet for " + Data.str(p.data(), "employee"), Data.str(p.data(), "employee"), null));
        for (Doc g : core.all(GOAL, "DRAFT")) { String o = Data.str(g.data(), "employee"); if (o != null && (o.equals(n) || team.contains(o))) out.add(item("Goal to activate", g, Data.str(g.data(), "title"), o, Data.str(g.data(), "dueDate"))); }
        for (Doc t : core.all(TASK, "OPEN")) if (by.username().equals(Data.str(t.data(), "assignee"))) out.add(item("Task", t, Data.str(t.data(), "title"), Data.str(t.data(), "employee"), Data.str(t.data(), "dueDate")));
        for (Doc i : core.all(INTERVIEW)) if (n.equals(Data.str(i.data(), "interviewer")) && List.of("SCHEDULED", "COMPLETED").contains(i.status()) && core.byField(SCORECARD, "interview", i.number()).stream().noneMatch(s -> "SUBMITTED".equals(s.status())))
            out.add(item("Interview scorecard", i, Data.str(i.data(), "round") + " on " + Data.str(i.data(), "scheduledDate") + " " + Data.str(i.data(), "startTime"), null, Data.str(i.data(), "scheduledDate")));
        for (Doc e : core.all(ENROLMENT, "ENROLLED")) if (n.equals(Data.str(e.data(), "employee"))) out.add(item("Training", e, Data.str(e.data(), "course"), n, Data.str(e.data(), "dueDate")));
        for (Doc f : core.all(FEEDBACK, "REQUESTED")) if (n.equals(Data.str(f.data(), "toEmployee"))) out.add(item("Feedback requested", f, "From " + Data.str(f.data(), "fromEmployee") + " about " + Data.str(f.data(), "about"), Data.str(f.data(), "about"), null));
        if (by.has("hcm.requisition.approve")) for (Doc r : core.all(REQUISITION, "SUBMITTED")) if (!by.username().equals(r.createdBy())) out.add(item("Requisition to approve", r, Data.str(r.data(), "title"), null, null));
        if (by.has("hcm.offer.approve")) for (Doc o : core.all(OFFER, "SUBMITTED")) if (!by.username().equals(o.createdBy())) out.add(item("Offer to approve", o, Data.str(o.data(), "jobTitle"), null, null));
        if (me != null) for (Doc s : core.all(SURVEY, "OPEN")) if (!(s.data().get("respondents") instanceof List<?> l && l.contains(n))) out.add(item("Survey", s, Data.str(s.data(), "title"), null, Data.str(s.data(), "closeDate")));
        return out;
    }
}
