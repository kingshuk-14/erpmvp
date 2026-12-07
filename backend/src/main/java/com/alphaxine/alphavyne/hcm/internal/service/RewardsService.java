package com.alphaxine.alphavyne.hcm.internal.service;

import static com.alphaxine.alphavyne.hcm.api.HcmDocTypes.*;

import com.alphaxine.alphavyne.hcm.internal.config.HcmModuleConfig;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.org.api.OrgDirectory;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Compensation structure and planning (HCM-015, HCM-016): pay grades with salary ranges, salary records, review cycles with budget-guided
 * worksheets (merit in basis points, bonus), total-rewards statements, and equity awards. There is no payroll, tax or statutory content
 * (A-20); equity accounting and tax are not modelled (A-24). All arithmetic is integer minor units, rounded half up.
 */
@Service
public class RewardsService implements KindService {
    private final HcmCore core;
    private final OrgDirectory org;

    public RewardsService(HcmCore core, OrgDirectory org) { this.core = core; this.org = org; }

    @Override public Set<String> kinds() { return Set.of(SALARY, CCYCLE, CPLAN, EQUITY, EQEVENT); }

    @Override public Doc save(Doc d, Principal by, boolean creating) {
        return switch (d.kind()) {
            case SALARY -> salary(d, by);
            case CCYCLE -> cycle(d);
            case CPLAN -> plan(d, by, creating);
            case EQEVENT -> equityEvent(d);
            default -> equity(d);
        };
    }

    @Override public Doc act(Doc d, String action, Map<String, Object> p, Principal by) {
        return switch (d.kind()) {
            case CCYCLE -> cycleAct(d, action, by);
            case CPLAN -> planAct(d, action, p, by);
            case EQUITY -> "forfeit".equals(action) ? forfeit(d, p) : d;
            default -> d;
        };
    }

    // ---- salary --------------------------------------------------------------------------------------------------------------------------------

    private Optional<Doc> activeSalary(String employee) { return core.byField(SALARY, "employee", employee).stream().filter(s -> "ACTIVE".equals(s.status())).findFirst(); }

    private void checkGrade(String grade, String currency, long base, List<String> errors) {
        if (grade == null) return;
        Optional<Doc> g = core.ref(R_PAY_GRADE, grade);
        if (g.isEmpty()) { errors.add("Pay grade " + grade + " is not an active pay grade."); return; }
        if (!Data.str(g.get().data(), "currency").equals(currency)) errors.add("Pay grade " + grade + " is in " + Data.str(g.get().data(), "currency") + ", not " + currency + ".");
        else if (base < Data.lng(g.get().data(), "minSalary") || base > Data.lng(g.get().data(), "maxSalary")) errors.add("The salary is outside the range of pay grade " + grade + ".");
    }

    private Doc salary(Doc d, Principal by) {
        String emp = Data.str(d.data(), "employee");
        core.activeEmployee(emp);
        List<String> errors = new ArrayList<>();
        checkGrade(Data.str(d.data(), "payGrade"), Data.str(d.data(), "currency"), Data.lng(d.data(), "annualBase"), errors);
        if (Data.lng(d.data(), "annualBase") <= 0) errors.add("The salary is more than zero.");
        LocalDate eff = HcmCore.date(Data.str(d.data(), "effectiveDate"));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        supersede(emp, eff, by.username());
        return d;
    }

    private void supersede(String emp, LocalDate eff, String actor) {
        Optional<Doc> cur = activeSalary(emp);
        if (cur.isEmpty()) return;
        if (eff.isBefore(LocalDate.parse(Data.str(cur.get().data(), "effectiveDate")))) throw new PlatformException.Conflict("The current salary record " + cur.get().number() + " is effective from " + Data.str(cur.get().data(), "effectiveDate") + "; the new one cannot start earlier.");
        core.save(cur.get().withStatus("SUPERSEDED"), actor);
    }

    /** Salary written by the hire and plan-apply flows (same checks as the form; the previous active record is superseded). */
    Doc recordSalary(String employee, String effective, String grade, long base, String currency, String reason, String actor) {
        List<String> errors = new ArrayList<>();
        checkGrade(grade, currency, base, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        supersede(employee, HcmCore.date(effective), actor);
        Map<String, Object> m = Data.mapOf("employee", employee, "effectiveDate", effective, "annualBase", base, "currency", currency, "reason", reason);
        if (grade != null) m.put("payGrade", grade);
        return core.insert(SALARY, "ACTIVE", null, currency, base, m, actor);
    }

    // ---- cycles and worksheets ---------------------------------------------------------------------------------------------------------------

    private Doc cycle(Doc d) {
        List<String> errors = new ArrayList<>();
        String cur = org.companyCurrency(Data.str(d.data(), "companyCode")).orElse(null);
        if (cur != null && !cur.equals(Data.str(d.data(), "currency"))) errors.add("Plan in the company's currency (" + cur + ").");
        long bps = Data.lng(d.data(), "meritBudgetBps");
        if (bps < 0 || bps > 10_000) errors.add("The merit budget is between 0 and 10000 basis points.");
        HcmCore.date(Data.str(d.data(), "effectiveDate"));
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    private Doc cycleAct(Doc d, String action, Principal by) {
        switch (action) {
            case "open": {
                for (Doc o : core.all(CCYCLE, "OPEN")) if (Data.str(d.data(), "companyCode").equals(o.companyCode()) || Data.str(d.data(), "companyCode").equals(Data.str(o.data(), "companyCode"))) throw new PlatformException.Conflict("Cycle " + o.number() + " is already open for this company.");
                List<Object> skipped = new ArrayList<>();
                long made = 0;
                for (Doc e : core.all(EMPLOYEE, "ACTIVE")) {
                    if (!Data.str(d.data(), "companyCode").equals(Data.str(e.data(), "companyCode"))) continue;
                    Optional<Doc> sal = activeSalary(e.number());
                    String mgr = Data.str(e.data(), "manager");
                    if (sal.isEmpty() || mgr == null || !Data.str(d.data(), "currency").equals(sal.get().currency())) { skipped.add(e.number() + (sal.isEmpty() ? " (no salary record)" : mgr == null ? " (no manager)" : " (salary currency differs)")); continue; }
                    core.insert(CPLAN, "DRAFT", null, Data.str(d.data(), "currency"), sal.get().amount(), Data.mapOf("cycle", d.number(), "employee", e.number(), "planner", mgr, "currentBase", sal.get().amount(), "increase", 0L, "proposedBase", sal.get().amount(), "meritBps", 0L, "bonus", 0L), by.username());
                    made++;
                }
                return d.put("plansCreated", made).put("skipped", skipped);
            }
            case "close": {
                long n = core.byField(CPLAN, "cycle", d.number()).stream().filter(p -> "SUBMITTED".equals(p.status())).count();
                if (n > 0) throw new PlatformException.Conflict(n + " plan(s) are waiting for a decision; approve or send them back first.");
                return d;
            }
            default: {
                long applied = 0;
                for (Doc p : core.byField(CPLAN, "cycle", d.number())) {
                    if (!"APPROVED".equals(p.status())) continue;
                    String emp = Data.str(p.data(), "employee");
                    String grade = Data.str(p.data(), "promotionGrade") != null ? Data.str(p.data(), "promotionGrade") : activeSalary(emp).map(s -> Data.str(s.data(), "payGrade")).orElse(null);
                    recordSalary(emp, Data.str(d.data(), "effectiveDate"), grade, Data.lng(p.data(), "proposedBase"), Data.str(d.data(), "currency"), Data.str(p.data(), "promotionGrade") != null ? "PROMOTION" : "MERIT", by.username());
                    core.save(p.withStatus("APPLIED"), by.username());
                    applied++;
                }
                return d.put("plansApplied", applied);
            }
        }
    }

    static long increase(long base, long bps) { return BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(bps)).divide(BigDecimal.valueOf(10_000), 0, RoundingMode.HALF_UP).longValueExact(); }

    private Doc plan(Doc d, Principal by, boolean creating) {
        List<String> errors = new ArrayList<>();
        Doc cyc = core.store().find(CCYCLE, Data.str(d.data(), "cycle")).orElseThrow();
        if (!"OPEN".equals(cyc.status())) errors.add("Cycle " + cyc.number() + " is " + cyc.status() + ".");
        Doc emp = core.activeEmployee(Data.str(d.data(), "employee"));
        if (!Data.str(cyc.data(), "companyCode").equals(Data.str(emp.data(), "companyCode"))) errors.add("The employee belongs to another company code than the cycle.");
        Doc me = core.employeeOf(by).orElse(null);
        if (!core.isAll(by) && (me == null || !me.number().equals(Data.str(emp.data(), "manager")))) throw new PlatformException.Forbidden("Only the employee's manager (or HR) plans their compensation.");
        Optional<Doc> sal = activeSalary(emp.number());
        long bps = Data.lng(d.data(), "meritBps");
        long max = core.config().number(HcmModuleConfig.Keys.MAX_MERIT_BPS, null);
        if (bps < 0 || bps > max) errors.add("Merit is between 0 and " + max + " basis points (configuration " + HcmModuleConfig.Keys.MAX_MERIT_BPS + ").");
        if (sal.isEmpty()) errors.add("The employee has no active salary record.");
        if (creating) for (Doc o : core.byField(CPLAN, "employee", emp.number())) if (!o.number().equals(d.number()) && cyc.number().equals(Data.str(o.data(), "cycle"))) throw new PlatformException.Conflict("Plan " + o.number() + " already covers this employee in the cycle.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        long current = creating || Data.str(d.data(), "currentBase") == null ? sal.get().amount() : Data.lng(d.data(), "currentBase");
        long inc = increase(current, bps), proposed = current + inc;
        String grade = Data.str(d.data(), "promotionGrade") != null ? Data.str(d.data(), "promotionGrade") : Data.str(sal.get().data(), "payGrade");
        if (grade != null) checkGrade(grade, Data.str(cyc.data(), "currency"), proposed, errors);
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("planner", Data.str(emp.data(), "manager")).put("currentBase", current).put("increase", inc).put("proposedBase", proposed).withCurrency(Data.str(cyc.data(), "currency")).withAmount(proposed);
    }

    /** Merit and bonus budget of one manager's team in a cycle: allowed, used by submitted and approved plans, drafts, remaining. */
    public Map<String, Object> budget(String cycle, String manager) {
        Doc cyc = core.store().find(CCYCLE, cycle).orElseThrow(() -> new PlatformException.NotFound("Cycle " + cycle + " not found."));
        long base = 0, used = 0, draft = 0;
        for (Doc p : core.byField(CPLAN, "cycle", cycle)) {
            if (!manager.equals(Data.str(p.data(), "planner"))) continue;
            base += Data.lng(p.data(), "currentBase");
            if (List.of("SUBMITTED", "APPROVED", "APPLIED").contains(p.status())) used += Data.lng(p.data(), "increase"); else draft += Data.lng(p.data(), "increase");
        }
        long allowed = increase(base, Data.lng(cyc.data(), "meritBudgetBps"));
        return Data.mapOf("cycle", cycle, "manager", manager, "currency", Data.str(cyc.data(), "currency"), "coveredBase", base, "allowedMerit", allowed, "usedMerit", used, "draftMerit", draft, "remainingMerit", allowed - used);
    }

    private Doc planAct(Doc d, String action, Map<String, Object> p, Principal by) {
        Doc emp = core.employee(Data.str(d.data(), "employee"));
        switch (action) {
            case "submit": {
                Doc cyc = core.store().find(CCYCLE, Data.str(d.data(), "cycle")).orElseThrow();
                if (!"OPEN".equals(cyc.status())) throw new PlatformException.Conflict("Cycle " + cyc.number() + " is " + cyc.status() + ".");
                String planner = Data.str(d.data(), "planner");
                Map<String, Object> b = budget(cyc.number(), planner);
                long used = 0, bonus = Data.lng(d.data(), "bonus"), allBonus = bonus;
                for (Doc o : core.byField(CPLAN, "cycle", cyc.number())) {
                    if (o.number().equals(d.number())) continue;
                    if (planner.equals(Data.str(o.data(), "planner")) && List.of("SUBMITTED", "APPROVED", "APPLIED").contains(o.status())) used += Data.lng(o.data(), "increase");
                    if (List.of("SUBMITTED", "APPROVED", "APPLIED").contains(o.status())) allBonus += Data.lng(o.data(), "bonus");
                }
                long total = used + Data.lng(d.data(), "increase"), allowed = ((Number) b.get("allowedMerit")).longValue();
                if (total > allowed) throw new PlatformException.Invalid("The team's merit increases would be " + total + " against a budget of " + allowed + " (minor units).");
                if (Data.str(cyc.data(), "bonusBudget") != null && allBonus > Data.lng(cyc.data(), "bonusBudget")) throw new PlatformException.Invalid("The bonuses of all submitted plans would exceed the cycle's bonus budget.");
                return d;
            }
            case "approve":
                if (by.username().equals(Data.str(emp.data(), "userName"))) throw new PlatformException.Forbidden("Nobody approves their own compensation.");
                if (core.employeeOf(by).map(e -> e.number().equals(Data.str(d.data(), "planner"))).orElse(false) && !core.isAll(by)) throw new PlatformException.Forbidden("The planning manager cannot approve their own worksheet.");
                return d.put("approvedBy", by.username());
            case "reject": return d.put("sendBackReason", Data.str(p, "reason"));
            default: return d;
        }
    }

    /** Total-rewards statement of one employee for a cycle (cash and equity only; there are no benefits or payroll figures). */
    public Map<String, Object> statement(String employee, String cycle) {
        Doc emp = core.employee(employee);
        Doc plan = core.byField(CPLAN, "employee", employee).stream().filter(p -> cycle.equals(Data.str(p.data(), "cycle")) && List.of("APPROVED", "APPLIED").contains(p.status())).findFirst()
                .orElseThrow(() -> new PlatformException.NotFound("There is no approved compensation plan for " + employee + " in " + cycle + "."));
        Doc cyc = core.store().find(CCYCLE, cycle).orElseThrow();
        long vested = 0, unvested = 0;
        for (Map<String, Object> r : vesting(employee, core.today())) { vested += ((Number) r.get("vestedUnits")).longValue(); unvested += ((Number) r.get("unvestedUnits")).longValue(); }
        long newBase = Data.lng(plan.data(), "proposedBase"), bonus = Data.lng(plan.data(), "bonus");
        return Data.mapOf("employee", employee, "name", Data.str(emp.data(), "name"), "cycle", cycle, "cycleName", Data.str(cyc.data(), "name"), "currency", Data.str(cyc.data(), "currency"), "effectiveDate", Data.str(cyc.data(), "effectiveDate"),
                "currentBase", Data.lng(plan.data(), "currentBase"), "meritBps", Data.lng(plan.data(), "meritBps"), "increase", Data.lng(plan.data(), "increase"), "newBase", newBase, "bonus", bonus, "totalCash", newBase + bonus,
                "equityVestedUnits", vested, "equityUnvestedUnits", unvested, "status", plan.status());
    }

    // ---- equity ------------------------------------------------------------------------------------------------------------------------------------

    private Doc equity(Doc d) {
        List<String> errors = new ArrayList<>();
        core.activeEmployee(Data.str(d.data(), "employee"));
        long units = Data.lng(d.data(), "units"), sum = 0;
        if (units <= 0) errors.add("Grant at least one unit.");
        LocalDate grant = HcmCore.date(Data.str(d.data(), "grantDate"));
        int i = 0;
        for (Map<String, Object> l : Data.lines(d.data())) {
            i++;
            long u = Data.lng(l, "vestUnits");
            sum += u;
            if (u <= 0) errors.add("Line " + i + ": units must be positive.");
            if (HcmCore.date(Data.str(l, "vestDate")).isBefore(grant)) errors.add("Line " + i + ": vests before the grant date.");
        }
        if (sum != units) errors.add("The vesting lines add up to " + sum + " units, the award is " + units + ".");
        if ("OPTION".equals(Data.str(d.data(), "awardType")) && (Data.str(d.data(), "strikePrice") == null || Data.str(d.data(), "currency") == null)) errors.add("Options need a strike price and currency.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d;
    }

    /** Units of the award that had vested on a date (a forfeited award keeps only what vested before the forfeiture). */
    private long vestedOn(Doc award, LocalDate day) {
        LocalDate cut = "FORFEITED".equals(award.status()) && Data.str(award.data(), "forfeitedOn") != null ? LocalDate.parse(Data.str(award.data(), "forfeitedOn")) : null;
        long vested = 0;
        for (Map<String, Object> l : Data.lines(award.data())) {
            LocalDate v = LocalDate.parse(Data.str(l, "vestDate"));
            if (!v.isAfter(day) && (cut == null || !v.isAfter(cut))) vested += Data.lng(l, "vestUnits");
        }
        return vested;
    }

    private long usedUnits(String awardNumber, String exceptEvent) {
        long used = 0;
        for (Doc ev : core.byField(EQEVENT, "award", awardNumber)) if (!ev.number().equals(exceptEvent)) used += Data.lng(ev.data(), "units");
        return used;
    }

    /** Exercise or cancellation of vested units (HCM-016). Records quantities only: no valuation, exercise price arithmetic, tax or accounting (A-24). */
    private Doc equityEvent(Doc d) {
        List<String> errors = new ArrayList<>();
        Doc award = core.store().find(EQUITY, Data.str(d.data(), "award")).orElse(null);
        if (award == null) throw new PlatformException.Invalid("Equity award " + Data.str(d.data(), "award") + " does not exist.");
        LocalDate day = HcmCore.date(Data.str(d.data(), "eventDate"));
        long units = Data.lng(d.data(), "units");
        if ("CLOSED".equals(award.status())) errors.add("The award is closed.");
        if ("EXERCISE".equals(Data.str(d.data(), "eventType")) && !"OPTION".equals(Data.str(award.data(), "awardType"))) errors.add("Only options can be exercised; RSUs vest and settle.");
        if (units <= 0) errors.add("Units must be positive.");
        if (day.isBefore(HcmCore.date(Data.str(award.data(), "grantDate")))) errors.add("The event is before the grant date.");
        if (day.isAfter(core.today())) errors.add("The event date is in the future.");
        long free = vestedOn(award, day) - usedUnits(award.number(), d.number());
        if (errors.isEmpty() && units > free) errors.add("Only " + Math.max(0, free) + " vested, unexercised unit(s) are available on " + day + "; " + units + " requested.");
        if (!errors.isEmpty()) throw new PlatformException.Invalid(errors);
        return d.put("employee", Data.str(award.data(), "employee"));
    }

    private Doc forfeit(Doc d, Map<String, Object> p) {
        long un = 0;
        for (Map<String, Object> l : Data.lines(d.data())) if (LocalDate.parse(Data.str(l, "vestDate")).isAfter(core.today())) un += Data.lng(l, "vestUnits");
        return d.put("forfeitedUnits", un).put("forfeitedOn", core.today().toString()).put("forfeitReason", Data.str(p, "reason"));
    }

    /** Vested and unvested units of an employee's awards on a date (a forfeited award keeps only what had vested before the forfeiture). */
    public List<Map<String, Object>> vesting(String employee, LocalDate asOf) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Doc a : core.byField(EQUITY, "employee", employee)) {
            if ("CLOSED".equals(a.status())) continue;
            LocalDate cut = "FORFEITED".equals(a.status()) ? LocalDate.parse(Data.str(a.data(), "forfeitedOn")) : null;
            long vested = 0, unvested = 0;
            for (Map<String, Object> l : Data.lines(a.data())) {
                LocalDate v = LocalDate.parse(Data.str(l, "vestDate"));
                long u = Data.lng(l, "vestUnits");
                if (!v.isAfter(asOf) && (cut == null || !v.isAfter(cut))) vested += u; else if (cut == null) unvested += u;
            }
            long used = usedUnits(a.number(), null);
            out.add(Data.mapOf("award", a.number(), "type", Data.str(a.data(), "awardType"), "status", a.status(), "granted", Data.lng(a.data(), "units"), "vestedUnits", vested, "unvestedUnits", unvested, "asOf", asOf.toString(),
                    "exercisedOrCancelledUnits", used, "exercisableUnits", Math.max(0, vested - used)));
        }
        return out;
    }
}
