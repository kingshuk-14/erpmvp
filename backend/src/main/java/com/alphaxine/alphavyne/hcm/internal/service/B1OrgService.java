package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave B1 organisation and employee master. Owns ORGUNIT, ORGHISTORY, EMPCHANGE, REPORTLINE, ASSIGNMENT, EMPCONTACT and DEPENDANT; adds rules to EMPLOYEE (job code, organisation unit, date of birth, custom
 * fields, scheduled changes, rehire, exit reason) and POSITION (job code, history). HCM-002, 006, 009, 014, 015, 019, 020, 023, 024, 026, 028, 030.
 */
@Service
public class B1OrgService implements KindService, KindAddOn {
    private static final Set<String> OWN = Set.of(ORGUNIT, ORGHISTORY, EMPCHANGE, REPORTLINE, ASSIGNMENT, EMPCONTACT, DEPENDANT);
    /** Employee fields a mass or scheduled change may set. */
    static final List<String> CHANGEABLE = List.of("positionCode", "position", "grade", "costCentre", "manager", "orgUnit", "jobCode", "department", "workSchedule", "noticeDays");
    private final HcmCore core;
    private final PeopleService people;
    private final OrgDirectory org;

    public B1OrgService(HcmCore core, PeopleService people, OrgDirectory org) {
        this.core = core; this.people = people; this.org = org;
        core.setMatrix(this::matrixReportees);
        core.setPartner(this::partnerSees);
    }

    @Override public Set<String> kinds() { return OWN; }

    @Override public Set<String> addOnKinds() { return Set.of(EMPLOYEE, POSITION); }

    // ---- save and actions of the own kinds ------------------------------------------------------------------------------------------------

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        B1Gate.require(core, d.kind());
        return switch (d.kind()) {
            case ORGUNIT -> unitSave(d, by, creating);
            case ORGHISTORY -> throw new PlatformException.Invalid("Organisation history is written by the system when a unit or position changes; it cannot be entered by hand.");
            case EMPCHANGE -> changeSave(d);
            case REPORTLINE -> lineSave(d, creating);
            case ASSIGNMENT -> assignmentSave(d, creating);
            case EMPCONTACT -> contactSave(d, by, creating);
            default -> dependantSave(d, by, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        B1Gate.require(core, d.kind());
        return switch (d.kind()) {
            case ORGUNIT -> unitAct(d, action, p, by);
            case EMPCHANGE -> changeAct(d, action, by);
            case REPORTLINE, ASSIGNMENT -> endAct(d, action, p);
            case EMPCONTACT, DEPENDANT -> { ownOrHr(d, by); yield d; }
            default -> d;
        };
    }

    private void ownOrHr(Doc d, Principal by) {
        String emp = Data.str(d.data(), "employee");
        if (!core.isAll(by) && !core.employeeOf(by).map(e -> e.number().equals(emp)).orElse(false)) throw new PlatformException.Forbidden("You can change your own contact data and dependants; HR changes anyone's.");
    }

    // ---- organisation units (HCM-026) and their history (HCM-030) ---------------------------------------------------------------------

    private Doc unitSave(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        String parent = Data.str(d.data(), "parent");
        Set<String> seen = new HashSet<>();
        for (String cur = parent; cur != null; ) {
            if (cur.equals(d.number()) || !seen.add(cur)) { errors.add("The unit hierarchy would contain a cycle."); break; }
            Doc p = core.store().find(ORGUNIT, cur).orElse(null);
            if (p == null) { errors.add("Parent unit " + cur + " does not exist."); break; }
            if (cur.equals(parent) && !"ACTIVE".equals(p.status())) errors.add("Parent unit " + cur + " is closed.");
            cur = Data.str(p.data(), "parent");
        }
        String head = Data.str(d.data(), "head");
        if (head != null) core.activeEmployee(head);
        String cc = Data.str(d.data(), "costCentre");
        if (cc != null && !org.costCentreExists(cc)) errors.add("Cost centre " + cc + " does not exist in the organisation structure.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        unitHistory(d, creating ? "CREATED" : "CHANGED", by);
        return d;
    }

    private Doc unitAct(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("deactivate".equals(action)) {
            List<String> kids = new ArrayList<>(), people = new ArrayList<>();
            for (Doc k : core.byField(ORGUNIT, "parent", d.number())) if ("ACTIVE".equals(k.status())) kids.add(k.number());
            for (Doc e : core.byField(EMPLOYEE, "orgUnit", d.number())) if ("ACTIVE".equals(e.status())) people.add(e.number());
            if (!kids.isEmpty() || !people.isEmpty()) throw new PlatformException.Conflict("Unit " + d.number() + " still has " + kids.size() + " active sub-unit(s) and " + people.size() + " active employee(s); move them first.");
            unitHistory(d.withStatus("INACTIVE"), "CLOSED", by);
        } else if ("reactivate".equals(action)) unitHistory(d.withStatus("ACTIVE"), "REOPENED", by);
        return d;
    }

    private void unitHistory(Doc d, String type, Principal by) {
        if (!B1Gate.on(core, HcmB1Config.ORG_HISTORY)) return;
        Map<String, Object> state = Data.mapOf("name", Data.str(d.data(), "name"), "unitType", Data.str(d.data(), "unitType"), "parent", Data.str(d.data(), "parent"), "head", Data.str(d.data(), "head"), "status", d.status(), "companyCode", Data.str(d.data(), "companyCode"));
        core.insert(ORGHISTORY, "RECORDED", null, Data.mapOf("objectKind", ORGUNIT, "objectNumber", d.number(), "effectiveDate", core.today().toString(), "changeType", type, "summary", String.valueOf(state), "state", state), by.username());
    }

    private void positionHistory(Doc d, String type, Principal by) {
        if (!B1Gate.on(core, HcmB1Config.ORG_HISTORY)) return;
        Map<String, Object> state = Data.mapOf("name", Data.str(d.data(), "title"), "parent", Data.str(d.data(), "reportsTo"), "costCentre", Data.str(d.data(), "costCentre"), "headcount", Data.lng(d.data(), "headcount"), "status", d.status(), "jobCode", Data.str(d.data(), "jobCode"));
        core.insert(ORGHISTORY, "RECORDED", null, Data.mapOf("objectKind", POSITION, "objectNumber", d.number(), "effectiveDate", core.today().toString(), "changeType", type, "summary", String.valueOf(state), "state", state), by.username());
    }

    /** The organisation structure as of a date from the history entries (units that existed and were open then). Units without an entry before the date did not exist yet. */
    public Map<String, Object> orgAsOf(LocalDate asOf) {
        Map<String, Doc> latest = new TreeMap<>();
        List<Doc> entries = new ArrayList<>(core.all(ORGHISTORY));
        entries.sort(java.util.Comparator.comparing((Doc e) -> Data.str(e.data(), "effectiveDate")).thenComparing(Doc::number));
        for (Doc e : entries) if (ORGUNIT.equals(Data.str(e.data(), "objectKind")) && !LocalDate.parse(Data.str(e.data(), "effectiveDate")).isAfter(asOf)) latest.put(Data.str(e.data(), "objectNumber"), e);
        Map<String, Long> heads = headcountAsOf(asOf, "orgUnit");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Doc> en : latest.entrySet()) {
            @SuppressWarnings("unchecked") Map<String, Object> st = en.getValue().data().get("state") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
            if (!"ACTIVE".equals(Data.str(st, "status"))) continue;
            rows.add(Data.mapOf("unit", en.getKey(), "name", Data.str(st, "name"), "unitType", Data.str(st, "unitType"), "parent", Data.str(st, "parent"), "head", Data.str(st, "head"), "headcount", heads.getOrDefault(en.getKey(), 0L)));
        }
        return Data.mapOf("asOf", asOf.toString(), "units", rows, "withoutUnit", heads.getOrDefault("(none)", 0L), "note", "Built from the organisation history entries (hcm.orghistory.enabled); a unit changed before the switch was turned on shows its first recorded state.");
    }

    // ---- scheduled employee changes (HCM-002) ---------------------------------------------------------------------------------------

    private Doc changeSave(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        LocalDate eff = HcmCore.date(Data.str(d.data(), "effectiveDate"));
        if (eff.isBefore(HcmCore.date(Data.str(emp.data(), "joiningDate")))) errors.add("The effective date is before the joining date.");
        boolean any = false;
        for (String k : List.of("positionCode", "position", "costCentre", "grade", "manager", "orgUnit", "jobCode")) if (Data.str(d.data(), k) != null) any = true;
        if (!any) errors.add("Give at least one new value: position, cost centre, grade, manager, organisation unit or job code.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc changeAct(Doc d, String action, Principal by) {
        if (!"apply".equals(action)) return d;
        if (HcmCore.date(Data.str(d.data(), "effectiveDate")).isAfter(core.today())) throw new PlatformException.Conflict("The effective date is " + Data.str(d.data(), "effectiveDate") + "; a change is not applied before it.");
        return d.put("result", applyScheduled(d, by.username(), by));
    }

    /** Applies one scheduled change to the employee; returns the outcome text and throws when the change no longer fits (employee left, position full, manager cycle...). */
    String applyScheduled(Doc change, String actor, Principal by) {
        Doc emp = core.employee(Data.str(change.data(), "employee"));
        if (!"ACTIVE".equals(emp.status())) throw new PlatformException.Conflict("Employee " + emp.number() + " has left the company.");
        Map<String, Object> p = new LinkedHashMap<>();
        for (String k : List.of("positionCode", "position", "costCentre", "grade", "manager", "orgUnit", "jobCode", "reason")) if (Data.str(change.data(), k) != null) p.put(k, Data.str(change.data(), k));
        p.put("effectiveDate", Data.str(change.data(), "effectiveDate"));
        p.put("changeType", Data.str(change.data(), "changeType"));
        Doc changed = people.employeeChangeJob(emp, p, by);
        changed = afterSave(changed, by, false);
        core.save(changed, actor);
        return "Applied to " + emp.number() + " on " + core.today();
    }

    /** The daily job (and the Apply button of a list): applies every scheduled change that has become due; a change that no longer fits is marked FAILED with the reason. */
    public Map<String, Object> applyDue(String actor) {
        Principal by = new Principal("system", actor, actor, Set.of(), Map.of());
        long applied = 0, failed = 0;
        List<Doc> due = new ArrayList<>(core.all(EMPCHANGE, "SCHEDULED"));
        due.sort(java.util.Comparator.comparing((Doc c) -> Data.str(c.data(), "effectiveDate")).thenComparing(Doc::number));
        for (Doc c : due) {
            if (HcmCore.date(Data.str(c.data(), "effectiveDate")).isAfter(core.today())) continue;
            try { String r = applyScheduled(c, actor, by); core.save(c.withStatus("APPLIED").put("result", r), actor); applied++; }
            catch (RuntimeException e) { core.save(c.withStatus("FAILED").put("result", String.valueOf(e.getMessage())), actor); failed++; }
        }
        return Data.mapOf("applied", applied, "failed", failed);
    }

    /** One employee's data as of a date, stepped back through the job history entries that carry the old values (those written before wave B1 do not). */
    public Map<String, Object> employeeAsOf(String employee, LocalDate asOf) {
        Doc e = core.employee(employee);
        Map<String, String> v = new LinkedHashMap<>();
        for (String k : PeopleService.TRACKED) v.put(k, Data.str(e.data(), k));
        long unknown = 0;
        List<Doc> hist = new ArrayList<>(core.byField(JOBHISTORY, "employee", employee));
        hist.sort(java.util.Comparator.comparing((Doc h) -> Data.str(h.data(), "effectiveDate")).thenComparing(Doc::number).reversed());
        for (Doc h : hist) {
            if (!LocalDate.parse(Data.str(h.data(), "effectiveDate")).isAfter(asOf)) continue;
            if (!(h.data().get("changes") instanceof Map<?, ?> ch)) { if (!"HIRE".equals(Data.str(h.data(), "changeType")) && !"TERMINATION".equals(Data.str(h.data(), "changeType"))) unknown++; continue; }
            for (Map.Entry<?, ?> en : ch.entrySet()) if (en.getValue() instanceof Map<?, ?> m) { String from = String.valueOf(m.get("from")); v.put(String.valueOf(en.getKey()), from.isEmpty() ? null : from); }
        }
        LocalDate joined = LocalDate.parse(Data.str(e.data(), "joiningDate")), last = Data.str(e.data(), "lastDay") == null ? null : LocalDate.parse(Data.str(e.data(), "lastDay"));
        boolean employed = !joined.isAfter(asOf) && (last == null || !last.isBefore(asOf));
        Map<String, Object> out = new LinkedHashMap<>(Data.mapOf("employee", employee, "name", Data.str(e.data(), "name"), "asOf", asOf.toString(), "employed", employed, "exact", unknown == 0, "entriesWithoutOldValues", unknown));
        out.putAll(v);
        return out;
    }

    /** Active headcount on a date grouped by an employee field as it was then (costCentre, manager, orgUnit, position, grade, department, jobCode); "(none)" when blank. */
    public Map<String, Long> headcountAsOf(LocalDate asOf, String groupBy) {
        if (!List.of(PeopleService.TRACKED).contains(groupBy)) throw new PlatformException.Invalid("Group by one of " + String.join(", ", PeopleService.TRACKED) + ".");
        Map<String, Long> out = new TreeMap<>();
        for (Doc e : core.all(EMPLOYEE)) {
            Map<String, Object> a = employeeAsOf(e.number(), asOf);
            if (!Boolean.TRUE.equals(a.get("employed"))) continue;
            String g = Data.str(a, groupBy);
            out.merge(g == null ? "(none)" : g, 1L, Long::sum);
        }
        return out;
    }

    // ---- matrix and dotted-line reporting (HCM-028) ---------------------------------------------------------------------------------

    private Doc lineSave(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        String emp = Data.str(d.data(), "employee"), mgr = Data.str(d.data(), "manager");
        core.activeEmployee(emp); core.activeEmployee(mgr);
        if (emp.equals(mgr)) errors.add("A person cannot be their own dotted-line manager.");
        if ("PROJECT".equals(Data.str(d.data(), "relation")) && Data.str(d.data(), "project") == null) errors.add("A project line names the project.");
        LocalDate from = HcmCore.date(Data.str(d.data(), "fromDate"));
        String to = Data.str(d.data(), "toDate");
        if (to != null && HcmCore.date(to).isBefore(from)) errors.add("The line ends before it starts.");
        if (mgr.equals(Data.str(core.employee(emp).data(), "manager")) && !"PROJECT".equals(Data.str(d.data(), "relation"))) errors.add(mgr + " is already the line manager of " + emp + ".");
        for (Doc o : core.byField(REPORTLINE, "employee", emp))
            if (!o.number().equals(d.number()) && "ACTIVE".equals(o.status()) && mgr.equals(Data.str(o.data(), "manager")) && Data.str(d.data(), "relation").equals(Data.str(o.data(), "relation")) && java.util.Objects.equals(Data.str(d.data(), "project"), Data.str(o.data(), "project")))
                errors.add("The same line already exists (" + o.number() + ").");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc endAct(Doc d, String action, Map<String, Object> p) {
        if (!"end".equals(action)) return d;
        LocalDate end = HcmCore.date(Data.str(p, "endDate"));
        if (end.isBefore(HcmCore.date(Data.str(d.data(), "fromDate")))) throw new PlatformException.Invalid("The end date is before the start.");
        return d.put("toDate", end.toString());
    }

    /** People who report to the manager through an ACTIVE matrix line today; with document types, only the lines that carry the right to decide them. Empty while hcm.matrix.enabled is off. */
    Set<String> matrixReportees(String manager, String[] docTypes) {
        Set<String> out = new HashSet<>();
        if (!B1Gate.on(core, HcmB1Config.MATRIX)) return out;
        LocalDate today = core.today();
        List<String> types = List.of(docTypes == null ? new String[0] : docTypes);
        for (Doc l : core.byField(REPORTLINE, "manager", manager)) {
            if (!"ACTIVE".equals(l.status())) continue;
            LocalDate from = LocalDate.parse(Data.str(l.data(), "fromDate")), to = Data.str(l.data(), "toDate") == null ? null : LocalDate.parse(Data.str(l.data(), "toDate"));
            if (from.isAfter(today) || (to != null && to.isBefore(today))) continue;
            if (types.isEmpty() || (types.contains("hcm.LEAVE") && Data.bool(l.data(), "approvesLeave")) || (types.contains("hcm.TIMESHEET") && Data.bool(l.data(), "approvesTimesheet"))) out.add(Data.str(l.data(), "employee"));
        }
        return out;
    }

    // ---- HR partner scope (HCM-024) ---------------------------------------------------------------------------------------------------

    boolean partnerSees(Principal by, String employeeNumber) {
        if (!B1Gate.on(core, HcmB1Config.PARTNER_SCOPE)) return false;
        Doc target = core.store().find(EMPLOYEE, employeeNumber).orElse(null);
        if (target == null) return false;
        for (Doc def : core.refs(R_HR_PARTNER)) {
            if (!by.username().equals(Data.str(def.data(), "login"))) continue;
            if (inScope(def, target)) return true;
            if (Data.bool(def.data(), "skipLevel")) {   // the whole downline of the people the definition covers
                Set<String> seen = new HashSet<>();
                for (String m = Data.str(target.data(), "manager"); m != null && seen.add(m); ) {
                    Doc md = core.store().find(EMPLOYEE, m).orElse(null);
                    if (md == null) break;
                    if (inScope(def, md)) return true;
                    m = Data.str(md.data(), "manager");
                }
            }
        }
        return false;
    }

    private boolean inScope(Doc def, Doc emp) {
        String v = Data.str(def.data(), "scopeValue");
        switch (String.valueOf(Data.str(def.data(), "scopeType"))) {
            case "COSTCENTRE": return v.equals(Data.str(emp.data(), "costCentre"));
            case "DEPARTMENT": return v.equals(Data.str(emp.data(), "department"));
            case "COMPANY": return v.equals(Data.str(emp.data(), "companyCode"));
            case "ORGUNIT": {
                Set<String> seen = new HashSet<>();
                for (String u = Data.str(emp.data(), "orgUnit"); u != null && seen.add(u); ) {
                    if (u.equals(v)) return true;
                    if (!Data.bool(def.data(), "includeSubUnits")) return false;
                    u = core.store().find(ORGUNIT, u).map(x -> Data.str(x.data(), "parent")).orElse(null);
                }
                return false;
            }
            default: return false;
        }
    }

    // ---- concurrent assignments (HCM-009) ------------------------------------------------------------------------------------------

    private Doc assignmentSave(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        long pct = Data.lng(d.data(), "fractionPct");
        if (pct < 1 || pct > 99) errors.add("The share is 1 to 99 percent; the main employment keeps the rest.");
        if (!org.costCentreExists(Data.str(d.data(), "costCentre"))) errors.add("Cost centre " + Data.str(d.data(), "costCentre") + " does not exist in the organisation structure.");
        LocalDate from = HcmCore.date(Data.str(d.data(), "fromDate"));
        String to = Data.str(d.data(), "toDate");
        if (to != null && HcmCore.date(to).isBefore(from)) errors.add("The assignment ends before it starts.");
        if (from.isBefore(HcmCore.date(Data.str(emp.data(), "joiningDate")))) errors.add("The assignment starts before the joining date.");
        long total = pct;
        for (Doc o : core.byField(ASSIGNMENT, "employee", emp.number())) {
            if (o.number().equals(d.number()) || !"ACTIVE".equals(o.status())) continue;
            LocalDate of = LocalDate.parse(Data.str(o.data(), "fromDate")), ot = Data.str(o.data(), "toDate") == null ? LocalDate.MAX : LocalDate.parse(Data.str(o.data(), "toDate"));
            LocalDate nt = to == null ? LocalDate.MAX : LocalDate.parse(to);
            if (!of.isAfter(nt) && !ot.isBefore(from)) total += Data.lng(o.data(), "fractionPct");
        }
        if (total > 99) errors.add("The second assignments of " + emp.number() + " would take " + total + " percent of the time in that period; the main employment must keep some.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Time split of a person today: main employment share and the active second assignments. */
    public Map<String, Object> allocation(String employee) {
        Doc emp = core.employee(employee);
        long other = 0;
        List<Object> rows = new ArrayList<>();
        for (Doc a : core.byField(ASSIGNMENT, "employee", employee)) {
            if (!"ACTIVE".equals(a.status())) continue;
            LocalDate from = LocalDate.parse(Data.str(a.data(), "fromDate")), to = Data.str(a.data(), "toDate") == null ? LocalDate.MAX : LocalDate.parse(Data.str(a.data(), "toDate"));
            boolean now = !from.isAfter(core.today()) && !to.isBefore(core.today());
            if (now) other += Data.lng(a.data(), "fractionPct");
            rows.add(Data.mapOf("assignment", a.number(), "type", Data.str(a.data(), "assignmentType"), "companyCode", Data.str(a.data(), "companyCode"), "costCentre", Data.str(a.data(), "costCentre"), "position", Data.str(a.data(), "position"), "fractionPct", Data.lng(a.data(), "fractionPct"), "from", from.toString(), "current", now));
        }
        return Data.mapOf("employee", employee, "name", Data.str(emp.data(), "name"), "mainEmploymentPct", 100 - other, "assignments", rows);
    }

    // ---- contacts and dependants (HCM-014, 015) --------------------------------------------------------------------------------------

    private Doc contactSave(Doc d, Principal by, boolean creating) {
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        ownOrHr(d, by);
        List<String> errors = new ArrayList<>();
        String type = Data.str(d.data(), "contactType");
        if (type.endsWith("ADDRESS") && Data.str(d.data(), "address") == null) errors.add("An address entry needs the address.");
        if ("EMERGENCY_CONTACT".equals(type) && (Data.str(d.data(), "contactName") == null || Data.str(d.data(), "phone") == null)) errors.add("An emergency contact needs a name and a phone number.");
        String phone = Data.str(d.data(), "phone");
        if (phone != null && !phone.matches("[0-9+()\\- ]{5,30}")) errors.add("The phone number can hold digits, spaces, + ( ) and - only (5 to 30 characters).");
        for (String k : List.of("contactName", "relationship", "address", "phone")) if (Data.str(d.data(), k) != null && (Data.str(d.data(), k).length() > 300 || Data.str(d.data(), k).matches("(?s).*[<>].*"))) errors.add(k + " is too long or contains markup.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        if (Data.bool(d.data(), "primary"))   // one primary per type: the earlier primary is demoted
            for (Doc o : core.byField(EMPCONTACT, "employee", emp.number()))
                if (!o.number().equals(d.number()) && "ACTIVE".equals(o.status()) && Data.bool(o.data(), "primary") && type.equals(Data.str(o.data(), "contactType"))) core.save(o.put("primary", false), by.username());
        return d;
    }

    private Doc dependantSave(Doc d, Principal by, boolean creating) {
        core.activeEmployee(Data.str(d.data(), "employee"));
        ownOrHr(d, by);
        List<String> errors = new ArrayList<>();
        String dob = Data.str(d.data(), "dateOfBirth");
        if (dob != null && (HcmCore.date(dob).isAfter(core.today()) || HcmCore.date(dob).getYear() < 1900)) errors.add("The date of birth is not plausible.");
        String note = Data.str(d.data(), "note");
        if (note != null && note.matches(".*\\d{8,}.*")) errors.add("The note looks like it holds an identity or account number; do not record those here.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    // ---- add-ons on EMPLOYEE and POSITION ---------------------------------------------------------------------------------------------

    @Override public Doc afterSave(Doc d, Principal by, boolean creating) {
        if (POSITION.equals(d.kind())) {
            String job = Data.str(d.data(), "jobCode");
            if (job != null && core.ref(R_JOB, job).isEmpty()) throw new PlatformException.Invalid("Job code " + job + " is not in the job catalogue.");
            if (job == null && creating && B1Gate.on(core, HcmB1Config.JOB_REQUIRED)) throw new PlatformException.Invalid("A job code is required (hcm.jobcatalogue.required).");
            positionHistory(d, creating ? "CREATED" : "CHANGED", by);
            return d;
        }
        List<String> errors = new ArrayList<>();
        String job = Data.str(d.data(), "jobCode"), unit = Data.str(d.data(), "orgUnit");
        if (job != null && core.ref(R_JOB, job).isEmpty()) errors.add("Job code " + job + " is not in the job catalogue.");
        if (job == null && creating && B1Gate.on(core, HcmB1Config.JOB_REQUIRED)) errors.add("A job code is required (hcm.jobcatalogue.required).");
        if (unit != null) { Doc u = core.store().find(ORGUNIT, unit).orElse(null); if (u == null || !"ACTIVE".equals(u.status())) errors.add("Organisation unit " + unit + " is not an active unit."); }
        if (unit == null && creating && B1Gate.on(core, HcmB1Config.ORGUNIT_REQUIRED)) errors.add("An organisation unit is required (hcm.orgunit.required).");
        String ws = Data.str(d.data(), "workSchedule");
        if (ws != null && core.ref(R_WORK_SCHEDULE, ws).isEmpty()) errors.add("Work schedule " + ws + " is not an active schedule.");
        String dob = Data.str(d.data(), "dateOfBirth");
        if (dob != null) { LocalDate b = HcmCore.date(dob); if (b.isAfter(core.today()) || b.getYear() < 1900) errors.add("The date of birth is not plausible."); }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return B1Custom.validate(core, d);
    }

    @Override public Doc takeAction(Doc d, String action, Map<String, Object> p, Principal by) {
        if (!EMPLOYEE.equals(d.kind())) return null;
        if ("changejob".equals(action) && B1Gate.on(core, HcmB1Config.EFFECTIVE) && Data.str(p, "effectiveDate") != null && HcmCore.date(Data.str(p, "effectiveDate")).isAfter(core.today())) {
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("employee", d.number());
            for (String k : List.of("effectiveDate", "changeType", "positionCode", "position", "costCentre", "grade", "manager", "orgUnit", "jobCode", "reason")) if (Data.str(p, k) != null) h.put(k, Data.str(p, k));
            Doc probe = new Doc(0, EMPCHANGE, "?", null, "SCHEDULED", null, null, null, 0, h, by.username(), core.now(), by.username(), core.now(), 0);
            changeSave(probe);   // same checks as the screen
            Doc c = core.insert(EMPCHANGE, "SCHEDULED", null, h, by.username());
            core.audit(by.username(), "EMPCHANGE_SCHEDULED", EMPCHANGE, c.number(), d.number() + " effective " + Data.str(p, "effectiveDate"));
            return d.put("scheduledChange", c.number());
        }
        if ("rehire".equals(action)) return rehire(d, p, by);
        return null;
    }

    @Override public Doc afterAction(Doc d, String action, Map<String, Object> p, Principal by) {
        if (EMPLOYEE.equals(d.kind()) && "terminate".equals(action) && Data.str(p, "exitReason") != null) {
            if (core.ref(R_EXIT_REASON, Data.str(p, "exitReason")).isEmpty()) throw new PlatformException.Invalid("Exit reason " + Data.str(p, "exitReason") + " is not an active exit reason.");
            return d.put("exitReason", Data.str(p, "exitReason"));
        }
        return d;
    }

    // ---- rehire (HCM-019) -------------------------------------------------------------------------------------------------------------

    private Doc rehire(Doc old, Map<String, Object> p, Principal by) {
        B1Gate.requireKey(core, HcmB1Config.REHIRE, "Rehire");
        if (Data.str(old.data(), "rehiredAs") != null) throw new PlatformException.Conflict(old.number() + " was already rehired as " + Data.str(old.data(), "rehiredAs") + ".");
        LocalDate join = HcmCore.date(Data.str(p, "joiningDate"));
        if (Data.str(old.data(), "lastDay") != null && join.isBefore(HcmCore.date(Data.str(old.data(), "lastDay")))) throw new PlatformException.Invalid("The new joining date is before the last working day of the earlier employment.");
        String login = Data.str(old.data(), "userName");
        if (login != null && core.employeeOf(login).isPresent()) throw new PlatformException.Conflict("Login " + login + " is already used by an active employee.");
        Map<String, Object> e = new LinkedHashMap<>();
        for (String k : List.of("name", "companyCode", "department", "grade", "email", "workCountry", "phone", "gender", "dateOfBirth", "birthdayVisible", "userName", "noticeDays", "workSchedule", "jobCode", "orgUnit")) if (old.data().get(k) != null) e.put(k, old.data().get(k));
        for (String k : List.of("costCentre", "position", "employmentType", "joiningDate", "manager", "contractEnd")) if (Data.str(p, k) != null) e.put(k, Data.str(p, k));
        e.put("previousEmployee", old.number());
        e.put("originalJoiningDate", Data.str(old.data(), "originalJoiningDate") != null ? Data.str(old.data(), "originalJoiningDate") : Data.str(old.data(), "joiningDate"));
        e.put("stint", (old.data().get("stint") == null ? 1L : Data.lng(old.data(), "stint")) + 1);
        Doc probe = new Doc(0, EMPLOYEE, "?", Data.str(e, "companyCode"), "ACTIVE", null, null, null, 0, e, by.username(), core.now(), by.username(), core.now(), 0);
        people.employeeValidate(probe, true);
        afterSave(probe, by, true);
        Doc fresh = core.insert(EMPLOYEE, "ACTIVE", Data.str(e, "companyCode"), e, by.username());
        people.history(fresh.number(), join.toString(), "HIRE", "Rehired; earlier employment " + old.number() + " (" + Data.str(old.data(), "joiningDate") + " to " + Data.str(old.data(), "lastDay") + ")", by.username());
        core.audit(by.username(), "EMPLOYEE_REHIRED", EMPLOYEE, fresh.number(), "linked to " + old.number());
        return old.put("rehiredAs", fresh.number());
    }

    /** All employments of one person (the chain of rehires, oldest first) with the service of each and in total. */
    public Map<String, Object> employmentHistory(String employee) {
        Doc cur = core.employee(employee);
        Set<String> seen = new HashSet<>();
        while (Data.str(cur.data(), "previousEmployee") != null && seen.add(cur.number())) cur = core.employee(Data.str(cur.data(), "previousEmployee"));
        List<Object> rows = new ArrayList<>();
        long days = 0;
        seen.clear();
        while (cur != null && seen.add(cur.number())) {
            LocalDate from = LocalDate.parse(Data.str(cur.data(), "joiningDate")), to = Data.str(cur.data(), "lastDay") == null ? core.today() : LocalDate.parse(Data.str(cur.data(), "lastDay"));
            long n = Math.max(0, java.time.temporal.ChronoUnit.DAYS.between(from, to) + 1);
            days += n;
            rows.add(Data.mapOf("employee", cur.number(), "status", cur.status(), "from", from.toString(), "to", Data.str(cur.data(), "lastDay"), "days", n, "position", Data.str(cur.data(), "position"), "exitReason", Data.str(cur.data(), "exitReason")));
            String next = Data.str(cur.data(), "rehiredAs");
            cur = next == null ? null : core.store().find(EMPLOYEE, next).orElse(null);
        }
        return Data.mapOf("employee", employee, "stints", rows, "totalServiceDays", days, "note", "Leave balances stay per employment: the rehire is a new contract and its leave starts with its own entitlement (add an opening balance adjustment to carry days over).");
    }

    // ---- mass change (HCM-020) ---------------------------------------------------------------------------------------------------------

    /**
     * Changes the same or different fields of many employees in one run. Every row is checked first; if any row is wrong nothing is changed (status REFUSED). With a dry run nothing is written. With an effective date in
     * the future (and hcm.effective_dating.enabled) the run creates scheduled changes instead. Fields: {@link #CHANGEABLE}.
     */
    public Map<String, Object> massChange(List<Map<String, Object>> rows, String effectiveDate, boolean dryRun, Principal by) {
        B1Gate.requireKey(core, HcmB1Config.MASS_CHANGE, "Mass change");
        long cap = core.config().number(HcmB1Config.MASS_CAP, null) <= 0 ? 200 : core.config().number(HcmB1Config.MASS_CAP, null);
        if (rows == null || rows.isEmpty()) throw new PlatformException.Invalid("Give at least one employee.");
        if (rows.size() > cap) throw new PlatformException.Invalid("A run changes at most " + cap + " employees (hcm.masschange.max_rows); split the file.");
        LocalDate eff = effectiveDate == null ? core.today() : HcmCore.date(effectiveDate);
        boolean scheduled = eff.isAfter(core.today());
        if (scheduled && !B1Gate.on(core, HcmB1Config.EFFECTIVE)) throw new PlatformException.Conflict("A future effective date needs effective dating (hcm.effective_dating.enabled).");
        List<Map<String, Object>> result = new ArrayList<>();
        Map<String, Doc> prepared = new LinkedHashMap<>();
        Map<String, Doc> before = new LinkedHashMap<>();
        Set<String> seen = new HashSet<>();
        boolean bad = false;
        for (Map<String, Object> r : rows) {
            String emp = Data.str(r, "employee");
            Map<String, Object> res = Data.mapOf("employee", emp);
            try {
                if (emp == null || !seen.add(emp)) throw new PlatformException.Invalid(emp == null ? "A row has no employee." : "Employee " + emp + " appears twice.");
                Doc e = core.activeEmployee(emp);
                Map<String, Object> m = new LinkedHashMap<>(e.data());
                Map<String, Object> changes = new LinkedHashMap<>();
                for (Map.Entry<String, Object> c : r.entrySet()) {
                    if ("employee".equals(c.getKey()) || c.getValue() == null || String.valueOf(c.getValue()).isBlank()) continue;
                    if (!CHANGEABLE.contains(c.getKey())) throw new PlatformException.Invalid("'" + c.getKey() + "' cannot be changed in bulk; allowed: " + String.join(", ", CHANGEABLE) + ".");
                    String nv = String.valueOf(c.getValue()).trim();
                    if (!nv.equals(Data.str(m, c.getKey()))) { changes.put(c.getKey(), PeopleService.change(Data.str(m, c.getKey()), nv)); m.put(c.getKey(), "noticeDays".equals(c.getKey()) ? (Object) Long.parseLong(nv) : nv); }
                }
                if (changes.isEmpty()) throw new PlatformException.Invalid("Nothing changes for " + emp + ".");
                Doc next = e.withData(m);
                if (!scheduled) { next = people.employeeValidate(next, false); next = afterSave(next, by, false); }
                else { Map<String, Object> probe = new LinkedHashMap<>(); probe.put("employee", emp); probe.put("effectiveDate", eff.toString()); for (String k : changes.keySet()) probe.put(k, Data.str(m, k)); changeSave(new Doc(0, EMPCHANGE, "?", null, "SCHEDULED", null, null, null, 0, probe, by.username(), core.now(), by.username(), core.now(), 0)); }
                prepared.put(emp, next); before.put(emp, e);
                res.put("status", "OK"); res.put("changes", changes);
            } catch (PlatformException.Invalid ex) { bad = true; res.put("status", "ERROR"); res.put("message", String.join("; ", ex.errors())); }
            catch (RuntimeException ex) { bad = true; res.put("status", "ERROR"); res.put("message", String.valueOf(ex.getMessage())); }
            result.add(res);
        }
        String status = bad ? "REFUSED" : dryRun ? "DRY_RUN" : "APPLIED";
        if (!bad && !dryRun) {
            List<Doc> done = new ArrayList<>();
            try {
                for (Map.Entry<String, Doc> en : prepared.entrySet()) {
                    Doc e = before.get(en.getKey()), n = en.getValue();
                    if (scheduled) {
                        Map<String, Object> h = new LinkedHashMap<>(); h.put("employee", e.number()); h.put("effectiveDate", eff.toString()); h.put("changeType", "OTHER"); h.put("reason", "Mass change");
                        for (String k : CHANGEABLE) if (!java.util.Objects.equals(Data.str(e.data(), k), Data.str(n.data(), k))) h.put(k, Data.str(n.data(), k));
                        core.insert(EMPCHANGE, "SCHEDULED", null, h, by.username());
                    } else {
                        Map<String, Object> ch = new LinkedHashMap<>();
                        for (String k : PeopleService.TRACKED) if (!java.util.Objects.equals(Data.str(e.data(), k), Data.str(n.data(), k))) ch.put(k, PeopleService.change(Data.str(e.data(), k), Data.str(n.data(), k)));
                        core.save(n, by.username());
                        done.add(e);
                        people.history(e.number(), eff.toString(), "OTHER", "Mass change: " + String.join(", ", ch.keySet()), by.username(), ch);
                    }
                }
            } catch (RuntimeException ex) {   // best-effort compensation where the store cannot roll back (the database transaction does it for the real store)
                for (int i = done.size() - 1; i >= 0; i--) { Doc cur = core.employee(done.get(i).number()); core.save(cur.withData(done.get(i).data()), by.username()); }
                throw ex;
            }
        }
        core.audit(by.username(), "EMPLOYEE_MASS_CHANGE", EMPLOYEE, "-", status + ", " + rows.size() + " row(s), effective " + eff);
        return Data.mapOf("status", status, "rows", result, "effectiveDate", eff.toString(), "scheduled", scheduled, "count", (long) rows.size());
    }
}
