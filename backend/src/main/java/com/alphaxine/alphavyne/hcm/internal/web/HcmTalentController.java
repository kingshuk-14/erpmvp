package com.alphaxine.alphavyne.hcm.internal.web;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.service.HcmCore;
import com.alphaxine.alphavyne.hcm.internal.service.LearningService;
import com.alphaxine.alphavyne.hcm.internal.service.PerformanceService;
import com.alphaxine.alphavyne.hcm.internal.service.RecruitingService;
import com.alphaxine.alphavyne.hcm.internal.service.RewardsService;
import com.alphaxine.alphavyne.hcm.internal.service.ScopeService;
import com.alphaxine.alphavyne.hcm.internal.service.SelfService;
import com.alphaxine.alphavyne.hcm.internal.service.TalentService;
import com.alphaxine.alphavyne.hcm.internal.service.WorkforceService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.CurrentUser;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.security.RequirePermission;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Reads and flows of HCM that are more than one document: self-service, recruiting views, goals, 9-box, competencies, succession, learning, compensation, surveys and analytics. */
@RestController
@RequestMapping("/api/hcm")
public class HcmTalentController {
    private final SelfService self;
    private final RecruitingService recruiting;
    private final PerformanceService performance;
    private final TalentService talent;
    private final LearningService learning;
    private final RewardsService rewards;
    private final WorkforceService workforce;
    private final ScopeService scope;
    private final HcmCore core;
    private final com.alphaxine.alphavyne.hcm.internal.service.InterviewCalendar calendar;

    public HcmTalentController(SelfService self, RecruitingService recruiting, PerformanceService performance, TalentService talent, LearningService learning, RewardsService rewards, WorkforceService workforce, ScopeService scope, HcmCore core, com.alphaxine.alphavyne.hcm.internal.service.InterviewCalendar calendar) {
        this.self = self; this.recruiting = recruiting; this.performance = performance; this.talent = talent; this.learning = learning; this.rewards = rewards; this.workforce = workforce; this.scope = scope; this.core = core; this.calendar = calendar;
    }

    private static void company(Principal p, String company) {
        if (!p.canAccess(Principal.SCOPE_COMPANY_CODE, company)) throw new PlatformException.Forbidden("You have no access to company code " + company + ".");
    }

    private void person(Principal p, String employee) {
        if (!scope.canSeeEmployee(p, employee)) throw new PlatformException.Forbidden("You can see your own data and that of the people who report to you.");
    }

    // ---- self-service ----------------------------------------------------------------------------------------------------------------------
    @GetMapping("/self/profile")
    @RequirePermission(HcmPermissions.SELF_READ)
    public Map<String, Object> profile() { return self.profile(CurrentUser.require()); }

    @PutMapping("/self/profile")
    @RequirePermission(HcmPermissions.SELF_READ)
    public Map<String, Object> updateProfile(@RequestBody Map<String, Object> changes) { return self.updateContact(CurrentUser.require(), changes); }

    @GetMapping("/self/team")
    @RequirePermission(HcmPermissions.SELF_READ)
    public List<Map<String, Object>> team() { return self.team(CurrentUser.require()); }

    @GetMapping("/self/inbox")
    @RequirePermission(HcmPermissions.INBOX_READ)
    public List<Map<String, Object>> inbox() { return self.inbox(CurrentUser.require()); }

    public record SurveyAnswers(List<Map<String, Object>> answers) {}

    @PostMapping("/surveys/{number}/respond")
    @RequirePermission(HcmPermissions.SURVEY_RESPOND)
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> respond(@PathVariable("number") String number, @RequestBody SurveyAnswers body) {
        Doc r = workforce.respond(number, body.answers(), CurrentUser.require());
        return Data.mapOf("received", true, "response", r.number());
    }

    // ---- recruiting ---------------------------------------------------------------------------------------------------------------------------
    @GetMapping("/applications/{number}/summary")
    @RequirePermission("hcm.application.read")
    public Map<String, Object> applicationSummary(@PathVariable("number") String number) { return recruiting.summary(number, CurrentUser.require()); }

    @GetMapping("/interviews/{number}/ics")
    @RequirePermission("hcm.interview.read")
    public Map<String, Object> interviewInvitation(@PathVariable("number") String number) {
        Principal by = CurrentUser.require();
        Doc i = core.store().find("INTERVIEW", number).orElseThrow(() -> new PlatformException.NotFound("Interview " + number + " not found."));
        if (!scope.visible(by, i)) throw new PlatformException.Forbidden("You can see interviews you conduct or arrange.");
        return calendar.ics(number);
    }

    @GetMapping("/offers/{number}/letter")
    @RequirePermission("hcm.offer.read")
    public Map<String, Object> offerLetter(@PathVariable("number") String number) {
        Doc o = core.store().find("OFFER", number).orElseThrow(() -> new PlatformException.NotFound("Offer " + number + " not found."));
        return Data.mapOf("offer", number, "status", o.status(), "letter", recruiting.letter(o), "note", "Text only. No PDF, e-signature or delivery is built (approval A-22).");
    }

    // ---- performance -----------------------------------------------------------------------------------------------------------------------------
    @GetMapping("/goals/tree")
    @RequirePermission("hcm.goal.read")
    public List<Map<String, Object>> goalTree(@RequestParam("cycle") String cycle) {
        Principal by = CurrentUser.require();
        return performance.goalTree(cycle).stream().filter(g -> g.get("owner") == null || scope.canSeeEmployee(by, (String) g.get("owner"))).toList();
    }

    @GetMapping("/reviews/ninebox")
    @RequirePermission(HcmPermissions.NINEBOX_READ)
    public Map<String, Object> nineBox(@RequestParam("cycle") String cycle) { return performance.nineBox(cycle); }

    // ---- talent ------------------------------------------------------------------------------------------------------------------------------------
    @GetMapping("/competency/gaps")
    @RequirePermission("hcm.cassess.read")
    public List<Map<String, Object>> gaps(@RequestParam("employee") String employee, @RequestParam(name = "position", required = false) String position) {
        person(CurrentUser.require(), employee);
        return talent.gaps(employee, position);
    }

    @GetMapping("/idp/suggest")
    @RequirePermission("hcm.idp.read")
    public Map<String, Object> suggest(@RequestParam("employee") String employee, @RequestParam(name = "target", required = false) String target) {
        person(CurrentUser.require(), employee);
        return talent.suggestPlan(employee, target);
    }

    @GetMapping("/career-path")
    @RequirePermission("hcm.idp.read")
    public Map<String, Object> careerPath(@RequestParam("employee") String employee, @RequestParam(name = "depth", required = false, defaultValue = "3") int depth) {
        person(CurrentUser.require(), employee);
        return talent.careerPath(employee, depth);
    }

    @GetMapping("/succession/overview")
    @RequirePermission("hcm.succession.read")
    public Map<String, Object> succession(@RequestParam("company") String company) {
        company(CurrentUser.require(), company);
        return talent.successionOverview(company);
    }

    // ---- learning ----------------------------------------------------------------------------------------------------------------------------------
    @PostMapping("/learning/assign-by-rule")
    @RequirePermission(HcmPermissions.LEARNING_ASSIGN)
    public Map<String, Object> assign() { return learning.assignByRule(CurrentUser.require().username()); }

    @GetMapping("/learning/compliance")
    @RequirePermission(HcmPermissions.LEARNING_READ)
    public List<Map<String, Object>> compliance(@RequestParam("course") String course) { return learning.compliance(course); }

    @GetMapping("/learning/expiring")
    @RequirePermission(HcmPermissions.LEARNING_READ)
    public List<Map<String, Object>> expiring(@RequestParam(name = "days", required = false) Integer days) { return learning.expiring(days == null ? 60 : days); }

    // ---- compensation -------------------------------------------------------------------------------------------------------------------------------
    @GetMapping("/comp/budget")
    @RequirePermission(HcmPermissions.COMP_BUDGET)
    public Map<String, Object> budget(@RequestParam("cycle") String cycle, @RequestParam("manager") String manager) {
        Principal by = CurrentUser.require();
        if (!scope.isSelf(by, manager) && !core.isAll(by)) throw new PlatformException.Forbidden("You can see the budget of your own team.");
        return rewards.budget(cycle, manager);
    }

    @GetMapping("/comp/statement")
    @RequirePermission(HcmPermissions.COMP_STATEMENT)
    public Map<String, Object> statement(@RequestParam("employee") String employee, @RequestParam("cycle") String cycle) {
        Principal by = CurrentUser.require();
        if (!scope.isSelf(by, employee) && !core.isAll(by)) throw new PlatformException.Forbidden("A total-rewards statement is seen by the person it is about and by HR.");
        return rewards.statement(employee, cycle);
    }

    @GetMapping("/equity/vesting")
    @RequirePermission("hcm.equity.read")
    public List<Map<String, Object>> vesting(@RequestParam("employee") String employee, @RequestParam(name = "asOf", required = false) String asOf) {
        Principal by = CurrentUser.require();
        if (!scope.isSelf(by, employee) && !core.isAll(by)) throw new PlatformException.Forbidden("Equity awards are seen by the person they belong to and by HR.");
        return rewards.vesting(employee, asOf == null ? core.today() : LocalDate.parse(asOf));
    }

    // ---- surveys and analytics ------------------------------------------------------------------------------------------------------------------------
    @GetMapping("/surveys/{number}/results")
    @RequirePermission(HcmPermissions.SURVEY_RESULTS)
    public Map<String, Object> results(@PathVariable("number") String number) { return workforce.results(number); }

    @GetMapping("/analytics/workforce")
    @RequirePermission(HcmPermissions.ANALYTICS_READ)
    public Map<String, Object> workforceAnalytics(@RequestParam("company") String company) {
        Principal by = CurrentUser.require();
        company(by, company);
        return workforce.workforce(company, by.has(HcmPermissions.DIVERSITY_READ));
    }

    @GetMapping("/analytics/planning")
    @RequirePermission(HcmPermissions.PLANNING_READ)
    public Map<String, Object> planning(@RequestParam("company") String company) {
        company(CurrentUser.require(), company);
        return workforce.planning(company);
    }

    @GetMapping("/workforce/contract-expiry")
    @RequirePermission(HcmPermissions.WORKFORCE_READ)
    public List<Map<String, Object>> contractExpiry(@RequestParam(name = "days", required = false) Integer days) { return workforce.contractExpiry(days == null ? 30 : days); }
}
