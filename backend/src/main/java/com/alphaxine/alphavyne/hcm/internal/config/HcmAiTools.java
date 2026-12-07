package com.alphaxine.alphavyne.hcm.internal.config;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.hcm.internal.service.LearningService;
import com.alphaxine.alphavyne.hcm.internal.service.SelfService;
import com.alphaxine.alphavyne.hcm.internal.service.WorkforceService;
import com.alphaxine.alphavyne.platform.ai.api.AiTool;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Copilot tools of HCM: read-only, run as the asking user. They call the same services as the screens, so row-level scope and the restricted diversity permission apply. */
public final class HcmAiTools {
    private HcmAiTools() {}

    @Component
    public static class MyProfile implements AiTool {
        private final SelfService self;
        public MyProfile(SelfService self) { this.self = self; }
        @Override public String name() { return "hcm.my_profile"; }
        @Override public String description() { return "The signed-in user's own employee profile: position, cost centre, manager, direct reports, open tasks and leave balance per leave type."; }
        @Override public String requiredPermission() { return HcmPermissions.SELF_READ; }
        @Override public List<Param> parameters() { return List.of(); }
        @Override public Object execute(Map<String, Object> args, Principal caller) { return self.profile(caller); }
    }

    @Component
    public static class MyInbox implements AiTool {
        private final SelfService self;
        public MyInbox(SelfService self) { this.self = self; }
        @Override public String name() { return "hcm.my_inbox"; }
        @Override public String description() { return "Everything waiting for the signed-in user in HCM: leave and timesheets to decide, reviews, goals, interviews, training, requested feedback, surveys. Read-only; decisions are taken on the screens."; }
        @Override public String requiredPermission() { return HcmPermissions.INBOX_READ; }
        @Override public List<Param> parameters() { return List.of(); }
        @Override public Object execute(Map<String, Object> args, Principal caller) { return Map.of("items", self.inbox(caller)); }
    }

    @Component
    public static class MyTeam implements AiTool {
        private final SelfService self;
        public MyTeam(SelfService self) { this.self = self; }
        @Override public String name() { return "hcm.my_team"; }
        @Override public String description() { return "The direct reports of the signed-in manager with position and whether each is on approved leave today."; }
        @Override public String requiredPermission() { return HcmPermissions.SELF_READ; }
        @Override public List<Param> parameters() { return List.of(); }
        @Override public Object execute(Map<String, Object> args, Principal caller) { return Map.of("team", self.team(caller)); }
    }

    @Component
    public static class WorkforceAnalytics implements AiTool {
        private final WorkforceService workforce;
        public WorkforceAnalytics(WorkforceService workforce) { this.workforce = workforce; }
        @Override public String name() { return "hcm.workforce_analytics"; }
        @Override public String description() { return "Headcount, attrition over the configured window, span of control and tenure for one company code. Diversity and pay-equity figures are included only for users with the restricted diversity permission; small groups are suppressed."; }
        @Override public String requiredPermission() { return HcmPermissions.ANALYTICS_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("companyCode", "string", "Company code", true)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            if (!(args.get("companyCode") instanceof String c) || c.isBlank()) return Map.of("error", "Give the company code.");
            if (!caller.canAccess(Principal.SCOPE_COMPANY_CODE, c.trim())) return Map.of("error", "You have no access to company code " + c.trim() + ".");
            return workforce.workforce(c.trim(), caller.has(HcmPermissions.DIVERSITY_READ));
        }
    }

    @Component
    public static class ComplianceTraining implements AiTool {
        private final LearningService learning;
        public ComplianceTraining(LearningService learning) { this.learning = learning; }
        @Override public String name() { return "hcm.compliance_training"; }
        @Override public String description() { return "Compliance-training status per employee for one course (COMPLIANT, ASSIGNED, EXPIRING, EXPIRED, MISSING) and the completions expiring within the given days."; }
        @Override public String requiredPermission() { return HcmPermissions.LEARNING_READ; }
        @Override public List<Param> parameters() { return List.of(new Param("course", "string", "Course code", true), new Param("days", "number", "Look-ahead for expiring completions (default 60)", false)); }

        @Override
        public Object execute(Map<String, Object> args, Principal caller) {
            if (!(args.get("course") instanceof String c) || c.isBlank()) return Map.of("error", "Give the course code.");
            int days = args.get("days") instanceof Number n ? n.intValue() : 60;
            return Map.of("status", learning.compliance(c.trim()), "expiring", learning.expiring(days));
        }
    }
}
