package com.alphaxine.alphavyne.hcm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Switches and policy values of the HCM gap waves B1/B2. Every feature has one switch, off by default and fail closed: a document kind of a feature that is off cannot be created and its actions are refused.
 * No statutory value, rate, limit or wording is shipped: each number below is a policy the company enters (0 or blank = unset).
 */
@Component
public class HcmB1Config implements ConfigKeyProvider {
    /** Document kind to the switch that must be on before one can be created or acted on. */
    public static final Map<String, String> KIND_SWITCH = Map.ofEntries(
            Map.entry("ORGUNIT", "hcm.orgunit.enabled"), Map.entry("ORGHISTORY", "hcm.orghistory.enabled"), Map.entry("EMPCHANGE", "hcm.effective_dating.enabled"), Map.entry("REPORTLINE", "hcm.matrix.enabled"),
            Map.entry("ASSIGNMENT", "hcm.concurrent.enabled"), Map.entry("EMPCONTACT", "hcm.contacts.enabled"), Map.entry("DEPENDANT", "hcm.dependants.enabled"), Map.entry("ATTENDANCE", "hcm.attendance.enabled"),
            Map.entry("ATTREG", "hcm.attendance.enabled"), Map.entry("COMPOFF", "hcm.compoff.enabled"), Map.entry("EXITINT", "hcm.exit_interview.enabled"), Map.entry("EMPASSET", "hcm.assets.enabled"),
            Map.entry("POLICY", "hcm.policy.enabled"), Map.entry("POLICYACK", "hcm.policy.enabled"), Map.entry("ANNOUNCEMENT", "hcm.announcements.enabled"), Map.entry("HRCASE", "hcm.helpdesk.enabled"),
            Map.entry("TRAINREQ", "hcm.training_requests.enabled"), Map.entry("LEARNPLAN", "hcm.learning_plans.enabled"), Map.entry("MENTORSHIP", "hcm.mentoring.enabled"), Map.entry("FB360", "hcm.feedback360.enabled"),
            Map.entry("FB360RESP", "hcm.feedback360.enabled"), Map.entry("PIP", "hcm.pip.enabled"), Map.entry("PROJFEEDBACK", "hcm.project_feedback.enabled"), Map.entry("REFERRAL", "hcm.referrals.enabled"),
            Map.entry("EMPBANK", "hcm.bank.enabled"), Map.entry("DSAR", "hcm.dsar.enabled"), Map.entry("CONSENT", "hcm.consent.enabled"), Map.entry("GRIEVANCE", "hcm.grievance.enabled"), Map.entry("BGV", "hcm.bgv.enabled"),
            Map.entry("FORMSUB", "hcm.forms.enabled"), Map.entry("TRAVELREQ", "hcm.travel.enabled"), Map.entry("INCENTIVE", "hcm.incentives.enabled"), Map.entry("BENEFITENROL", "hcm.benefits.enabled"));

    public static final String EFFECTIVE = "hcm.effective_dating.enabled", CUSTOM_FIELDS = "hcm.custom_fields.enabled", PARTNER_SCOPE = "hcm.scope.partner_enabled", MATRIX = "hcm.matrix.enabled", REHIRE = "hcm.rehire.enabled",
            ACCRUAL_RULES = "hcm.leave.accrual_rules_enabled", SCHEDULES = "hcm.schedule.enabled", JOB_REQUIRED = "hcm.jobcatalogue.required", ORGUNIT_REQUIRED = "hcm.orgunit.required", MASS_CHANGE = "hcm.masschange.enabled",
            ORG_HISTORY = "hcm.orghistory.enabled", ACCESS_LOG = "hcm.access_log.enabled", DIRECTORY = "hcm.directory.enabled", BIRTHDAYS = "hcm.celebrations.enabled", HC_BUDGET = "hcm.headcount_budget.enabled",
            LIFECYCLE = "hcm.lifecycle_trail.enabled", ASSET_BLOCK = "hcm.assets.block_completion", RULES_SET = "hcm.rules.set_actions_enabled", WORKFORCE_FORECAST = "hcm.workforce_forecast.enabled",
            LATE_AFTER = "hcm.attendance.late_after", MAX_REGULARISE_DAYS = "hcm.attendance.max_regularise_days", COMPOFF_LEAVE_TYPE = "hcm.compoff.leave_type", COMPOFF_FULL_HOURS = "hcm.compoff.full_day_hours",
            COMPOFF_HALF_HOURS = "hcm.compoff.half_day_hours", COMPOFF_EXPIRY_DAYS = "hcm.compoff.expiry_days", TRAIN_BUDGET_CHECK = "hcm.training.budget_check", FB360_MIN_RATERS = "hcm.feedback360.min_raters",
            MENTOR_MAX = "hcm.mentoring.max_mentees", REFERRAL_BONUS = "hcm.referral.bonus_minor", REFERRAL_AFTER_DAYS = "hcm.referral.payable_after_days", HELPDESK_SLA_HOURS = "hcm.helpdesk.default_sla_hours",
            POLICY_REACK_DAYS = "hcm.policy.reack_days", MASS_CAP = "hcm.masschange.max_rows", ANNOUNCE_DAYS = "hcm.celebrations.window_days", DSAR_DAYS = "privacy.request.response_days", GRIEVANCE_DAYS = "hcm.grievance.target_days";

    @Override public List<ConfigKeySpec> keys() {
        List<ConfigKeySpec> out = new ArrayList<>();
        KIND_SWITCH.values().stream().distinct().sorted().forEach(k -> out.add(new ConfigKeySpec(k, ValueType.BOOLEAN, "HCM gap wave B1/B2 switch: allows the document kinds of this feature to be created and acted on. Off = the feature is closed (fail closed), nothing else changes", false)));
        out.add(new ConfigKeySpec(EFFECTIVE, ValueType.BOOLEAN, "Effective dating (HCM-002): a job change with a future effective date is kept as a scheduled change and applied by the daily job on that date. Off = every change applies at once, as before. Also opens the EMPCHANGE kind", false));
        out.add(new ConfigKeySpec(CUSTOM_FIELDS, ValueType.BOOLEAN, "Custom employee fields (HCM-023): the custom field definitions (reference kind CUSTOM_FIELD) are enforced on the employee's custom data. Off = the custom data text is not read or validated. A-1202", false));
        out.add(new ConfigKeySpec(PARTNER_SCOPE, ValueType.BOOLEAN, "Row-level access (HCM-024): an HR partner definition (reference kind HR_PARTNER) widens what its login sees to a department, cost centre or location, and may add skip-level managers. Off = own line plus hcm.scope.all, as before", false));
        out.add(new ConfigKeySpec(MATRIX, ValueType.BOOLEAN, "Matrix and dotted-line reporting (HCM-028): a REPORTLINE may give a second manager visibility, and approval of leave or timesheets where it says so. Off = one manager only, as before", false));
        out.add(new ConfigKeySpec(REHIRE, ValueType.BOOLEAN, "Rehire (HCM-019): the Rehire action on a terminated employee creates a new employee record linked to the earlier stint. Off = refused", false));
        out.add(new ConfigKeySpec(ACCRUAL_RULES, ValueType.BOOLEAN, "Leave accrual rules (HCM-033): ACCRUAL_RULE records (tenure bands, grade, waiting months) replace the flat entitlement of a leave type for the people they match. Off = the flat entitlement of the leave type, as before. A-21", false));
        out.add(new ConfigKeySpec(SCHEDULES, ValueType.BOOLEAN, "Work schedules (HCM-039): the working week of an employee with a work schedule follows the schedule (weekdays, alternate Saturdays). Off = Monday to Friday for everyone, as before. A-21", false));
        out.add(new ConfigKeySpec(JOB_REQUIRED, ValueType.BOOLEAN, "Job catalogue (HCM-006): a job code from the catalogue (reference kind JOB) is required on every new employee and position. Off = optional (still checked when entered)", false));
        out.add(new ConfigKeySpec(ORGUNIT_REQUIRED, ValueType.BOOLEAN, "Organisation units (HCM-026): an organisation unit is required on every new employee. Off = optional (still checked when entered)", false));
        out.add(new ConfigKeySpec(MASS_CHANGE, ValueType.BOOLEAN, "Mass change (HCM-020): the mass-change service and the EMPLOYEE_UPDATE importer may change employee data for many people in one run, with a dry run first", false));
        out.add(new ConfigKeySpec(MASS_CAP, ValueType.NUMBER, "Mass change (HCM-020): the most employees one run may change (0 = 200)", 200L));
        out.add(new ConfigKeySpec(ORG_HISTORY, ValueType.BOOLEAN, "Organisation history (HCM-030): every change of an organisation unit or position writes a version (ORGHISTORY) so the structure can be shown as of a date", false));
        out.add(new ConfigKeySpec(ACCESS_LOG, ValueType.BOOLEAN, "Access log (HCM-025): a read of salary, equity, bank, grievance or personal-data records through the HR screens is written to the audit trail with who and which record (not the content). Off = writes only are audited, as before. DPDP accountability", false));
        out.add(new ConfigKeySpec(DIRECTORY, ValueType.BOOLEAN, "Employee directory (HCM-111): everyone with hcm.directory.read may search name, designation, department and work contact of active employees (no personal data). Off = refused", false));
        out.add(new ConfigKeySpec(BIRTHDAYS, ValueType.BOOLEAN, "Birthdays and anniversaries (HCM-110): the celebrations list shows work anniversaries and the birthdays of people who opted in. Off = refused", false));
        out.add(new ConfigKeySpec(ANNOUNCE_DAYS, ValueType.NUMBER, "Birthdays and anniversaries (HCM-110): days ahead the list looks", 14L));
        out.add(new ConfigKeySpec(HC_BUDGET, ValueType.BOOLEAN, "Headcount budget (HCM-122): the headcount budget report (approved against filled and open requisitions) may be run", false));
        out.add(new ConfigKeySpec(LIFECYCLE, ValueType.BOOLEAN, "Lifecycle trail (HCM-126): the employee lifecycle timeline (audit events and job history) is available on the employee record", false));
        out.add(new ConfigKeySpec(ASSET_BLOCK, ValueType.BOOLEAN, "Assets (HCM-125): a resignation cannot be completed while the employee still holds issued assets (returned or recorded lost). Off = assets are listed on the clearance only", false));
        out.add(new ConfigKeySpec(RULES_SET, ValueType.BOOLEAN, "Rules engine (HCM-022): HR rules may use the outcome SET (write a value or another field into the document) and compare to another field with @field. Off = BLOCK, FLAG and TASK only, as before", false));
        out.add(new ConfigKeySpec(WORKFORCE_FORECAST, ValueType.BOOLEAN, "Workforce planning (HCM-096): the month-by-month headcount projection from plan scenarios (growth and attrition) may be run", false));
        out.add(new ConfigKeySpec(LATE_AFTER, ValueType.STRING, "Attendance (HCM-050): clock-in time (HH:mm) after which an attendance record counts as a late mark. A POLICY value: blank = no late marks", ""));
        out.add(new ConfigKeySpec(MAX_REGULARISE_DAYS, ValueType.NUMBER, "Attendance (HCM-050): how many days back a regularisation may reach (0 = no limit). A POLICY value", 0L));
        out.add(new ConfigKeySpec(COMPOFF_LEAVE_TYPE, ValueType.STRING, "Comp-off (HCM-040): code of the leave type that approved compensatory time is credited to as a GRANT adjustment. Blank = the claim is recorded and approved but no balance is credited. A-21", ""));
        out.add(new ConfigKeySpec(COMPOFF_FULL_HOURS, ValueType.NUMBER, "Comp-off (HCM-040): hours worked on a weekend or holiday that earn a full day (0 = unset: nothing is earned). A POLICY value, A-21", 0L));
        out.add(new ConfigKeySpec(COMPOFF_HALF_HOURS, ValueType.NUMBER, "Comp-off (HCM-040): hours that earn half a day (0 = unset). A POLICY value, A-21", 0L));
        out.add(new ConfigKeySpec(COMPOFF_EXPIRY_DAYS, ValueType.NUMBER, "Comp-off (HCM-040): days after the work date by which the credit must be used (0 = no expiry recorded). A POLICY value", 0L));
        out.add(new ConfigKeySpec(TRAIN_BUDGET_CHECK, ValueType.BOOLEAN, "Training (HCM-083): approving a training request is refused when it would take the cost centre's training budget of the year over its limit (TRAINING_BUDGET). Off = the overrun is only shown", false));
        out.add(new ConfigKeySpec(FB360_MIN_RATERS, ValueType.NUMBER, "360 feedback (HCM-075): fewest submitted raters of one relationship (peers, direct reports) before their averages are shown; below it they are merged into 'others' or hidden. A POLICY value", 3L));
        out.add(new ConfigKeySpec(MENTOR_MAX, ValueType.NUMBER, "Mentoring (HCM-092): the most mentees a mentor takes at a time when the mentor profile names no number (0 = 2)", 2L));
        out.add(new ConfigKeySpec(REFERRAL_BONUS, ValueType.NUMBER, "Referrals (HCM-060): referral bonus in minor currency units (0 = none). A POLICY value; paying it is outside HCM", 0L));
        out.add(new ConfigKeySpec(REFERRAL_AFTER_DAYS, ValueType.NUMBER, "Referrals (HCM-060): days after the referred person joins before the bonus is shown as payable (0 = on joining)", 0L));
        out.add(new ConfigKeySpec(HELPDESK_SLA_HOURS, ValueType.NUMBER, "HR helpdesk (HCM-108): response target in hours when the case category names none (0 = no target)", 0L));
        out.add(new ConfigKeySpec(POLICY_REACK_DAYS, ValueType.NUMBER, "Policy library (HCM-109): days after which an acknowledgement is due again (0 = acknowledge once per version). A POLICY value", 0L));
        out.add(new ConfigKeySpec(GRIEVANCE_DAYS, ValueType.NUMBER, "Grievance and POSH cases (HCM-118): target days to close a case (0 = none shown). The legal timelines are set by Legal, A-1604", 0L));
        Map<String, ConfigKeySpec> byKey = new java.util.LinkedHashMap<>();   // a feature that has its own description replaces the generic switch text
        for (ConfigKeySpec k : out) byKey.put(k.key(), k);
        return new ArrayList<>(byKey.values());
    }
}
