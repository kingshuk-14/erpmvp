package com.alphaxine.alphavyne.hcm.api;

import com.alphaxine.alphavyne.platform.security.PermissionDef;
import com.alphaxine.alphavyne.platform.security.PermissionProvider;
import java.util.List;
import org.springframework.stereotype.Component;

/** Permissions of the gap waves B1/B2 that are not document or reference permissions (reports, row-level and service actions). Document permissions come from the document types. */
@Component
public class HcmB1Permissions implements PermissionProvider {
    public static final String MASS_CHANGE = "hcm.employee.masschange", EMPLOYEE_UPDATE_IMPORT = "hcm.employeeupdate.import", ATTENDANCE_IMPORT = "hcm.attendance.import", ORGUNIT_IMPORT = "hcm.orgunit.import", ASSET_IMPORT = "hcm.empasset.import",
            DIRECTORY_READ = "hcm.directory.read", CELEBRATIONS_READ = "hcm.celebrations.read", HC_BUDGET_READ = "hcm.hcbudgetreport.read", LIFECYCLE_READ = "hcm.lifecycle.read", ACCESS_LOG_READ = "hcm.accesslog.read",
            ATTENDANCE_REPORT = "hcm.attendancereport.read", PROJECT_INPUTS = "hcm.performanceinputs.read", FORECAST_READ = "hcm.workforceforecast.read", POLICY_REPORT = "hcm.policyreport.read", EXIT_REPORT = "hcm.exitreport.read",
            REFERRAL_REPORT = "hcm.referralreport.read", TRAINING_REPORT = "hcm.trainingreport.read", HELPDESK_REPORT = "hcm.helpdeskreport.read", FB360_RESULTS = "hcm.feedback360.results", MENTOR_MATCH = "hcm.mentoring.match",
            DSAR_EXPORT = "hcm.dsar.export", DSAR_ERASE = "hcm.dsar.erase", GRIEVANCE_MANAGE = "hcm.grievance.manage", BANK_READ_FULL = "hcm.empbank.reveal", SETTLEMENT_READ = "hcm.settlement.read", RATE_LOOKUP = "hcm.ratelookup.read",
            COMPA_READ = "hcm.comparatio.read", DUPLICATES_READ = "hcm.candidateduplicates.read", HIRING_REPORT = "hcm.hiringreport.read";

    @Override
    public List<PermissionDef> permissions() {
        return List.of(new PermissionDef(MASS_CHANGE, "Change employee data for many people in one run (dry run first; HCM-020)"),
                new PermissionDef(ATTENDANCE_REPORT, "Monthly attendance report of the people the caller may see (HCM-050)"),
                new PermissionDef(EXIT_REPORT, "Attrition and exit-reason report (HCM-069)"), new PermissionDef(POLICY_REPORT, "Policy acknowledgement report (HCM-109)"), new PermissionDef(HELPDESK_REPORT, "HR helpdesk service-level report (HCM-108)"),
                new PermissionDef(DIRECTORY_READ, "Search the employee directory: name, position, department and work email of active people (HCM-111)"), new PermissionDef(CELEBRATIONS_READ, "See work anniversaries and opted-in birthdays (HCM-110)"),
                new PermissionDef(TRAINING_REPORT, "Training budget against committed spend (HCM-083)"), new PermissionDef(PROJECT_INPUTS, "Performance inputs (project feedback, training, improvement plan) of the people the caller may see (HCM-077)"),
                new PermissionDef(MENTOR_MATCH, "Suggest mentors for a focus area (HCM-092)"), new PermissionDef(FB360_RESULTS, "Aggregated 360 feedback results; only shown above the minimum number of raters (HCM-075)"),
                new PermissionDef(REFERRAL_REPORT, "Referral status and referral bonuses payable (HCM-060)"), new PermissionDef(BANK_READ_FULL, "See the whole bank account number instead of the last four characters (HCM-013; reads are audited)"),
                new PermissionDef(LIFECYCLE_READ, "Employee lifecycle timeline of the people the caller may see (HCM-126)"), new PermissionDef(FORECAST_READ, "Workforce projection from a plan scenario (HCM-096)"),
                new PermissionDef(HC_BUDGET_READ, "Headcount budget against filled positions (HCM-122)"));
    }
}
