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
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Learning (HCM-019, HCM-020): catalogue (configuration), sessions with seats, enrolments and completions, compliance assignment by rule, expiry and renewal. */
@Service
public class LearningService implements KindService {
    private final HcmCore core;

    public LearningService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(SESSION, ENROLMENT); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return "SESSION".equals(d.kind()) ? session(d) : enrolment(d, by, creating);
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        if (ENROLMENT.equals(d.kind()) && "complete".equals(action)) return complete(d, p, by);
        return d;
    }

    private Doc session(Doc d) {
        if (Data.lng(d.data(), "capacity") < 1) throw new PlatformException.Invalid("A session has at least one seat.");
        if (HcmCore.date(Data.str(d.data(), "endDate")).isBefore(HcmCore.date(Data.str(d.data(), "startDate")))) throw new PlatformException.Invalid("The session ends before it starts.");
        Doc c = core.ref(R_COURSE, Data.str(d.data(), "course")).orElseThrow();
        if ("SELF_PACED".equals(Data.str(c.data(), "delivery"))) throw new PlatformException.Invalid("Self-paced courses have no sessions.");
        return d;
    }

    private long seatsTaken(String session, String exceptEnrolment) {
        return core.byField(ENROLMENT, "session", session).stream().filter(e -> !e.number().equals(exceptEnrolment) && List.of("ENROLLED", "COMPLETED").contains(e.status())).count();
    }

    private Doc enrolment(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        String emp = Data.str(d.data(), "employee"), course = Data.str(d.data(), "course"), session = Data.str(d.data(), "session");
        core.activeEmployee(emp);
        Doc me = core.employeeOf(by).orElse(null);
        if (!core.isAll(by) && (me == null || (!me.number().equals(emp) && !core.teamOf(me.number()).contains(emp)))) throw new PlatformException.Forbidden("You enrol yourself or the people who report to you.");
        Doc c = core.ref(R_COURSE, course).orElseThrow();
        boolean selfPaced = "SELF_PACED".equals(Data.str(c.data(), "delivery"));
        if (selfPaced && session != null) errors.add("Self-paced courses have no sessions.");
        if (!selfPaced && session == null) errors.add("Choose a session for the instructor-led or virtual course.");
        if (session != null) {
            Doc s = core.store().find(SESSION, session).orElseThrow();
            if (!course.equals(Data.str(s.data(), "course"))) errors.add("Session " + session + " is for another course.");
            if (!"SCHEDULED".equals(s.status())) errors.add("Session " + session + " is " + s.status() + ".");
            if (seatsTaken(session, d.number()) >= Data.lng(s.data(), "capacity")) throw new PlatformException.Conflict("Session " + session + " is full (" + Data.lng(s.data(), "capacity") + " seats).");
        }
        if (creating) for (Doc o : core.byField(ENROLMENT, "employee", emp)) if (course.equals(Data.str(o.data(), "course")) && "ENROLLED".equals(o.status()) && !o.number().equals(d.number())) throw new PlatformException.Conflict("Enrolment " + o.number() + " for this course is still open.");
        if (Data.str(d.data(), "dueDate") != null) HcmCore.date(Data.str(d.data(), "dueDate"));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc complete(Doc d, Map<String, Object> p, Principal by) {
        LocalDate on = HcmCore.date(Data.str(p, "completedOn"));
        if (on.isAfter(core.today())) throw new PlatformException.Invalid("The completion date is in the future.");
        Doc c = core.ref(R_COURSE, Data.str(d.data(), "course")).orElseThrow();
        Doc out = d.put("completedOn", on.toString()).put("recordedBy", by.username());
        if (Data.str(p, "score") != null) out = out.put("score", Data.lng(p, "score"));
        if (c.data().get("validityMonths") != null) out = out.put("expiresOn", on.plusMonths(Data.lng(c.data(), "validityMonths")).toString());
        return out;
    }

    /** Latest completion of a course by an employee (the one with the latest completion date). */
    Optional<Doc> latestCompletion(String employee, String course) {
        return core.byField(ENROLMENT, "employee", employee).stream().filter(e -> "COMPLETED".equals(e.status()) && course.equals(Data.str(e.data(), "course")))
                .max(java.util.Comparator.comparing((Doc e) -> Data.str(e.data(), "completedOn")).thenComparing(Doc::number));
    }

    /** True if the employee holds a completion of the course that is still valid on the date. */
    public boolean validOn(String employee, String course, LocalDate day) {
        return latestCompletion(employee, course).map(e -> {
            String exp = Data.str(e.data(), "expiresOn");
            return !LocalDate.parse(Data.str(e.data(), "completedOn")).isAfter(day) && (exp == null || !LocalDate.parse(exp).isBefore(day));
        }).orElse(false);
    }

    private boolean applies(Doc rule, Doc emp) {
        String pos = Data.str(rule.data(), "positionCode"), type = Data.str(rule.data(), "employmentType");
        return (pos == null || pos.equals(Data.str(emp.data(), "positionCode"))) && (type == null || type.equals(Data.str(emp.data(), "employmentType")));
    }

    /** Status of one employee against one rule on a date: COMPLIANT, EXPIRING, EXPIRED, ASSIGNED (open enrolment) or NOT_ASSIGNED. */
    String status(Doc rule, Doc emp, LocalDate today) {
        String course = Data.str(rule.data(), "course");
        long warn = Data.lng(rule.data(), "warnDays");
        Optional<Doc> last = latestCompletion(emp.number(), course);
        boolean open = core.byField(ENROLMENT, "employee", emp.number()).stream().anyMatch(e -> "ENROLLED".equals(e.status()) && course.equals(Data.str(e.data(), "course")));
        if (last.isPresent()) {
            String exp = Data.str(last.get().data(), "expiresOn");
            if (exp == null) return "COMPLIANT";
            LocalDate x = LocalDate.parse(exp);
            if (x.isBefore(today)) return open ? "ASSIGNED" : "EXPIRED";
            if (!x.isAfter(today.plusDays(warn))) return open ? "ASSIGNED" : "EXPIRING";
            return "COMPLIANT";
        }
        return open ? "ASSIGNED" : "NOT_ASSIGNED";
    }

    /** Creates the enrolments the compliance rules call for: nobody covered, expiring within the warning period, or expired and not already enrolled. Safe to run repeatedly. */
    public Map<String, Object> assignByRule(String actor) {
        long created = 0, renewals = 0;
        List<Object> rows = new ArrayList<>();
        for (Doc rule : core.refs(R_COMPLIANCE_RULE)) {
            for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
                if (!applies(rule, e)) continue;
                String st = status(rule, e, core.today());
                if (!List.of("NOT_ASSIGNED", "EXPIRING", "EXPIRED").contains(st)) continue;
                Doc c = core.ref(R_COURSE, Data.str(rule.data(), "course")).orElse(null);
                if (c == null || !"SELF_PACED".equals(Data.str(c.data(), "delivery"))) { rows.add(Data.mapOf("employee", e.number(), "rule", rule.number(), "result", "SKIPPED_NEEDS_SESSION")); continue; }
                Doc enr = core.insert(ENROLMENT, "ENROLLED", null, Data.mapOf("employee", e.number(), "course", Data.str(rule.data(), "course"), "dueDate", core.today().plusDays(Data.lng(rule.data(), "dueDays")).toString(), "assignedBy", "RULE " + rule.number(), "reason", "NOT_ASSIGNED".equals(st) ? "INITIAL" : "RENEWAL"), actor);
                if ("NOT_ASSIGNED".equals(st)) created++; else renewals++;
                rows.add(Data.mapOf("employee", e.number(), "rule", rule.number(), "result", "ENROLLED", "enrolment", enr.number(), "reason", st));
            }
        }
        return Data.mapOf("created", created, "renewals", renewals, "details", rows);
    }

    /** Audit-ready compliance table for a course: every employee the rules cover, with the last completion and expiry. */
    public List<Map<String, Object>> compliance(String course) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc rule : core.refs(R_COMPLIANCE_RULE)) {
            if (!course.equals(Data.str(rule.data(), "course"))) continue;
            for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
                if (!applies(rule, e)) continue;
                Optional<Doc> last = latestCompletion(e.number(), course);
                out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "rule", rule.number(), "status", status(rule, e, core.today()), "lastCompleted", last.map(x -> Data.str(x.data(), "completedOn")).orElse(null),
                        "expiresOn", last.map(x -> Data.str(x.data(), "expiresOn")).orElse(null), "completionRecord", last.map(Doc::number).orElse(null)));
            }
        }
        out.sort(java.util.Comparator.comparing((Map<String, Object> m) -> (String) m.get("employee")));
        return out;
    }

    /** Completions that expire within the given number of days (or already have), per employee and course, newest completion only. */
    public List<Map<String, Object>> expiring(int days) {
        List<Map<String, Object>> out = new ArrayList<>();
        LocalDate limit = core.today().plusDays(days);
        java.util.Set<String> done = new java.util.HashSet<>();
        for (Doc e : core.all(ENROLMENT, "COMPLETED")) {
            String key = Data.str(e.data(), "employee") + "|" + Data.str(e.data(), "course");
            if (!done.add(key)) continue;
            Doc last = latestCompletion(Data.str(e.data(), "employee"), Data.str(e.data(), "course")).orElse(e);
            String exp = Data.str(last.data(), "expiresOn");
            if (exp == null || LocalDate.parse(exp).isAfter(limit)) continue;
            Doc emp = core.employee(Data.str(last.data(), "employee"));
            if (!"ACTIVE".equals(emp.status())) continue;
            out.add(Data.mapOf("employee", emp.number(), "name", Data.str(emp.data(), "name"), "course", Data.str(last.data(), "course"), "expiresOn", exp, "expired", LocalDate.parse(exp).isBefore(core.today()), "completionRecord", last.number()));
        }
        out.sort(java.util.Comparator.comparing((Map<String, Object> m) -> (String) m.get("expiresOn")));
        return out;
    }

    /**
     * Automated expiry and renewal alerts: for every active employee whose compliance certification expires within the rule's renewal window (or has expired) one HR task is raised
     * for the employee's login (category LEARNING, due on the expiry date), and the configured alert channels are offered the alert. Idempotent: one task per employee, course and
     * expiry date. Runs from the job hcm-compliance-sweep and on demand.
     */
    public Map<String, Object> raiseExpiryAlerts(String actor, List<com.alphaxine.alphavyne.hcm.api.ComplianceAlertChannel> channels) {
        long raised = 0, existing = 0, delivered = 0;
        List<Object> rows = new ArrayList<>();
        for (Doc rule : core.refs(R_COMPLIANCE_RULE)) {
            for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
                if (!applies(rule, e)) continue;
                String st = status(rule, e, core.today());
                String course = Data.str(rule.data(), "course");
                if (!List.of("EXPIRING", "EXPIRED", "ASSIGNED").contains(st)) continue;
                Optional<Doc> last = latestCompletion(e.number(), course);
                String exp = last.map(x -> Data.str(x.data(), "expiresOn")).orElse(null);
                if (exp == null) continue;   // never completed, or no expiry: nothing is expiring
                String key = "EXPIRY|" + e.number() + "|" + course + "|" + exp;
                if (core.byField(TASK, "source", key).stream().findAny().isPresent()) { existing++; continue; }
                String login = Data.str(e.data(), "userName");
                if (login == null) { rows.add(Data.mapOf("employee", e.number(), "course", course, "result", "NO_LOGIN")); continue; }
                boolean expired = LocalDate.parse(exp).isBefore(core.today());
                String title = (expired ? "Certification expired: " : "Certification expires " + exp + ": ") + course + " - renew it";
                Doc t = core.insert(TASK, "OPEN", null, Data.mapOf("title", title, "assignee", login, "employee", e.number(), "dueDate", exp, "category", "LEARNING", "source", key, "mandatory", false), actor);
                raised++;
                Map<String, Object> alert = Data.mapOf("employee", e.number(), "login", login, "email", Data.str(e.data(), "email"), "course", course, "expiresOn", exp, "expired", expired, "task", t.number());
                boolean sent = false;
                for (com.alphaxine.alphavyne.hcm.api.ComplianceAlertChannel c : channels) if (c.deliver(alert)) { sent = true; delivered++; }
                rows.add(Data.mapOf("employee", e.number(), "course", course, "result", "TASK_RAISED", "task", t.number(), "externalDelivery", sent ? "DELIVERED" : "NOT_TRANSMITTED"));
            }
        }
        return Data.mapOf("raised", raised, "alreadyRaised", existing, "delivered", delivered, "details", rows);
    }
}
