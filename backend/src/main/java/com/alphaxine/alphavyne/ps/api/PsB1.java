package com.alphaxine.alphavyne.ps.api;

/** Wave B1 names of the Project System (gap rows PS-005, 017, 025, 036, 041, 057, 058, 059; CO-015 receiver side, CO-019, CO-049). Every behaviour change is behind a configuration key that defaults to off. */
public final class PsB1 {
    private PsB1() {}

    public static final String FORECAST = "PSFORECAST", PARTNER = "PSPARTNER", ALLOC = "PSACTALLOC", PERIODRUN = "PSPERIODRUN";
    public static final String PARTNER_ROLE = "PS_PARTNER_ROLE", OVERHEAD_RATE = "PS_OVERHEAD_RATE";
    public static final String[] PROGRESS_METHODS = {"MANUAL", "ZERO_HUNDRED", "ZERO_FIFTY_HUNDRED", "MILESTONE", "EFFORT"};

    public static final String CFG_PROGRESS_METHODS = "ps.progress.methods_enabled", CFG_ALLOC = "ps.alloc.enabled", CFG_ALLOC_OVERHEAD = "ps.alloc.overhead_enabled", CFG_BILLPLAN_APPROVAL = "ps.billplan.approval_enabled",
            CFG_JOBS_LABOUR = "ps.jobs.labour_booking_enabled", CFG_FORECAST_MAX_AGE = "ps.forecast.max_age_days", CFG_DATES_STRICT = "ps.dates.strict_actuals", CFG_CLOSING_REQUIRE = "ps.closing.require_sequence";

    public static final String P_FORECAST_READ = "ps.forecast.read", P_PROGRESS_READ = "ps.progressmeasure.read", P_PROGRESS_RECORD = "ps.progressmeasure.record", P_DATES_READ = "ps.dates.read",
            P_CLOSING_READ = "ps.closing.read", P_DUE_READ = "ps.duelist.read", P_ALLOC_EXEC = "ps.psactalloc.execute", P_PERIODRUN_EXEC = "ps.psperiodrun.execute",
            P_IMPORT_FORECAST = "ps.forecast.import";
}
