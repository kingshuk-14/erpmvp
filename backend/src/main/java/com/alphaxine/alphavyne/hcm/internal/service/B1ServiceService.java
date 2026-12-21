package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmB1Kinds.*;
import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmB1Config;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * Wave B1 lifecycle and service: exit interviews (HCM-069), assets (HCM-125), policies and acknowledgement (HCM-109), announcements and celebrations (HCM-110), HR helpdesk (HCM-108),
 * headcount budget (HCM-122) and the employee directory (HCM-111). Adds to RESIGNATION: the exit interview is scheduled when HR confirms the last day, and issued assets can block completion.
 */
@Service
public class B1ServiceService implements KindService, KindAddOn {
    private static final Set<String> OWN = Set.of(EXITINT, EMPASSET, POLICY, POLICYACK, ANNOUNCEMENT, HRCASE);
    private final HcmCore core;
    private final ScopeService scope;

    public B1ServiceService(HcmCore core, ScopeService scope) { this.core = core; this.scope = scope; }

    @Override public Set<String> kinds() { return OWN; }

    @Override public Set<String> addOnKinds() { return Set.of(RESIGNATION); }

    private static boolean has(Map<String, Object> m, String k) { return Data.str(m, k) != null; }

    // ---- save and actions ---------------------------------------------------------------------------------------------------------

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        B1Gate.require(core, d.kind());
        return switch (d.kind()) {
            case EXITINT -> exitSave(d);
            case EMPASSET -> assetSave(d, creating);
            case POLICY -> d;
            case POLICYACK -> { if (creating) throw new PlatformException.Invalid("Acknowledgement requests are created by the system when a policy is published."); yield d; }
            case ANNOUNCEMENT -> announcementSave(d);
            default -> caseSave(d, by, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        B1Gate.require(core, d.kind());
        return switch (d.kind()) {
            case EXITINT -> exitAct(d, action, by);
            case EMPASSET -> assetAct(d, action, p, by);
            case POLICY -> policyAct(d, action, by);
            case POLICYACK -> ackAct(d, by);
            case ANNOUNCEMENT -> d;
            default -> caseAct(d, action, p, by);
        };
    }

    // exit interview
    private Doc exitSave(Doc d) {
        core.employee(Data.str(d.data(), "employee"));
        String rc = Data.str(d.data(), "reasonCode");
        if (rc != null && core.ref(R_EXIT_REASON, rc).isEmpty()) throw new PlatformException.Invalid("Exit reason " + rc + " does not exist.");
        if (Data.str(d.data(), "interviewer") != null && Data.str(d.data(), "interviewer").equals(Data.str(d.data(), "employee"))) throw new PlatformException.Invalid("The interviewer cannot be the person leaving.");
        return d;
    }

    private Doc exitAct(Doc d, String action, Principal by) {
        if ("complete".equals(action)) {
            if (!has(d.data(), "interviewDate") || !has(d.data(), "reasonCode")) throw new PlatformException.Invalid("Enter the interview date and the main reason for leaving before completing the interview.");
            Doc emp = core.employee(Data.str(d.data(), "employee"));   // the reason feeds the attrition report when the termination did not carry one
            if (Data.str(emp.data(), "exitReason") == null) core.save(emp.put("exitReason", Data.str(d.data(), "reasonCode")), by.username());
        }
        return d;
    }

    // assets
    private Doc assetSave(Doc d, boolean creating) {
        if (creating) core.activeEmployee(Data.str(d.data(), "employee"));
        String at = Data.str(d.data(), "assetType");
        if (core.ref(R_ASSET_TYPE, at).isEmpty()) throw new PlatformException.Invalid("Asset type " + at + " does not exist.");
        if (LocalDate.parse(Data.str(d.data(), "issuedOn")).isAfter(core.today())) throw new PlatformException.Invalid("The issue date cannot be in the future.");
        return d;
    }

    private Doc assetAct(Doc d, String action, Map<String, Object> p, Principal by) {
        if ("return".equals(action)) {
            LocalDate r = HcmCore.date(Data.str(p, "returnedOn"));
            if (r.isBefore(LocalDate.parse(Data.str(d.data(), "issuedOn"))) || r.isAfter(core.today())) throw new PlatformException.Invalid("The return date must lie between the issue date and today.");
        } else core.audit(by.username(), "ASSET_LOST", EMPASSET, d.number(), Data.str(d.data(), "employee") + " " + Data.str(p, "reason"));
        return d;
    }

    /** Assets still with the person (HCM-125). */
    public List<Doc> assetsHeld(String employee) { return core.byField(EMPASSET, "employee", employee).stream().filter(a -> "ISSUED".equals(a.status())).toList(); }

    @Override public Doc takeAction(Doc d, String action, Map<String, Object> p, Principal by) {
        if (RESIGNATION.equals(d.kind()) && "complete".equals(action) && core.config().bool(HcmB1Config.ASSET_BLOCK, null)) {
            List<Doc> held = assetsHeld(Data.str(d.data(), "employee"));
            if (!held.isEmpty()) throw new PlatformException.Conflict(held.size() + " issued asset(s) are still with " + Data.str(d.data(), "employee") + " (" + held.get(0).number() + "…); record them as returned or lost first.");
        }
        return null;
    }

    @Override public Doc afterAction(Doc d, String action, Map<String, Object> p, Principal by) {
        if (RESIGNATION.equals(d.kind()) && "hrapprove".equals(action) && core.config().bool("hcm.exit_interview.enabled", null)) {
            String emp = Data.str(d.data(), "employee");
            boolean exists = core.byField(EXITINT, "employee", emp).stream().anyMatch(x -> d.number().equals(Data.str(x.data(), "resignation")) && !"WAIVED".equals(x.status()));
            if (!exists) core.insert(EXITINT, "SCHEDULED", null, Data.mapOf("employee", emp, "resignation", d.number()), by.username());
        }
        return d;
    }

    // policies
    private Doc policyAct(Doc d, String action, Principal by) {
        if (!"publish".equals(action)) return d;
        int created = 0;
        if (Data.bool(d.data(), "requiresAck")) for (Doc e : core.all(EMPLOYEE, "ACTIVE")) if (newAck(d, e.number(), by.username())) created++;
        core.audit(by.username(), "POLICY_PUBLISHED", POLICY, d.number(), created + " acknowledgement request(s)");
        return d.put("publishedOn", core.today().toString());
    }

    private boolean newAck(Doc policy, String employee, String actor) {
        for (Doc a : core.byField(POLICYACK, "employee", employee)) if (policy.number().equals(Data.str(a.data(), "policy")) && "PENDING".equals(a.status())) return false;
        core.insert(POLICYACK, "PENDING", null, Data.mapOf("employee", employee, "policy", policy.number(), "dueDate", Data.str(policy.data(), "effectiveDate")), actor);
        return true;
    }

    private Doc ackAct(Doc d, Principal by) {
        if (!scope.isSelf(by, Data.str(d.data(), "employee"))) throw new PlatformException.Forbidden("Only the person can acknowledge a policy for themselves.");
        core.audit(by.username(), "POLICY_ACKNOWLEDGED", POLICYACK, d.number(), Data.str(d.data(), "policy"));
        return d.put("acknowledgedOn", core.today().toString());
    }

    /** Asks the people whose acknowledgement is older than hcm.policy.reack_days to acknowledge again (0 = never). Called by the daily job. */
    public int reack(String actor) {
        long days = core.config().number(HcmB1Config.POLICY_REACK_DAYS, null);
        if (days <= 0 || !core.config().bool("hcm.policy.enabled", null)) return 0;
        int n = 0;
        for (Doc p : core.all(POLICY, "PUBLISHED")) {
            if (!Data.bool(p.data(), "requiresAck")) continue;
            for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
                LocalDate last = null; boolean pending = false;
                for (Doc a : core.byField(POLICYACK, "employee", e.number())) {
                    if (!p.number().equals(Data.str(a.data(), "policy"))) continue;
                    if ("PENDING".equals(a.status())) pending = true;
                    else if (Data.str(a.data(), "acknowledgedOn") != null) { LocalDate x = LocalDate.parse(Data.str(a.data(), "acknowledgedOn")); if (last == null || x.isAfter(last)) last = x; }
                }
                if (!pending && last != null && ChronoUnit.DAYS.between(last, core.today()) >= days && newAck(p, e.number(), actor)) n++;
            }
        }
        return n;
    }

    public Map<String, Object> policyReport(String policy) {
        Doc p = core.store().find(POLICY, policy).orElseThrow(() -> new PlatformException.Invalid("Policy " + policy + " does not exist."));
        long acked = 0; List<String> open = new ArrayList<>();
        for (Doc a : core.byField(POLICYACK, "policy", policy)) { if ("ACKNOWLEDGED".equals(a.status())) acked++; else open.add(Data.str(a.data(), "employee")); }
        return Data.mapOf("policy", policy, "title", Data.str(p.data(), "title"), "version", Data.str(p.data(), "version"), "acknowledged", acked, "outstanding", (long) open.size(), "outstandingEmployees", open);
    }

    // announcements
    private Doc announcementSave(Doc d) {
        String from = Data.str(d.data(), "showFrom"), to = Data.str(d.data(), "showUntil");
        if (from != null && to != null && LocalDate.parse(to).isBefore(LocalDate.parse(from))) throw new PlatformException.Invalid("Show until cannot be before show from.");
        return d;
    }

    /** What every employee sees: published announcements inside their window. */
    public List<Doc> currentAnnouncements() {
        String t = core.today().toString();
        return core.all(ANNOUNCEMENT, "PUBLISHED").stream().filter(a -> (Data.str(a.data(), "showFrom") == null || Data.str(a.data(), "showFrom").compareTo(t) <= 0) && (Data.str(a.data(), "showUntil") == null || Data.str(a.data(), "showUntil").compareTo(t) >= 0)).toList();
    }

    /** Work anniversaries of everyone and birthdays of people who opted in, inside the window (HCM-110). Day and month only: no birth year is shown. */
    public List<Map<String, Object>> celebrations() {
        B1Gate.requireKey(core, HcmB1Config.BIRTHDAYS, "Celebrations");
        long win = Math.max(1, core.config().number(HcmB1Config.ANNOUNCE_DAYS, null));
        LocalDate today = core.today();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            String j = Data.str(e.data(), "originalJoiningDate") != null ? Data.str(e.data(), "originalJoiningDate") : Data.str(e.data(), "joiningDate");
            LocalDate ann = next(LocalDate.parse(j), today);
            long years = ann.getYear() - LocalDate.parse(j).getYear();
            if (years >= 1 && ChronoUnit.DAYS.between(today, ann) <= win) out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "type", "ANNIVERSARY", "date", ann.toString(), "years", years));
            if (Data.bool(e.data(), "birthdayVisible") && Data.str(e.data(), "dateOfBirth") != null) {
                LocalDate b = next(LocalDate.parse(Data.str(e.data(), "dateOfBirth")), today);
                if (ChronoUnit.DAYS.between(today, b) <= win) out.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name"), "type", "BIRTHDAY", "date", b.toString()));
            }
        }
        out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("date"))).thenComparing(m -> String.valueOf(m.get("name"))));
        return out;
    }

    private static LocalDate next(LocalDate original, LocalDate today) {
        int md = original.getMonthValue() == 2 && original.getDayOfMonth() == 29 && !java.time.Year.isLeap(today.getYear()) ? 28 : original.getDayOfMonth();
        LocalDate c = LocalDate.of(today.getYear(), original.getMonthValue(), md);
        return c.isBefore(today) ? c.plusYears(1).withDayOfMonth(Math.min(original.getDayOfMonth(), c.plusYears(1).lengthOfMonth())) : c;
    }

    // HR helpdesk
    private Doc caseSave(Doc d, Principal by, boolean creating) {
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        if (creating && !core.isAll(by) && !scope.isSelf(by, emp.number())) throw new PlatformException.Forbidden("You raise a case for yourself; HR raises one for anyone.");
        String cat = Data.str(d.data(), "category");
        Doc c = core.ref(R_CASE_CATEGORY, cat).orElseThrow(() -> new PlatformException.Invalid("Category " + cat + " does not exist."));
        if (creating) {
            long sla = c.data().get("slaHours") != null ? Data.lng(c.data(), "slaHours") : core.config().number(HcmB1Config.HELPDESK_SLA_HOURS, null);
            Map<String, Object> m = new LinkedHashMap<>(d.data());
            if (sla > 0) m.put("dueDate", core.today().plusDays((sla + 23) / 24).toString());
            String h = Data.str(c.data(), "handlerLogin");
            if (h != null && core.employeeOf(h).isPresent()) m.put("handler", core.employeeOf(h).get().number());
            return d.withData(m);
        }
        return d;
    }

    private Doc caseAct(Doc d, String action, Map<String, Object> p, Principal by) {
        String req = Data.str(d.data(), "employee");
        switch (action) {
            case "assign" -> { core.activeEmployee(Data.str(p, "handler")); return d.put("handler", Data.str(p, "handler")); }
            case "resolve" -> { return d.put("resolution", Data.str(p, "resolution")).put("resolvedOn", core.today().toString()); }
            default -> { if (!core.isAll(by) && !scope.isSelf(by, req)) throw new PlatformException.Forbidden("Only the person who raised the case or HR can do this."); return d; }
        }
    }

    public Map<String, Object> helpdeskReport() {
        Map<String, Map<String, Long>> byCat = new TreeMap<>();
        long overdue = 0, resolved = 0, days = 0;
        String today = core.today().toString();
        for (Doc c : core.all(HRCASE)) {
            Map<String, Long> m = byCat.computeIfAbsent(Data.str(c.data(), "category"), k -> new TreeMap<>());
            m.merge(c.status(), 1L, Long::sum);
            if (List.of("OPEN", "IN_PROGRESS").contains(c.status()) && Data.str(c.data(), "dueDate") != null && Data.str(c.data(), "dueDate").compareTo(today) < 0) overdue++;
            if (Data.str(c.data(), "resolvedOn") != null && c.createdAt() != null) { resolved++; days += ChronoUnit.DAYS.between(c.createdAt().atZone(java.time.ZoneOffset.UTC).toLocalDate(), LocalDate.parse(Data.str(c.data(), "resolvedOn"))); }
        }
        return Data.mapOf("byCategory", byCat, "overdue", overdue, "resolved", resolved, "averageDaysToResolve", resolved == 0 ? 0 : (double) days / resolved);
    }

    // attrition (HCM-069)
    public Map<String, Object> attritionReport(LocalDate from, LocalDate to) {
        long leavers = 0; Map<String, Long> byReason = new TreeMap<>(), byKind = new TreeMap<>();
        for (Doc e : core.all(EMPLOYEE, "TERMINATED")) {
            String last = Data.str(e.data(), "lastDay");
            if (last == null || LocalDate.parse(last).isBefore(from) || LocalDate.parse(last).isAfter(to)) continue;
            leavers++;
            String rc = Data.str(e.data(), "exitReason");
            byReason.merge(rc == null ? "(not recorded)" : rc, 1L, Long::sum);
            String kind = rc == null ? "(not recorded)" : core.ref(R_EXIT_REASON, rc).map(r -> Data.str(r.data(), "kind")).orElse("(unknown)");
            byKind.merge(kind, 1L, Long::sum);
        }
        long start = headcountOn(from), end = headcountOn(to);
        double avg = (start + end) / 2.0;
        return Data.mapOf("from", from.toString(), "to", to.toString(), "leavers", leavers, "headcountStart", start, "headcountEnd", end, "attritionPct", avg == 0 ? 0.0 : Math.round(leavers * 10000.0 / avg) / 100.0, "byReason", byReason, "byKind", byKind);
    }

    private long headcountOn(LocalDate d) {
        long n = 0;
        for (Doc e : core.all(EMPLOYEE)) {
            if (LocalDate.parse(Data.str(e.data(), "joiningDate")).isAfter(d)) continue;
            String last = Data.str(e.data(), "lastDay");
            if ("TERMINATED".equals(e.status()) && last != null && !LocalDate.parse(last).isAfter(d)) continue;
            n++;
        }
        return n;
    }

    // headcount budget (HCM-122) and directory (HCM-111)
    public List<Map<String, Object>> headcountBudget(int year) {
        B1Gate.requireKey(core, HcmB1Config.HC_BUDGET, "The headcount budget");
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Doc b : core.refs(R_HC_BUDGET)) {
            if (Data.lng(b.data(), "year") != year) continue;
            String sc = Data.str(b.data(), "scope");
            long filled = core.all(EMPLOYEE, "ACTIVE").stream().filter(e -> sc.equals(Data.str(e.data(), "costCentre")) || sc.equals(Data.str(e.data(), "orgUnit"))).count();
            long approved = Data.lng(b.data(), "approvedHeads");
            rows.add(Data.mapOf("scope", sc, "year", (long) year, "approved", approved, "filled", filled, "open", Math.max(0, approved - filled), "over", Math.max(0, filled - approved)));
        }
        return rows;
    }

    public List<Map<String, Object>> directory(String q) {
        B1Gate.requireKey(core, HcmB1Config.DIRECTORY, "The employee directory");
        String needle = q == null ? "" : q.trim().toLowerCase();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
            String name = String.valueOf(Data.str(e.data(), "name")), pos = String.valueOf(Data.str(e.data(), "position")), dep = String.valueOf(Data.str(e.data(), "department"));
            if (!needle.isEmpty() && !(name + " " + pos + " " + dep).toLowerCase().contains(needle)) continue;
            out.add(Data.mapOf("employee", e.number(), "name", name, "position", Data.str(e.data(), "position"), "department", Data.str(e.data(), "department"), "email", Data.str(e.data(), "email"), "manager", Data.str(e.data(), "manager")));
        }
        out.sort(Comparator.comparing(m -> String.valueOf(m.get("name"))));
        return out.size() > 500 ? out.subList(0, 500) : out;
    }

    // lifecycle trail (HCM-126) and workforce projection (HCM-096)
    private static final List<String> TRAIL_KINDS = List.of(JOBHISTORY, EMPCHANGE, ASSIGNMENT, RESIGNATION, EXITINT, EMPASSET, TRAINREQ, LEARNPLAN, REVIEW);

    /** One timeline of what happened to a person: joining, job changes, assignments, resignation, exit, assets, training and reviews, oldest first. Salary, bank, grievance and improvement plans are not part of it. */
    public List<Map<String, Object>> lifecycle(Principal by, String employee) {
        B1Gate.requireKey(core, HcmB1Config.LIFECYCLE, "The lifecycle trail");
        if (!scope.canSeeEmployee(by, employee)) throw new PlatformException.Forbidden("You can see your own timeline and those of the people who report to you.");
        Doc e = core.employee(employee);
        List<Map<String, Object>> out = new ArrayList<>();
        out.add(Data.mapOf("date", Data.str(e.data(), "joiningDate"), "kind", EMPLOYEE, "number", employee, "status", e.status(), "summary", "Joined as " + Data.str(e.data(), "position")));
        for (String k : TRAIL_KINDS) for (Doc d : core.byField(k, "employee", employee)) {
            if (!scope.visible(by, d)) continue;
            String date = Data.str(d.data(), "effectiveDate") != null ? Data.str(d.data(), "effectiveDate") : Data.str(d.data(), "date") != null ? Data.str(d.data(), "date") : d.createdAt() == null ? core.today().toString() : d.createdAt().atZone(java.time.ZoneOffset.UTC).toLocalDate().toString();
            String sum = Data.str(d.data(), "summary") != null ? Data.str(d.data(), "summary") : Data.str(d.data(), "changeType") != null ? Data.str(d.data(), "changeType") : Data.str(d.data(), "title") != null ? Data.str(d.data(), "title") : Data.str(d.data(), "description") != null ? Data.str(d.data(), "description") : d.status();
            out.add(Data.mapOf("date", date, "kind", k, "number", d.number(), "status", d.status(), "summary", sum));
        }
        if (Data.str(e.data(), "lastDay") != null) out.add(Data.mapOf("date", Data.str(e.data(), "lastDay"), "kind", EMPLOYEE, "number", employee, "status", e.status(), "summary", "Last working day"));
        out.sort(Comparator.comparing((Map<String, Object> m) -> String.valueOf(m.get("date"))).thenComparing(m -> String.valueOf(m.get("kind"))));
        return out;
    }

    /** Month-by-month headcount from a plan scenario: hires per month and attrition in basis points of the headcount per month, starting from today's active headcount (or the scenario's own start). */
    public List<Map<String, Object>> forecast(String scenario) {
        B1Gate.requireKey(core, HcmB1Config.WORKFORCE_FORECAST, "The workforce projection");
        Doc sc = core.ref(R_PLAN_SCENARIO, scenario).orElseThrow(() -> new PlatformException.Invalid("Plan scenario " + scenario + " does not exist."));
        long months = Math.min(36, Math.max(1, Data.lng(sc.data(), "months"))), hires = sc.data().get("monthlyHires") == null ? 0 : Data.lng(sc.data(), "monthlyHires"), bp = sc.data().get("monthlyAttritionBp") == null ? 0 : Data.lng(sc.data(), "monthlyAttritionBp");
        if (bp < 0 || bp > 10_000 || hires < 0) throw new PlatformException.Invalid("Hires and attrition cannot be negative; attrition is at most 10000 basis points a month.");
        long heads = sc.data().get("startHeads") != null ? Data.lng(sc.data(), "startHeads") : core.all(EMPLOYEE, "ACTIVE").size();
        // HCM-096 cost: only from the planner's own per-head assumption; never read from payroll or salary records
        Long perHead = sc.data().get("avgMonthlyCost") == null ? null : Data.lng(sc.data(), "avgMonthlyCost");
        long perHire = sc.data().get("costPerHire") == null ? 0 : Data.lng(sc.data(), "costPerHire");
        if ((perHead != null && perHead < 0) || perHire < 0) throw new PlatformException.Invalid("Costs cannot be negative.");
        List<Map<String, Object>> out = new ArrayList<>();
        java.time.YearMonth ym = java.time.YearMonth.from(core.today());
        long cumulative = 0;
        for (long i = 1; i <= months; i++) {
            long left = Math.round(heads * bp / 10_000.0);
            heads = heads + hires - left;
            Map<String, Object> row = Data.mapOf("month", ym.plusMonths(i).toString(), "hires", hires, "leavers", left, "headcount", heads);
            if (perHead != null) {
                long cost = Math.addExact(Math.multiplyExact(heads, perHead), Math.multiplyExact(hires, perHire));
                cumulative = Math.addExact(cumulative, cost);
                row.put("cost", cost);
                row.put("cumulativeCost", cumulative);
            }
            out.add(row);
        }
        return out;
    }
}
