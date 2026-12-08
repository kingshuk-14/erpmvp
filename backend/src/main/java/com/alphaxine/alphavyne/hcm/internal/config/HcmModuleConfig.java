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
                CAREERS_PAGE_MIN = "hcm.careers.page_per_ip_minute", CAREERS_MIN_FORM_MS = "hcm.careers.min_form_seconds_ms", CAREERS_TRUST_PROXY = "hcm.careers.trust_forwarded_for";
        @Override public List<ConfigKeySpec> keys() {
            return List.of(new ConfigKeySpec(HOLIDAYS, ValueType.STRING, "Leave (legacy, still read): holidays as comma-separated dates (2026-12-25,2027-01-26), added to the Holiday records. Prefer Holiday records (Admin Console > Module configuration). None are built in", ""),
                    new ConfigKeySpec(MAX_DAILY_HOURS, ValueType.NUMBER, "Timesheets: DATA-INTEGRITY GUARD, not a working-time policy: the most hours one person may record on one day or in one punch (a day has 24 hours; this catches typing errors)", 16L),
                    new ConfigKeySpec(ONB_FALLBACK, ValueType.STRING, "Onboarding: login that receives tasks whose owner cannot be resolved (new hire without login, no buddy...); blank = such tasks are listed on the case instead", ""),
                    new ConfigKeySpec(MIN_SCORECARDS, ValueType.NUMBER, "Recruiting: submitted interview scorecards needed before an application can move to the offer stage", 1L),
                    new ConfigKeySpec(OFFER_TEMPLATE, ValueType.STRING, "Offer letter text with {candidate} {title} {salary} {currency} {startDate} {expiry} {company}. A placeholder wording for demo use: have your legal team set the real text", "Dear {candidate}, we are pleased to offer you the position of {title} at {company} with an annual base salary of {salary} {currency}, starting on {startDate}. This offer is valid until {expiry}. (Demo wording: replace with text approved by your legal team.)"),
                    new ConfigKeySpec(NINE_LOW, ValueType.NUMBER, "9-box: a rating at or below this percentage of the scale counts as low performance", 40L),
                    new ConfigKeySpec(NINE_HIGH, ValueType.NUMBER, "9-box: a rating at or above this percentage of the scale counts as high performance", 80L),
                    new ConfigKeySpec(MIN_GROUP, ValueType.NUMBER, "Analytics and surveys: groups smaller than this are suppressed (privacy)", 5L),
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
                    new ConfigKeySpec(CAREERS_TRUST_PROXY, ValueType.BOOLEAN, "Career site: take the client address from X-Forwarded-For (only when a trusted reverse proxy overwrites it; otherwise leave off and the per-address limit is not applied)", false));
        }
    }
}
