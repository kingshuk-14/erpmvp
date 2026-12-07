package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

/** Goals with alignment and check-ins (HCM-012), feedback (HCM-013), review cycles with calibration and 9-box (HCM-014). */
@Service
public class PerformanceService implements KindService {
    private final HcmCore core;

    public PerformanceService(HcmCore core) { this.core = core; }

    @Override public Set<String> kinds() { return Set.of(GOAL, CHECKIN, FEEDBACK, RCYCLE, REVIEW); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case GOAL -> goal(d, by);
            case CHECKIN -> checkin(d, by, creating);
            case FEEDBACK -> feedback(d, by);
            case RCYCLE -> cycle(d);
            default -> review(d, by, creating);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (d.kind()) {
            case GOAL -> goalAct(d, action);
            case RCYCLE -> cycleAct(d, action, by);
            case REVIEW -> reviewAct(d, action, p, by);
            default -> d;
        };
    }

    private boolean isMe(Principal by, String employee) { return core.employeeOf(by).map(e -> e.number().equals(employee)).orElse(false); }

    // ---- goals ----------------------------------------------------------------------------------------------------------------------------------

    private Doc goal(Doc d, Principal by) {
        List<String> errors = new ArrayList<>();
        String level = Data.str(d.data(), "level"), emp = Data.str(d.data(), "employee"), parent = Data.str(d.data(), "parentGoal");
        if ("INDIVIDUAL".equals(level) && emp == null) errors.add("An individual goal needs an owner.");
        if (!"INDIVIDUAL".equals(level) && emp != null) errors.add("Only individual goals have an owner.");
        if (emp != null) {
            core.activeEmployee(emp);
            Doc me = core.employeeOf(by).orElse(null);
            boolean manager = me != null && core.teamOf(me.number()).contains(emp);
            if (!core.isAll(by) && !isMe(by, emp) && !manager) throw new PlatformException.Forbidden("You can set goals for yourself and the people who report to you.");
        } else if (!core.isAll(by)) throw new PlatformException.Forbidden("Company and department goals are set by HR.");
        long w = d.data().containsKey("weight") ? Data.lng(d.data(), "weight") : 0;
        if (w < 0 || w > 100) errors.add("The weight is between 0 and 100.");
        if (Data.str(d.data(), "dueDate") != null) HcmCore.date(Data.str(d.data(), "dueDate"));
        if (parent != null) {
            Doc pg = core.store().find(GOAL, parent).orElseThrow();
            String pl = Data.str(pg.data(), "level");
            boolean ok = switch (level) { case "DEPARTMENT" -> "COMPANY".equals(pl); case "INDIVIDUAL" -> true; default -> false; };
            if (!ok) errors.add("A " + level.toLowerCase() + " goal cannot align to a " + pl.toLowerCase() + " goal.");
            if (!Data.str(pg.data(), "cycle").equals(Data.str(d.data(), "cycle"))) errors.add("The goal and its parent are in different cycles.");
            if (parent.equals(d.number())) errors.add("A goal cannot align to itself.");
        }
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.data().containsKey("progress") ? d : d.put("progress", 0L);
    }

    private Doc goalAct(Doc d, String action) {
        if ("activate".equals(action)) {
            String parent = Data.str(d.data(), "parentGoal");
            if (parent != null && !"ACTIVE".equals(core.store().find(GOAL, parent).orElseThrow().status())) throw new PlatformException.Invalid("The goal it aligns to (" + parent + ") is not active.");
            String emp = Data.str(d.data(), "employee");
            if (emp != null) {
                long sum = d.data().containsKey("weight") ? Data.lng(d.data(), "weight") : 0;
                for (Doc o : core.byField(GOAL, "employee", emp)) if (!o.number().equals(d.number()) && "ACTIVE".equals(o.status()) && Data.str(d.data(), "cycle").equals(Data.str(o.data(), "cycle"))) sum += o.data().containsKey("weight") ? Data.lng(o.data(), "weight") : 0;
                if (sum > 100) throw new PlatformException.Invalid("The weights of active goals of " + emp + " in " + Data.str(d.data(), "cycle") + " would add up to " + sum + "%, more than 100.");
            }
        }
        return d;
    }

    private Doc checkin(Doc d, Principal by, boolean creating) {
        if (!creating) return d;
        Doc g = core.store().find(GOAL, Data.str(d.data(), "goal")).orElseThrow();
        if (!"ACTIVE".equals(g.status())) throw new PlatformException.Invalid("Goal " + g.number() + " is " + g.status() + "; check-ins are recorded on active goals.");
        String owner = Data.str(g.data(), "employee");
        Doc me = core.employeeOf(by).orElse(null);
        if (!core.isAll(by) && (owner == null || me == null || (!me.number().equals(owner) && !core.teamOf(me.number()).contains(owner)))) throw new PlatformException.Forbidden("Only the goal owner or their manager records check-ins.");
        long pr = Data.lng(d.data(), "progress");
        if (pr < 0 || pr > 100) throw new PlatformException.Invalid("Progress is between 0 and 100.");
        LocalDate on = HcmCore.date(Data.str(d.data(), "checkinDate"));
        if (on.isAfter(core.today())) throw new PlatformException.Invalid("The check-in date is in the future.");
        Map<String, Object> m = new LinkedHashMap<>(g.data());
        m.put("progress", pr); m.put("lastCheckin", on.toString()); m.put("confidence", Data.str(d.data(), "confidence"));
        core.save(g.withData(m), by.username());
        return d;
    }

    /** Active, achieved and missed goals of a cycle as a tree (drafts are not counted). A goal shows its own progress and, for goals with children, the weighted progress of the goals aligned to it. */
    public List<Map<String, Object>> goalTree(String cycle) {
        List<Doc> goals = core.all(GOAL).stream().filter(g -> cycle.equals(Data.str(g.data(), "cycle")) && List.of("ACTIVE", "ACHIEVED", "MISSED").contains(g.status())).sorted(java.util.Comparator.comparing(Doc::number)).toList();
        Map<String, List<Doc>> kids = new LinkedHashMap<>();
        List<Doc> roots = new ArrayList<>();
        java.util.Set<String> nums = new java.util.HashSet<>();
        goals.forEach(g -> nums.add(g.number()));
        for (Doc g : goals) { String p = Data.str(g.data(), "parentGoal"); if (p == null || !nums.contains(p)) roots.add(g); else kids.computeIfAbsent(p, k -> new ArrayList<>()).add(g); }
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc r : roots) walkGoal(r, 0, kids, out);
        return out;
    }

    private BigDecimal walkGoal(Doc g, int depth, Map<String, List<Doc>> kids, List<Map<String, Object>> out) {
        Map<String, Object> row = Data.mapOf("goal", g.number(), "title", Data.str(g.data(), "title"), "level", Data.str(g.data(), "level"), "owner", Data.str(g.data(), "employee"), "status", g.status(), "depth", (long) depth, "progress", Data.lng(g.data(), "progress"));
        out.add(row);
        List<Doc> k = kids.getOrDefault(g.number(), List.of());
        if (k.isEmpty() || depth > 10) return BigDecimal.valueOf(Data.lng(g.data(), "progress"));
        BigDecimal sum = BigDecimal.ZERO, wsum = BigDecimal.ZERO;
        for (Doc c : k) {
            BigDecimal p = walkGoal(c, depth + 1, kids, out);
            BigDecimal w = BigDecimal.valueOf(c.data().containsKey("weight") && Data.lng(c.data(), "weight") > 0 ? Data.lng(c.data(), "weight") : 1);
            sum = sum.add(p.multiply(w)); wsum = wsum.add(w);
        }
        BigDecimal rolled = sum.divide(wsum, 1, RoundingMode.HALF_UP);
        row.put("alignedProgress", rolled.toPlainString());
        return rolled;
    }

    // ---- feedback ---------------------------------------------------------------------------------------------------------------------------------

    private Doc feedback(Doc d, Principal by) {
        Doc from = core.employeeOf(by).orElse(null);
        if (from == null) throw new PlatformException.Invalid("Your login is not linked to an employee record, so feedback cannot name you as the author.");
        String to = Data.str(d.data(), "toEmployee"), type = Data.str(d.data(), "type"), vis = Data.str(d.data(), "visibility");
        core.activeEmployee(to);
        if (to.equals(from.number())) throw new PlatformException.Invalid("Feedback is for somebody else.");
        Doc out = d.put("fromEmployee", from.number());
        if ("REQUEST".equals(type)) {
            if (Data.str(d.data(), "about") == null) out = out.put("about", from.number());
            out = out.withStatus("REQUESTED");
        } else if ("COACHING_NOTE".equals(type)) {
            if (!core.teamOf(from.number()).contains(to) && !core.isAll(by)) throw new PlatformException.Forbidden("Coaching notes are written by a manager about the people who report to them.");
        }
        String reply = Data.str(d.data(), "inReplyTo");
        if (reply != null) {
            Doc req = core.store().find(FEEDBACK, reply).orElseThrow();
            if (!"REQUESTED".equals(req.status()) || !from.number().equals(Data.str(req.data(), "toEmployee"))) throw new PlatformException.Invalid("Request " + reply + " is not waiting for an answer from you.");
            core.save(req.withStatus("ANSWERED"), by.username());
        }
        return out;
    }

    // ---- review cycles -------------------------------------------------------------------------------------------------------------------------------

    private Doc cycle(Doc d) {
        if (HcmCore.date(Data.str(d.data(), "endDate")).isBefore(HcmCore.date(Data.str(d.data(), "startDate")))) throw new PlatformException.Invalid("The period ends before it starts.");
        return d;
    }

    private List<String> criteria(String template) { return java.util.Arrays.stream(Data.str(core.ref(R_REVIEW_TEMPLATE, template).orElseThrow().data(), "criteria").split(";")).map(String::trim).filter(x -> !x.isEmpty()).toList(); }

    private Doc cycleAct(Doc d, String action, Principal by) {
        switch (action) {
            case "open": {
                List<Object> skipped = new ArrayList<>();
                long made = 0;
                List<Map<String, Object>> lines = new ArrayList<>();
                for (String c : criteria(Data.str(d.data(), "template"))) lines.add(Data.mapOf("criterion", c));
                for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
                    if (!Data.str(d.data(), "companyCode").equals(Data.str(e.data(), "companyCode"))) continue;
                    if (HcmCore.date(Data.str(e.data(), "joiningDate")).isAfter(HcmCore.date(Data.str(d.data(), "endDate")))) continue;
                    String mgr = Data.str(e.data(), "manager");
                    if (mgr == null) { skipped.add(e.number() + " (no manager)"); continue; }
                    List<Map<String, Object>> ls = new ArrayList<>();
                    long n = 0;
                    for (Map<String, Object> l : lines) { Map<String, Object> m = new LinkedHashMap<>(l); m.put("lineNo", ++n); ls.add(m); }
                    core.insert(REVIEW, "DRAFT", null, Data.mapOf("cycle", d.number(), "employee", e.number(), "reviewer", mgr, "lines", ls), by.username());
                    made++;
                }
                return d.put("reviewsCreated", made).put("skipped", skipped);
            }
            case "calibrate": return d;
            default: {
                long fin = 0;
                for (Doc r : core.byField(REVIEW, "cycle", d.number())) {
                    if ("FINAL".equals(r.status())) continue;
                    if ("DRAFT".equals(r.status()) || "SELF_DONE".equals(r.status())) { core.save(r.put("finalNote", "No manager assessment was completed").withStatus("FINAL"), by.username()); fin++; continue; }
                    Doc f = r;
                    if ("MANAGER_DONE".equals(r.status())) f = r.put("finalRating", Data.str(r.data(), "managerAvg")).put("finalPotential", Data.str(r.data(), "potential"));
                    core.save(f.withStatus("FINAL"), by.username());
                    fin++;
                }
                return d.put("reviewsFinalised", fin);
            }
        }
    }

    // ---- reviews ------------------------------------------------------------------------------------------------------------------------------------------

    private long scaleOf(Doc cycle) { return Data.lng(core.ref(R_REVIEW_TEMPLATE, Data.str(cycle.data(), "template")).orElseThrow().data(), "scaleMax"); }

    private Doc review(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        Doc cyc = core.store().find(RCYCLE, Data.str(d.data(), "cycle")).orElseThrow();
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        if (creating) {
            if (!"OPEN".equals(cyc.status()) && !"DRAFT".equals(cyc.status())) errors.add("Cycle " + cyc.number() + " is " + cyc.status() + ".");
            for (Doc o : core.byField(REVIEW, "employee", emp.number())) if (!o.number().equals(d.number()) && cyc.number().equals(Data.str(o.data(), "cycle"))) throw new PlatformException.Conflict("Review " + o.number() + " already exists for this employee and cycle.");
            if (Data.str(d.data(), "reviewer") == null && Data.str(emp.data(), "manager") != null) d = d.put("reviewer", Data.str(emp.data(), "manager"));
            if (Data.lines(d.data()).isEmpty()) { List<Map<String, Object>> ls = new ArrayList<>(); long n = 0; for (String c : criteria(Data.str(cyc.data(), "template"))) ls.add(Data.mapOf("lineNo", ++n, "criterion", c)); d = d.put("lines", ls); }
        }
        long max = scaleOf(cyc);
        Doc old = creating ? null : core.store().find(REVIEW, d.number()).orElse(null);
        final String rv = Data.str(d.data(), "reviewer");
        boolean employee = isMe(by, emp.number()), reviewer = core.employeeOf(by).map(e -> e.number().equals(Data.str(emp.data(), "manager")) || e.number().equals(rv)).orElse(false);
        List<Map<String, Object>> lines = Data.lines(d.data());
        BigDecimal ss = BigDecimal.ZERO, ms = BigDecimal.ZERO;
        long sn = 0, mn = 0;
        for (int i = 0; i < lines.size(); i++) {
            Map<String, Object> l = lines.get(i);
            for (String k : new String[] {"selfRating", "managerRating"}) {
                if (l.get(k) == null) continue;
                long r = Data.lng(l, k);
                if (r < 1 || r > max) errors.add("Line " + (i + 1) + ": " + k + " is from 1 to " + max + ".");
            }
            if (old != null && !core.isAll(by)) {
                Map<String, Object> ol = i < Data.lines(old.data()).size() ? Data.lines(old.data()).get(i) : Map.of();
                if (employee && !reviewer && !java.util.Objects.equals(Data.str(ol, "managerRating"), Data.str(l, "managerRating"))) errors.add("Line " + (i + 1) + ": employees cannot change the manager's rating.");
                if (reviewer && !employee && !java.util.Objects.equals(Data.str(ol, "selfRating"), Data.str(l, "selfRating"))) errors.add("Line " + (i + 1) + ": the manager cannot change the employee's self rating.");
            }
            if (l.get("selfRating") != null) { ss = ss.add(BigDecimal.valueOf(Data.lng(l, "selfRating"))); sn++; }
            if (l.get("managerRating") != null) { ms = ms.add(BigDecimal.valueOf(Data.lng(l, "managerRating"))); mn++; }
        }
        if (old != null && !core.isAll(by) && !employee && !reviewer) throw new PlatformException.Forbidden("Only the employee and their manager edit a review.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        Doc out = d.put("selfAvg", sn == 0 ? "" : ss.divide(BigDecimal.valueOf(sn), 2, RoundingMode.HALF_UP).toPlainString()).put("managerAvg", mn == 0 ? "" : ms.divide(BigDecimal.valueOf(mn), 2, RoundingMode.HALF_UP).toPlainString()).put("scaleMax", max);
        return out;
    }

    private Doc reviewAct(Doc d, String action, Map<String, Object> p, Principal by) {
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        List<Map<String, Object>> lines = Data.lines(d.data());
        switch (action) {
            case "selfdone":
                if (!isMe(by, emp.number()) && !core.isAll(by)) throw new PlatformException.Forbidden("Only the employee submits their self-assessment.");
                if (lines.stream().anyMatch(l -> l.get("selfRating") == null)) throw new PlatformException.Invalid("Rate every criterion before submitting.");
                return d.put("selfDoneOn", core.today().toString());
            case "managerdone": {
                boolean mgr = core.employeeOf(by).map(e -> e.number().equals(Data.str(d.data(), "reviewer"))).orElse(false);
                if (!mgr && !core.isAll(by)) throw new PlatformException.Forbidden("Only the reviewer submits the manager assessment.");
                if (isMe(by, emp.number())) throw new PlatformException.Forbidden("Nobody assesses themselves as the manager.");
                if (lines.stream().anyMatch(l -> l.get("managerRating") == null)) throw new PlatformException.Invalid("Rate every criterion before submitting.");
                if (Data.str(d.data(), "potential") == null) throw new PlatformException.Invalid("Set the potential before submitting.");
                return d.put("managerDoneOn", core.today().toString());
            }
            default: {
                Doc cyc = core.store().find(RCYCLE, Data.str(d.data(), "cycle")).orElseThrow();
                if (!"CALIBRATION".equals(cyc.status()) && !"OPEN".equals(cyc.status())) throw new PlatformException.Conflict("Cycle " + cyc.number() + " is " + cyc.status() + ".");
                long max = scaleOf(cyc), fin = Data.lng(p, "finalRating");
                if (fin < 1 || fin > max) throw new PlatformException.Invalid("The final rating is from 1 to " + max + ".");
                String pot = Data.str(p, "finalPotential"), was = Data.str(d.data(), "managerAvg"), wasPot = Data.str(d.data(), "potential");
                boolean changed = new BigDecimal(was).compareTo(BigDecimal.valueOf(fin)) != 0 || !pot.equals(wasPot);
                if (changed && Data.str(p, "reason") == null) throw new PlatformException.Invalid("Give a reason when calibration changes the manager's rating or potential (manager: " + was + ", " + wasPot + ").");
                List<Object> log = new ArrayList<>(d.data().get("calibrationLog") instanceof List<?> l ? l : List.of());
                log.add(Data.mapOf("by", by.username(), "on", core.today().toString(), "fromRating", was, "toRating", fin, "fromPotential", wasPot, "toPotential", pot, "reason", Data.str(p, "reason") == null ? "" : Data.str(p, "reason")));
                return d.put("finalRating", fin).put("finalPotential", pot).put("calibrationLog", log);
            }
        }
    }

    /** 9-box grid of a cycle: performance (from the calibrated or manager rating, as a share of the scale) by potential. Only reviews that have a manager assessment are placed. */
    public Map<String, Object> nineBox(String cycle) {
        Doc cyc = core.store().find(RCYCLE, cycle).orElseThrow(() -> new PlatformException.NotFound("Cycle " + cycle + " not found."));
        long max = scaleOf(cyc), low = core.config().number(HcmModuleConfig.Keys.NINE_LOW, null), high = core.config().number(HcmModuleConfig.Keys.NINE_HIGH, null);
        Map<String, List<Object>> cells = new LinkedHashMap<>();
        for (String perf : new String[] {"HIGH", "MEDIUM", "LOW"}) for (String pot : new String[] {"LOW", "MEDIUM", "HIGH"}) cells.put(perf + "/" + pot, new ArrayList<>());
        long placed = 0;
        for (Doc r : core.byField(REVIEW, "cycle", cycle)) {
            if (!List.of("MANAGER_DONE", "CALIBRATED", "FINAL").contains(r.status())) continue;
            String rating = Data.str(r.data(), "finalRating") != null ? Data.str(r.data(), "finalRating") : Data.str(r.data(), "managerAvg");
            String pot = Data.str(r.data(), "finalPotential") != null ? Data.str(r.data(), "finalPotential") : Data.str(r.data(), "potential");
            if (rating == null || pot == null) continue;
            BigDecimal pctOfScale = new BigDecimal(rating).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(max), 1, RoundingMode.HALF_UP);
            String perf = pctOfScale.compareTo(BigDecimal.valueOf(low)) <= 0 ? "LOW" : pctOfScale.compareTo(BigDecimal.valueOf(high)) >= 0 ? "HIGH" : "MEDIUM";
            cells.get(perf + "/" + pot).add(Data.mapOf("employee", Data.str(r.data(), "employee"), "review", r.number(), "rating", rating));
            placed++;
        }
        List<Object> grid = new ArrayList<>();
        cells.forEach((k, v) -> { String[] x = k.split("/"); grid.add(Data.mapOf("performance", x[0], "potential", x[1], "count", (long) v.size(), "employees", v)); });
        return Data.mapOf("cycle", cycle, "scaleMax", max, "lowMaxPct", low, "highMinPct", high, "placed", placed, "cells", grid);
    }
}
