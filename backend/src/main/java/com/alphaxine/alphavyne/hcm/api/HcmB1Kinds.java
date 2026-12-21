package com.alphaxine.alphavyne.hcm.api;

/** Document and reference kinds of the gap waves B1/B2 (HCM). Every kind is gated by a switch that is off by default (see HcmB1Config). */
public final class HcmB1Kinds {
    private HcmB1Kinds() {}

    // organisation and employee master
    public static final String ORGUNIT = "ORGUNIT", ORGHISTORY = "ORGHISTORY", EMPCHANGE = "EMPCHANGE", REPORTLINE = "REPORTLINE", ASSIGNMENT = "ASSIGNMENT", EMPCONTACT = "EMPCONTACT", DEPENDANT = "DEPENDANT";
    // time and attendance
    public static final String ATTENDANCE = "ATTENDANCE", ATTREG = "ATTREG", COMPOFF = "COMPOFF";
    // lifecycle, service and policy
    public static final String EXITINT = "EXITINT", EMPASSET = "EMPASSET", POLICY = "POLICY", POLICYACK = "POLICYACK", ANNOUNCEMENT = "ANNOUNCEMENT", HRCASE = "HRCASE";
    // talent
    public static final String TRAINREQ = "TRAINREQ", LEARNPLAN = "LEARNPLAN", MENTORSHIP = "MENTORSHIP", FB360 = "FB360", FB360RESP = "FB360RESP", PIP = "PIP", PROJFEEDBACK = "PROJFEEDBACK", REFERRAL = "REFERRAL";
    // privacy, personal data and requests
    public static final String EMPBANK = "EMPBANK", DSAR = "DSAR", CONSENT = "CONSENT", GRIEVANCE = "GRIEVANCE", BGV = "BGV", FORMSUB = "FORMSUB", TRAVELREQ = "TRAVELREQ", INCENTIVE = "INCENTIVE", BENEFITENROL = "BENEFITENROL";

    // reference kinds (configuration)
    public static final String R_JOB = "JOB", R_WORK_SCHEDULE = "WORK_SCHEDULE", R_ACCRUAL_RULE = "ACCRUAL_RULE", R_CUSTOM_FIELD = "CUSTOM_FIELD", R_HR_PARTNER = "HR_PARTNER", R_EXIT_REASON = "EXIT_REASON", R_ASSET_TYPE = "ASSET_TYPE",
            R_CASE_CATEGORY = "HR_CASE_CATEGORY", R_TRAINING_VENDOR = "TRAINING_VENDOR", R_TRAINING_BUDGET = "TRAINING_BUDGET", R_CURRICULUM = "CURRICULUM", R_MENTOR_PROFILE = "MENTOR_PROFILE", R_AGENCY = "AGENCY",
            R_HC_BUDGET = "HC_BUDGET", R_FORM_DEF = "FORM_DEF", R_TRAVEL_POLICY = "TRAVEL_POLICY", R_RATE_TABLE = "RATE_TABLE", R_INCENTIVE_PLAN = "INCENTIVE_PLAN", R_BENEFIT_PLAN = "BENEFIT_PLAN", R_CONSENT_PURPOSE = "CONSENT_PURPOSE",
            R_PLAN_SCENARIO = "PLAN_SCENARIO", R_BGV_CHECK = "BGV_CHECK";
}
