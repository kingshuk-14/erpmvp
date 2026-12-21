package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.records.api.RecordPermissions;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class HcmPermissions implements PermissionProvider {
    public static final String MODULE_ACCESS = "hcm.module.access", ORGCHART_READ = "hcm.orgchart.read", BALANCE_READ = "hcm.leavebalance.read",
            SELF_READ = "hcm.self.read", INBOX_READ = "hcm.inbox.read", SCOPE_ALL = "hcm.scope.all", ANALYTICS_READ = "hcm.analytics.read", DIVERSITY_READ = "hcm.diversity.read", PLANNING_READ = "hcm.planning.read", WORKFORCE_READ = "hcm.workforce.read",
            LEARNING_ASSIGN = "hcm.learning.assign", LEARNING_READ = "hcm.learning.read", COMP_STATEMENT = "hcm.statement.read", COMP_BUDGET = "hcm.compbudget.read", SURVEY_RESPOND = "hcm.survey.respond", SURVEY_RESULTS = "hcm.survey.results", NINEBOX_READ = "hcm.ninebox.read",
            WORKFORCE_MANAGE = "hcm.workforce.manage", LABOUR_READ = "hcm.labour.read",
            UTILISATION_READ = "hcm.utilisation.read", TS_COMPLIANCE_READ = "hcm.timesheetcompliance.read", TS_COMPLIANCE_REMIND = "hcm.timesheetcompliance.remind", PROBATION_READ = "hcm.probation.read", REPORT_RUN = "hcm.report.run", SKILLS_SEARCH = "hcm.skills.search";

    @Override
    public List<PermissionDef> permissions() {
        return RecordPermissions.forModule(new HcmDocTypes(), new PermissionDef(MODULE_ACCESS, "Open the Human Capital module"), new PermissionDef(ORGCHART_READ, "View the reporting structure and headcount"), new PermissionDef(BALANCE_READ, "View leave balances"),
                new PermissionDef(SELF_READ, "See my own profile, team and leave balance (self-service)"), new PermissionDef(INBOX_READ, "See my inbox of things waiting for me"),
                new PermissionDef(SCOPE_ALL, "See the people records of everyone, not only my own and my team's (HR, auditors)"), new PermissionDef(ANALYTICS_READ, "View workforce analytics (headcount, attrition, span of control, tenure)"),
                new PermissionDef(DIVERSITY_READ, "View diversity and pay-by-group analytics and the self-declared gender field (restricted)"), new PermissionDef(PLANNING_READ, "View workforce planning (vacancies, projected leavers, skill gaps)"),
                new PermissionDef(WORKFORCE_READ, "View contract and contingent worker reports"), new PermissionDef(LEARNING_ASSIGN, "Run compliance training assignment by rule"), new PermissionDef(LEARNING_READ, "View compliance and expiry reports"),
                new PermissionDef(COMP_STATEMENT, "View total-rewards statements"), new PermissionDef(COMP_BUDGET, "View compensation budgets of a manager's team"), new PermissionDef(SURVEY_RESPOND, "Answer pulse surveys"),
                new PermissionDef(SURVEY_RESULTS, "View pulse survey results"), new PermissionDef(NINEBOX_READ, "View the 9-box of a review cycle (calibration)"),
                new PermissionDef(WORKFORCE_MANAGE, "Withdraw site access of contract workers whose contract has ended"), new PermissionDef(LABOUR_READ, "Read approved worked hours by activity (labour hand-off to PS/PP)"),
                new PermissionDef(UTILISATION_READ, "View utilisation, bench and time evaluation of the people the caller may see"), new PermissionDef(TS_COMPLIANCE_READ, "View who has not submitted a timesheet"), new PermissionDef(TS_COMPLIANCE_REMIND, "Send timesheet reminders (publishes reminder events)"),
                new PermissionDef(PROBATION_READ, "View probation and confirmation due"), new PermissionDef(REPORT_RUN, "Run the ad hoc employee report and export it to CSV"), new PermissionDef(SKILLS_SEARCH, "Search the skills register"));
    }
}
