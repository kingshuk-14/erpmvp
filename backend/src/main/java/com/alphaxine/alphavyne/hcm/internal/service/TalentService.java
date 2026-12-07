package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Competencies and gaps (HCM-018), succession planning (HCM-017) and individual development plans. */
@Service
public class TalentService implements KindService {
    private final HcmCore core;

    public TalentService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(CASSESS, SUCCESSION, IDP); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case CASSESS -> assessment(d, by);
            case SUCCESSION -> succession(d, creating);
            default -> idp(d);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) { return d; }

    private Doc assessment(Doc d, Principal by) {
        String emp = Data.str(d.data(), "employee");
        core.activeEmployee(emp);
        long lvl = Data.lng(d.data(), "level");
        if (lvl < 1 || lvl > 5) throw new PlatformException.Invalid("The level is from 1 to 5.");
        if (HcmCore.date(Data.str(d.data(), "assessedOn")).isAfter(core.today())) throw new PlatformException.Invalid("The assessment date is in the future.");
        boolean self = "SELF".equals(Data.str(d.data(), "source"));
        Doc me = core.employeeOf(by).orElse(null);
        if (!core.isAll(by) && (me == null || (self ? !me.number().equals(emp) : !core.teamOf(me.number()).contains(emp)))) throw new PlatformException.Forbidden(self ? "A self-assessment is about yourself." : "Assessments are made by the person's manager (or HR).");
        return d;
    }

    /** Latest assessed level per competency of an employee (the latest date wins; the later number breaks a tie). */
    Map<String, Long> levels(String employee) {
        Map<String, Doc> latest = new LinkedHashMap<>();
        for (Doc a : core.byField(CASSESS, "employee", employee)) {
            String c = Data.str(a.data(), "competency");
            Doc cur = latest.get(c);
            String key = Data.str(a.data(), "assessedOn") + a.number(), curKey = cur == null ? "" : Data.str(cur.data(), "assessedOn") + cur.number();
            if (cur == null || key.compareTo(curKey) > 0) latest.put(c, a);
        }
        Map<String, Long> out = new LinkedHashMap<>();
        latest.forEach((k, v) -> out.put(k, Data.lng(v.data(), "level")));
        return out;
    }

    /** Competency gaps of an employee against the requirements of a position (default: their own). */
    public List<Map<String, Object>> gaps(String employee, String positionCode) {
        Doc e = core.employee(employee);
        String pos = positionCode != null ? positionCode : Data.str(e.data(), "positionCode");
        if (pos == null) throw new PlatformException.Invalid("Employee " + employee + " has no position, and none was given.");
        Map<String, Long> have = levels(employee);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : core.refs(R_ROLE_COMPETENCY).stream().sorted(java.util.Comparator.comparing(Doc::number)).toList()) {
            if (!pos.equals(Data.str(r.data(), "positionCode"))) continue;
            String comp = Data.str(r.data(), "competency");
            long req = Data.lng(r.data(), "requiredLevel"), cur = have.getOrDefault(comp, 0L);
            out.add(Data.mapOf("competency", comp, "required", req, "current", cur, "gap", Math.max(0, req - cur), "assessed", have.containsKey(comp)));
        }
        return out;
    }

    /** Proposed development-plan lines: each gap with the courses of the catalogue that develop the competency. The proposal is not saved. */
    public Map<String, Object> suggestPlan(String employee, String targetPosition) {
        List<Object> lines = new ArrayList<>();
        for (Map<String, Object> g : gaps(employee, targetPosition)) {
            if (((Number) g.get("gap")).longValue() == 0) continue;
            String comp = (String) g.get("competency");
            List<String> courses = core.refs(R_COURSE).stream().filter(c -> comp.equals(Data.str(c.data(), "competency"))).map(Doc::number).sorted().toList();
            lines.add(Data.mapOf("competency", comp, "currentLevel", g.get("current"), "targetLevel", g.get("required"), "course", courses.isEmpty() ? null : courses.get(0), "suggestedCourses", courses,
                    "action", courses.isEmpty() ? "Agree a development action with your manager" : "Complete course " + courses.get(0)));
        }
        return Data.mapOf("employee", employee, "targetPosition", targetPosition == null ? Data.str(core.employee(employee).data(), "positionCode") : targetPosition, "lines", lines);
    }

    /**
     * Career-path graph (HCM-018) from the position of an employee along the "next positions" configured on positions, up to {@code depth} steps (at most 5). Each node carries the competency
     * gaps of the employee against that position (count and total levels missing), so the graph shows how far away every step is; edges are the configured moves.
     */
    public Map<String, Object> careerPath(String employee, int depth) {
        Doc e = core.employee(employee);
        String start = Data.str(e.data(), "positionCode");
        if (start == null) throw new PlatformException.Invalid("Employee " + employee + " has no position.");
        int max = Math.max(1, Math.min(5, depth));
        Map<String, Map<String, Object>> nodes = new LinkedHashMap<>();
        List<Object> edges = new ArrayList<>();
        java.util.ArrayDeque<String> queue = new java.util.ArrayDeque<>();
        nodes.put(start, node(employee, start, 0));
        queue.add(start);
        while (!queue.isEmpty()) {
            String cur = queue.poll();
            int d = ((Number) nodes.get(cur).get("depth")).intValue();
            if (d >= max) continue;
            Doc p = core.store().find(POSITION, cur).orElse(null);
            if (p == null) continue;
            for (String n : HcmCore.csv(Data.str(p.data(), "nextPositions"))) {
                if (core.store().find(POSITION, n).isEmpty()) continue;
                edges.add(Data.mapOf("from", cur, "to", n));
                if (!nodes.containsKey(n)) { nodes.put(n, node(employee, n, d + 1)); queue.add(n); }
            }
        }
        return Data.mapOf("employee", employee, "name", Data.str(e.data(), "name"), "start", start, "nodes", new ArrayList<>(nodes.values()), "edges", edges);
    }

    private Map<String, Object> node(String employee, String position, int depth) {
        Doc p = core.store().find(POSITION, position).orElseThrow();
        List<Map<String, Object>> g = gaps(employee, position);
        long total = g.stream().mapToLong(x -> ((Number) x.get("gap")).longValue()).sum(), missing = g.stream().filter(x -> ((Number) x.get("gap")).longValue() > 0).count();
        return Data.mapOf("position", position, "title", Data.str(p.data(), "title"), "jobFamily", Data.str(p.data(), "jobFamily"), "depth", (long) depth, "requirements", (long) g.size(), "gapCount", missing, "gapLevels", total,
                "ready", g.size() > 0 && missing == 0);
    }

    private Doc idp(Doc d) {
        List<String> errors = new ArrayList<>();
        core.activeEmployee(Data.str(d.data(), "employee"));
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            long cur = Data.lng(l, "currentLevel"), tgt = Data.lng(l, "targetLevel");
            if (cur < 0 || cur > 5 || tgt < 1 || tgt > 5) errors.add("Line " + i + ": levels are from 1 to 5 (current may be 0 = not assessed).");
            else if (tgt <= cur) errors.add("Line " + i + ": the target level is not above the current level.");
            if (Data.str(l, "dueDate") != null) HcmCore.date(Data.str(l, "dueDate"));
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc succession(Doc d, boolean creating) {
        List<String> errors = new ArrayList<>();
        String posNo = Data.str(d.data(), "position");
        Doc pos = core.store().find(POSITION, posNo).orElseThrow();
        if (!"ACTIVE".equals(pos.status())) errors.add("Position " + posNo + " is closed.");
        if (core.ref(R_TALENT_POOL, Data.str(d.data(), "pool") == null ? "" : Data.str(d.data(), "pool")).isEmpty() && Data.str(d.data(), "pool") != null) errors.add("The talent pool is not active.");
        for (Doc o : core.byField(SUCCESSION, "position", posNo)) if (!o.number().equals(d.number()) && "ACTIVE".equals(o.status())) throw new PlatformException.Conflict("Position " + posNo + " already has the active plan " + o.number() + ".");
        Set<String> incumbents = new HashSet<>();
        for (Doc e : core.byField(EMPLOYEE, "positionCode", posNo)) if ("ACTIVE".equals(e.status())) incumbents.add(e.number());
        Set<String> seen = new HashSet<>();
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            String s = Data.str(l, "successor");
            if (!"ACTIVE".equals(core.employee(s).status())) errors.add("Line " + i + ": " + s + " has left the company.");
            if (incumbents.contains(s)) errors.add("Line " + i + ": " + s + " is the incumbent of the position.");
            if (!seen.add(s)) errors.add("Line " + i + ": " + s + " is listed twice.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Succession coverage of a company's positions, critical ones first, with the position hierarchy depth for an org-chart style view. */
    public Map<String, Object> successionOverview(String company) {
        List<Object> rows = new ArrayList<>();
        long atRisk = 0;
        List<Doc> positions = core.all(POSITION, "ACTIVE").stream().filter(p -> company.equals(p.companyCode())).sorted((a, b) -> {
            int c = Boolean.compare(Data.bool(b.data(), "critical"), Data.bool(a.data(), "critical"));
            return c != 0 ? c : a.number().compareTo(b.number());
        }).toList();
        for (Doc p : positions) {
            List<Object> inc = new ArrayList<>(), succ = new ArrayList<>();
            for (Doc e : core.byField(EMPLOYEE, "positionCode", p.number())) if ("ACTIVE".equals(e.status())) inc.add(Data.mapOf("employee", e.number(), "name", Data.str(e.data(), "name")));
            boolean ready = false;
            String plan = null;
            for (Doc s : core.byField(SUCCESSION, "position", p.number())) {
                if (!"ACTIVE".equals(s.status())) continue;
                plan = s.number();
                for (Map<String, Object> l : Data.lines(s.data())) {
                    if ("READY_NOW".equals(Data.str(l, "readiness")) && "ACTIVE".equals(core.employee(Data.str(l, "successor")).status())) ready = true;
                    succ.add(Data.mapOf("employee", Data.str(l, "successor"), "name", Data.str(core.employee(Data.str(l, "successor")).data(), "name"), "readiness", Data.str(l, "readiness")));
                }
            }
            boolean critical = Data.bool(p.data(), "critical");
            String coverage = ready ? "COVERED" : critical ? "AT_RISK" : "NO_READY_SUCCESSOR";
            if ("AT_RISK".equals(coverage)) atRisk++;
            int depth = 0;
            for (String cur = Data.str(p.data(), "reportsTo"); cur != null && depth < 30; depth++) cur = core.store().find(POSITION, cur).map(x -> Data.str(x.data(), "reportsTo")).orElse(null);
            rows.add(Data.mapOf("position", p.number(), "title", Data.str(p.data(), "title"), "critical", critical, "depth", (long) depth, "reportsTo", Data.str(p.data(), "reportsTo"), "incumbents", inc, "successors", succ, "plan", plan, "coverage", coverage));
        }
        return Data.mapOf("company", company, "rows", rows, "criticalAtRisk", atRisk);
    }
}
