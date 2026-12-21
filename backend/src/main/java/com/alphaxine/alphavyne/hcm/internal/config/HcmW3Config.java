package com.alphaxine.alphavyne.hcm.internal.config;

import com.alphaxine.alphavyne.platform.config.api.ConfigKeyProvider;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec;
import com.alphaxine.alphavyne.platform.config.api.ConfigKeySpec.ValueType;
import java.util.List;
import org.springframework.stereotype.Component;

/** Switches and policy values of the HCM gap wave 3. All off by default, fail closed. No statutory or policy value ships: a blank or zero value means "not set". */
@Component
public class HcmW3Config implements ConfigKeyProvider {
    public static final String COMPOFF_EXPIRE = "hcm.compoff.expiry_enforce", PREBOARD_LINK = "hcm.preboarding.link_enabled", PREBOARD_DAYS = "hcm.preboarding.link_valid_days", PREBOARD_KINDS = "hcm.preboarding.portal_kinds",
            NURTURE_CAMPAIGNS = "hcm.nurture.campaigns_enabled", NURTURE_GAP = "hcm.nurture.min_gap_days", NURTURE_OPTOUT_DAYS = "hcm.nurture.optout_link_days", COUNTRY_REPORT = "hcm.countrydata.report_enabled",
            LETTERS = "hcm.letters.enabled", LETTER_REQUIRE_EXIT = "hcm.letters.exit_letters_need_exit", MASTER_REPORT = "hcm.master.completeness_enabled", MASTER_FIELDS = "hcm.master.required_fields", HR_RETENTION_REPORT = "hcm.retention.report_enabled", SPECIAL_LEAVE = "hcm.leave.special_types_enabled";

    @Override public List<ConfigKeySpec> keys() {
        return List.of(
                new ConfigKeySpec(COMPOFF_EXPIRE, ValueType.BOOLEAN, "Compensatory time that passed its use-by date (hcm.compoff.expiry_days) is taken off the balance by the daily job or the expire action, oldest first, only to the extent it is still unused (HCM-040). Off: the date is information only (A-2280)", false),
                new ConfigKeySpec(PREBOARD_LINK, ValueType.BOOLEAN, "A new hire completes their pre-boarding tasks through a one-time link without a login (HCM-063). Off: refused (A-2281)", false),
                new ConfigKeySpec(PREBOARD_DAYS, ValueType.NUMBER, "Days a pre-boarding link stays valid (never beyond the start date)", 14L),
                new ConfigKeySpec(PREBOARD_KINDS, ValueType.STRING_LIST, "Kinds of pre-boarding task shown on the link (the new hire does these without a login)", List.of("DOCUMENT", "FORM", "POLICY")),
                new ConfigKeySpec(NURTURE_CAMPAIGNS, ValueType.BOOLEAN, "Candidate nurturing campaigns: a series of messages to a talent pool, with one-click opt-out and a log per candidate (HCM-062). Off: refused (A-2282)", false),
                new ConfigKeySpec(NURTURE_GAP, ValueType.NUMBER, "Fewest days between two campaign messages to the same candidate (0 = no limit; a policy value, none ships)", 0L),
                new ConfigKeySpec(NURTURE_OPTOUT_DAYS, ValueType.NUMBER, "Days an opt-out link in a campaign message stays valid", 365L),
                new ConfigKeySpec(COUNTRY_REPORT, ValueType.BOOLEAN, "Report of employees whose country-specific data is missing or invalid against the rules entered for the country (HCM-011). Off: refused", false),
                new ConfigKeySpec(LETTERS, ValueType.BOOLEAN, "Letters from text templates with merge fields (appointment, increment, experience, relieving; HCM-017, HCM-071). Off: refused (A-2283)", false),
                new ConfigKeySpec(LETTER_REQUIRE_EXIT, ValueType.BOOLEAN, "Experience and relieving letters can only be written for a person who has left (status TERMINATED)", true),
                new ConfigKeySpec(MASTER_REPORT, ValueType.BOOLEAN, "Employee master completeness report: active people without a value in the fields named in hcm.master.required_fields (HCM-001). Off: refused", false),
                new ConfigKeySpec(MASTER_FIELDS, ValueType.STRING_LIST, "Employee fields that must be filled in for the completeness report (company policy; none ships)", List.of()),
                new ConfigKeySpec(HR_RETENTION_REPORT, ValueType.BOOLEAN, "Report of HR records past their retention period (HCM-114). Reports only; deleting stays the data subject erasure action (A-2284)", false),
                new ConfigKeySpec(SPECIAL_LEAVE, ValueType.BOOLEAN, "Statutory and special leave types (HCM-041) may carry an eligibility rule (gender, minimum service, once per career or per event). Off: the rule fields are ignored (A-2285)", false));
    }
}
