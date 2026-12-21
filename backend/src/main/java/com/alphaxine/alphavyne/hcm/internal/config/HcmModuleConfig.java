package com.alphaxine.alphavyne.hcm.internal.config;

import com.alphaxine.alphavyne.hcm.api.HcmPermissions;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import com.alphaxine.alphavyne.platform.shell.api.ModuleDescriptor;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.stereotype.Component;

@Configuration
public class HcmModuleConfig {
    @Bean
    public ModuleDescriptor hcmModuleTile() {
        return new ModuleDescriptor("hcm", "Human Capital (HCM)", "Employee central, recruiting, onboarding, goals and reviews, learning, succession, compensation planning, analytics. Payroll is not built.", "/hcm", HcmPermissions.MODULE_ACCESS, 130);
    }

    @Component
    public static class Keys implements ConfigKeyProvider {
        public static final String HOLIDAYS = "hcm.leave.holidays", MAX_DAILY_HOURS = "hcm.timesheet.max_daily_hours", ONB_FALLBACK = "hcm.onboarding.fallback_assignee", MIN_SCORECARDS = "hcm.recruiting.min_scorecards",
                OFFER_TEMPLATE = "hcm.offer.letter_template", NINE_LOW = "hcm.ninebox.low_max_pct", NINE_HIGH = "hcm.ninebox.high_min_pct", MIN_GROUP = "hcm.analytics.min_group_size", MAX_MERIT_BPS = "hcm.comp.max_merit_bps",
                POS_WORDS = "hcm.survey.positive_words", NEG_WORDS = "hcm.survey.negative_words", ATTRITION_MONTHS = "hcm.planning.horizon_months",
                CAREERS_IP_HOUR = "hcm.careers.apply_per_ip_hour", CAREERS_EMAIL_DAY = "hcm.careers.apply_per_email_day", CAREERS_SITE_HOUR = "hcm.careers.apply_per_site_hour", CAREERS_SITE_DAY = "hcm.careers.apply_per_site_day",
                CAREERS_PAGE_MIN = "hcm.careers.page_per_ip_minute", CAREERS_MIN_FORM_MS = "hcm.careers.min_form_seconds_ms", CAREERS_TRUST_PROXY = "hcm.careers.trust_forwarded_for", USE_CHAINS = "hcm.approvals.use_chains",
                LEAVE_PRO_RATA = "hcm.leave.pro_rata_default", LEAVE_CARRY_EXPIRY_MONTHS = "hcm.leave.carry_over_expiry_month_default",
                HALF_DAY = "hcm.leave.half_day_enabled", HOURLY = "hcm.leave.hourly_enabled", HOURS_PER_DAY = "hcm.leave.hours_per_day", EMPLOYEE_CHAINS = "hcm.approvals.employee_changes", PROBATION_MONTHS = "hcm.probation.default_months", PROBATION_WARN_DAYS = "hcm.probation.warn_days", NOTICE_DAYS_DEFAULT = "hcm.notice.default_days",
                TS_PM_APPROVAL = "hcm.timesheet.project_manager_approval", TS_BILLABLE_REQUIRED = "hcm.timesheet.billable_required", REPORT_ROW_CAP = "hcm.reports.max_rows";
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(HOURLY, ValueType.BOOLEAN, "Leave (HCM-037): allow hourly leave (day part HOURS with the minutes taken, on a single working day, 15 minutes up to less than a full day). The balance is charged in half days, rounded up once over all of the person's hourly leave of the year. Off = no hourly leave", false),
                    new ConfigKeySpec(HOURS_PER_DAY, ValueType.NUMBER, "Leave (HCM-037): hours in a standard working day, to turn the minutes of hourly leave into days (a POLICY value: HR owns it; the shipped 8 is a placeholder)", 8L),
                    new ConfigKeySpec(HALF_DAY, ValueType.BOOLEAN, "Leave (HCM-037): allow half-day leave (a request with day part FIRST_HALF or SECOND_HALF on a single working day, counted as 0.5). Off = whole days only, exactly as before", false),
                    new ConfigKeySpec(EMPLOYEE_CHAINS, ValueType.BOOLEAN, "HR approvals (HCM-004): route job change and termination of an employee through the generic approval chains (Admin Console, Approvals; document type hcm.EMPLOYEE). Off = the HR permission decides directly, as before. With no chain configured the action runs at once either way", false),
                    new ConfigKeySpec(PROBATION_MONTHS, ValueType.NUMBER, "Probation (HCM-123): months from the joining date to the probation end date when none is entered; 0 = no default (the date is then entered by hand). A POLICY value: HR owns it; none is shipped", 0L),
                    new ConfigKeySpec(PROBATION_WARN_DAYS, ValueType.NUMBER, "Probation (HCM-123): days before the probation end date from which the confirmation is listed as due and the manager is reminded", 14L),
                    new ConfigKeySpec(NOTICE_DAYS_DEFAULT, ValueType.NUMBER, "Offboarding (HCM-124): notice period in days used when the employee record names none; 0 = none assumed (the last day is then entered by hand). A POLICY value: contract terms differ, none is shipped", 0L),
                    new ConfigKeySpec(TS_PM_APPROVAL, ValueType.BOOLEAN, "Timesheets (HCM-046): the manager of a project booked in a timesheet line (project manager) may approve or reject those hours (the line-manager approval stays). Off = only the line manager or HR decides, as before", false),
                    new ConfigKeySpec(TS_BILLABLE_REQUIRED, ValueType.BOOLEAN, "Timesheets (HCM-047): every timesheet line must carry a billable flag and an activity type. Off = both optional, as before", false),
                    new ConfigKeySpec(com.alphaxine.alphavyne.hcm.internal.service.A1Reports.STD_HOURS, ValueType.NUMBER, "Utilisation (HCM-052, 095): hours of a standard working day, the basis of available hours. A POLICY value of the customer (the shipped 8 is a demo default)", 8L),
                    new ConfigKeySpec(com.alphaxine.alphavyne.hcm.internal.service.A1Reports.BENCH_BELOW, ValueType.NUMBER, "Utilisation (HCM-095): an employee whose billable share of available hours is below this percentage is listed as bench. A POLICY value (the shipped 25 is a demo default)", 25L),
                    new ConfigKeySpec(REPORT_ROW_CAP, ValueType.NUMBER, "HR reports and exports (HCM-095, 097): the most rows one report or CSV export returns", 5000L),
                    new ConfigKeySpec(HOLIDAYS, ValueType.STRING, "Leave (legacy, still read): holidays as comma-separated dates (2026-12-25,2027-01-26), added to the Holiday records. Prefer Holiday records (Admin Console > Module configuration). None are built in", ""),
                    new ConfigKeySpec(LEAVE_PRO_RATA, ValueType.BOOLEAN, "Leave policy default (A-742, pilot): pro-rata for a person who joins during the year (joining month counts whole, days rounded down). Used for every leave type whose own Pro-rata field is blank; a type that sets the field itself keeps its own value. A POLICY value: HR owns it and the Chairman signs it", true),
                    new ConfigKeySpec(LEAVE_CARRY_EXPIRY_MONTHS, ValueType.NUMBER, "Leave policy default (A-742, pilot): carried-over days lapse at the end of this month of the new year (3 = 31 March; leave begun on or before that date keeps its days). Used for every leave type whose own field is blank; 0 = they never lapse. A POLICY value: HR owns it and the Chairman signs it", 3L),
                    new ConfigKeySpec(MAX_DAILY_HOURS, ValueType.NUMBER, "Timesheets: DATA-INTEGRITY GUARD, not a working-time policy: the most hours one person may record on one day or in one punch (a day has 24 hours; this catches typing errors)", 16L),
                    new ConfigKeySpec(ONB_FALLBACK, ValueType.STRING, "Onboarding: login that receives tasks whose owner cannot be resolved (new hire without login, no buddy...); blank = such tasks are listed on the case instead", ""),
                    new ConfigKeySpec(MIN_SCORECARDS, ValueType.NUMBER, "Recruiting: submitted interview scorecards needed before an application can move to the offer stage", 1L),
                    new ConfigKeySpec(OFFER_TEMPLATE, ValueType.STRING, "Offer letter text with {candidate} {title} {salary} {currency} {startDate} {expiry} {company}. A placeholder wording for demo use: have your legal team set the real text", "Dear {candidate}, we are pleased to offer you the position of {title} at {company} with an annual base salary of {salary} {currency}, starting on {startDate}. This offer is valid until {expiry}. (Demo wording: replace with text approved by your legal team.)"),
                    new ConfigKeySpec(NINE_LOW, ValueType.NUMBER, "9-box: a rating at or below this percentage of the scale counts as low performance", 40L),
                    new ConfigKeySpec(NINE_HIGH, ValueType.NUMBER, "9-box: a rating at or above this percentage of the scale counts as high performance", 80L),
                    new ConfigKeySpec(MIN_GROUP, ValueType.NUMBER, "Analytics and surveys: groups smaller than this are suppressed (privacy). Sensitive fields (gender) stay suppressed below a group of 10 (A-23, Legal SME 2026-12-08)", 10L),
                    new ConfigKeySpec(MAX_MERIT_BPS, ValueType.NUMBER, "Compensation: the largest merit increase one plan may propose, in basis points (demo default, set your own policy)", 2000L),
                    new ConfigKeySpec(POS_WORDS, ValueType.STRING, "Survey sentiment: comma-separated positive words (simple keyword lexicon, English demo list)", "good,great,excellent,happy,supportive,love,clear,helpful,fair,proud"),
                    new ConfigKeySpec(NEG_WORDS, ValueType.STRING, "Survey sentiment: comma-separated negative words (simple keyword lexicon, English demo list)", "bad,poor,unhappy,stress,stressed,unclear,unfair,overworked,toxic,frustrating"),
                    new ConfigKeySpec(ATTRITION_MONTHS, ValueType.NUMBER, "Workforce planning: months ahead for the projected leavers", 12L),
                    new ConfigKeySpec(CAREERS_IP_HOUR, ValueType.NUMBER, "Career site: applications accepted per client address per hour (public form; demo default, A-226)", 5L),
                    new ConfigKeySpec(CAREERS_EMAIL_DAY, ValueType.NUMBER, "Career site: applications accepted per email address per day", 3L),
                    new ConfigKeySpec(CAREERS_SITE_HOUR, ValueType.NUMBER, "Career site: applications accepted per career site per hour, whoever sends them (flood guard)", 60L),
                    new ConfigKeySpec(CAREERS_SITE_DAY, ValueType.NUMBER, "Career site: applications accepted per career site per day", 500L),
                    new ConfigKeySpec(CAREERS_PAGE_MIN, ValueType.NUMBER, "Career site: public page views per client address per minute", 60L),
                    new ConfigKeySpec(CAREERS_MIN_FORM_MS, ValueType.NUMBER, "Career site: a form submitted faster than this many milliseconds after it was shown is treated as a robot", 2500L),
                    new ConfigKeySpec(USE_CHAINS, ValueType.BOOLEAN, "HR approvals (HCM-003): route leave and timesheet approval through the generic approval chains (Admin Console, Approvals); off = the HR approver permission decides directly. With no chain configured the action runs at once either way", false),
                    new ConfigKeySpec(CAREERS_TRUST_PROXY, ValueType.BOOLEAN, "Career site: take the client address from X-Forwarded-For (only when a trusted reverse proxy overwrites it; otherwise leave off and the per-address limit is not applied)", false));
        }
    }
}
