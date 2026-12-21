package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmB1Permissions;
import com.alphaxine.alphavyne.hcm.internal.service.B1OrgService;
import com.alphaxine.alphavyne.hcm.internal.service.HcmCore;
import com.alphaxine.alphavyne.hcm.internal.service.ScopeService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Gap waves B1/B2 (HCM): organisation as of a date, employee as of a date, headcount history, allocation, employment history, mass change. Every answer shows only the people the caller may see. */
@RestController
@RequestMapping("/api/hcm/b1")
public class HcmB1Controller {
    private final B1OrgService org;
    private final ScopeService scope;
    private final com.alphaxine.alphavyne.hcm.internal.service.B1TimeService time;
    private final com.alphaxine.alphavyne.hcm.internal.service.B1ServiceService svc;
    private final com.alphaxine.alphavyne.hcm.internal.service.B1TalentService talent;

    public HcmB1Controller(B1OrgService org, ScopeService scope, com.alphaxine.alphavyne.hcm.internal.service.B1TimeService time, com.alphaxine.alphavyne.hcm.internal.service.B1ServiceService svc, com.alphaxine.alphavyne.hcm.internal.service.B1TalentService talent) { this.org = org; this.scope = scope; this.time = time; this.svc = svc; this.talent = talent; }

    private void canSee(Principal by, String employee) { if (!scope.canSeeEmployee(by, employee)) throw new PlatformException.Forbidden("You can see your own records and those of the people who report to you."); }

    @GetMapping("/org/as-of")
    @RequirePermission("hcm.orghistory.read")
    public Map<String, Object> orgAsOf(@RequestParam(name = "date", required = false) String date) { return org.orgAsOf(date == null ? LocalDate.now() : HcmCore.date(date)); }

    @GetMapping("/employees/{employee}/as-of")
    @RequirePermission("hcm.employee.read")
    public Map<String, Object> employeeAsOf(@PathVariable("employee") String employee, @RequestParam("date") String date) {
        canSee(CurrentUser.require(), employee);
        return org.employeeAsOf(employee, HcmCore.date(date));
    }

    @GetMapping("/headcount/as-of")
    @RequirePermission(com.alphaxine.alphavyne.hcm.api.HcmPermissions.ANALYTICS_READ)
    public Map<String, Object> headcountAsOf(@RequestParam("date") String date, @RequestParam(name = "by", defaultValue = "costCentre") String by) {
        return Map.of("asOf", date, "by", by, "headcount", org.headcountAsOf(HcmCore.date(date), by));
    }

    @GetMapping("/employees/{employee}/allocation")
    @RequirePermission("hcm.assignment.read")
    public Map<String, Object> allocation(@PathVariable("employee") String employee) { canSee(CurrentUser.require(), employee); return org.allocation(employee); }

    @GetMapping("/employees/{employee}/employment-history")
    @RequirePermission("hcm.employee.read")
    public Map<String, Object> employmentHistory(@PathVariable("employee") String employee) { canSee(CurrentUser.require(), employee); return org.employmentHistory(employee); }

    @GetMapping("/attendance/report")
    @RequirePermission(HcmB1Permissions.ATTENDANCE_REPORT)
    public Map<String, Object> attendanceReport(@RequestParam("month") String month) { return Map.of("month", month, "rows", time.monthlyReport(CurrentUser.require(), month)); }

    @GetMapping("/attrition")
    @RequirePermission(HcmB1Permissions.EXIT_REPORT)
    public Map<String, Object> attrition(@RequestParam("from") String from, @RequestParam("to") String to) { return svc.attritionReport(HcmCore.date(from), HcmCore.date(to)); }

    @GetMapping("/policies/{policy}/report")
    @RequirePermission(HcmB1Permissions.POLICY_REPORT)
    public Map<String, Object> policyReport(@PathVariable("policy") String policy) { return svc.policyReport(policy); }

    @GetMapping("/helpdesk/report")
    @RequirePermission(HcmB1Permissions.HELPDESK_REPORT)
    public Map<String, Object> helpdesk() { return svc.helpdeskReport(); }

    @GetMapping("/directory")
    @RequirePermission(HcmB1Permissions.DIRECTORY_READ)
    public Map<String, Object> directory(@RequestParam(name = "q", required = false) String q) { return Map.of("rows", svc.directory(q)); }

    @GetMapping("/celebrations")
    @RequirePermission(HcmB1Permissions.CELEBRATIONS_READ)
    public Map<String, Object> celebrations() { return Map.of("rows", svc.celebrations()); }

    @GetMapping("/headcount-budget")
    @RequirePermission(HcmB1Permissions.HC_BUDGET_READ)
    public Map<String, Object> headcountBudget(@RequestParam("year") int year) { return Map.of("year", year, "rows", svc.headcountBudget(year)); }

    @GetMapping("/training/report")
    @RequirePermission(HcmB1Permissions.TRAINING_REPORT)
    public Map<String, Object> trainingReport() { return Map.of("rows", talent.trainingReport()); }

    @GetMapping("/performance-inputs")
    @RequirePermission(HcmB1Permissions.PROJECT_INPUTS)
    public Map<String, Object> performanceInputs() { return Map.of("rows", talent.performanceInputs(CurrentUser.require())); }

    @GetMapping("/mentoring/match")
    @RequirePermission(HcmB1Permissions.MENTOR_MATCH)
    public Map<String, Object> mentorMatch(@RequestParam("area") String area, @RequestParam("mentee") String mentee) { return Map.of("rows", talent.mentorMatch(area, mentee)); }

    @GetMapping("/feedback360/{round}/results")
    @RequirePermission(HcmB1Permissions.FB360_RESULTS)
    public Map<String, Object> fbResults(@PathVariable("round") String round) { return talent.fbResults(round); }

    @GetMapping("/referrals/report")
    @RequirePermission(HcmB1Permissions.REFERRAL_REPORT)
    public Map<String, Object> referralReport() { return talent.referralReport(); }

    @GetMapping("/employees/{employee}/lifecycle")
    @RequirePermission(HcmB1Permissions.LIFECYCLE_READ)
    public Map<String, Object> lifecycle(@PathVariable("employee") String employee) { return Map.of("employee", employee, "rows", svc.lifecycle(CurrentUser.require(), employee)); }

    @GetMapping("/workforce/forecast")
    @RequirePermission(HcmB1Permissions.FORECAST_READ)
    public Map<String, Object> forecast(@RequestParam("scenario") String scenario) { return Map.of("scenario", scenario, "rows", svc.forecast(scenario)); }

    @PostMapping("/employees/mass-change")
    @RequirePermission(HcmB1Permissions.MASS_CHANGE)
    public Map<String, Object> massChange(@RequestBody MassChange body) { return org.massChange(body.rows(), body.effectiveDate(), body.dryRun() == null || body.dryRun(), CurrentUser.require()); }

    /** dryRun defaults to true: a run that is not explicitly real changes nothing. */
    public record MassChange(List<Map<String, Object>> rows, String effectiveDate, Boolean dryRun) {}

    @PostMapping("/changes/apply-due")
    @RequirePermission("hcm.empchange.apply")
    public Map<String, Object> applyDue() { return org.applyDue(CurrentUser.require().username()); }
}
