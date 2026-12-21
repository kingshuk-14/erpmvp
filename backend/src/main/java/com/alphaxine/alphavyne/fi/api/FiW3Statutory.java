package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3 Finance, statutory workings: TCS (FI-127), GST on advances (FI-126), interest and late fee on delayed payments (FI-167), foreign remittance workings (FI-070), advance and deferred income tax workings (FI-129).
 * Every rate, threshold, section, convention and date is a row of FI_STAT_RULE entered by the finance owner and signed off by the chartered accountant or tax adviser; NONE ships and no number is in code. A row that is not
 * signed off is refused unless fi.statutory.allow_unsigned_rules is true. A working is computed on request and may be saved as a STATWORK record (insert-only, hashed); nothing is posted and nothing is filed.
 */
public final class FiW3Statutory {
    private FiW3Statutory() {}

    public static final String RULE = "FI_STAT_RULE", WORK = "STATWORK";
    public static final String CFG_ENABLED = "fi.statutory.enabled", CFG_ALLOW_UNSIGNED = "fi.statutory.allow_unsigned_rules";
    public static final String P_COMPUTE = "fi.statutory.compute", P_COMMIT = "fi.statutory.commit", P_READ = "fi.statutory.read";
    public static final List<String> ENGINES = List.of("TCS", "GST_ADVANCE", "LATE_INTEREST", "REMITTANCE", "ADVANCE_TAX", "DEFERRED_TAX");

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_COMPUTE, "Compute a statutory working (TCS, GST on advance, interest and late fee, foreign remittance, advance and deferred tax) from the signed-off rule rows; nothing is saved or posted"),
                new PermissionDef(P_COMMIT, "Save a computed statutory working as an immutable record"),
                new PermissionDef(P_READ, "View saved statutory workings"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("fi", RULE, "Statutory working rule (FI-127, 126, 167, 070, 129): the engine (TCS, GST_ADVANCE, LATE_INTEREST, REMITTANCE, ADVANCE_TAX, DEFERRED_TAX), the section or provision, the rate in basis points, thresholds, conventions "
                + "and dates. Every number is the finance owner's, signed off by the CA or tax adviser (name, membership number, date). None ship. Without sign-off the row is refused unless fi.statutory.allow_unsigned_rules is true",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("engine", "TCS, GST_ADVANCE, LATE_INTEREST, REMITTANCE, ADVANCE_TAX or DEFERRED_TAX", Type.TEXT, true), new Field("section", "Section or provision (text, for the working)", Type.TEXT, false),
                        new Field("companyCode", "Company code (blank = all)", Type.TEXT, false), new Field("rateBp", "Rate in basis points (100 = 1 percent; whole-period or per annum as the engine says)", Type.NUMBER, false),
                        new Field("rateAltBp", "Alternative rate in basis points (for example when the party has no tax number)", Type.NUMBER, false), new Field("thresholdMinor", "Threshold in minor units (cumulative for TCS, per remittance for REMITTANCE)", Type.MONEY, false),
                        new Field("excludesTds", "TCS: no TCS when TDS was deducted on the same document (true/false)", Type.BOOL, false), new Field("taxInclusive", "GST_ADVANCE: the advance includes the tax (true/false)", Type.BOOL, false),
                        new Field("grossUp", "REMITTANCE: the payer bears the tax, so the base is grossed up (true/false)", Type.BOOL, false), new Field("roundTo", "Round the tax to a multiple of this many minor units (1 = no rounding)", Type.NUMBER, false),
                        new Field("period", "LATE_INTEREST: MONTH (rate per month) or YEAR_DAILY (rate per year, by days)", Type.TEXT, false), new Field("monthConvention", "LATE_INTEREST, MONTH: PART_IS_FULL or COMPLETE_ONLY", Type.TEXT, false),
                        new Field("dayBasis", "LATE_INTEREST, YEAR_DAILY: days in the year used as divisor", Type.NUMBER, false), new Field("graceDays", "LATE_INTEREST: days after the due date with no interest or fee", Type.NUMBER, false),
                        new Field("feePerDayMinor", "LATE_INTEREST: late fee for each day late, minor units (0 = none)", Type.MONEY, false), new Field("feeCapMinor", "LATE_INTEREST: highest late fee, minor units (0 = no cap)", Type.MONEY, false),
                        new Field("installments", "ADVANCE_TAX: MM-DD:cumulativeBasisPoints pairs separated by commas, for example 06-15:1500", Type.TEXT, false),
                        new Field("effectiveFrom", "In force from", Type.DATE, false), new Field("effectiveTo", "In force to", Type.DATE, false), new Field("signOffName", "Signed off by (name)", Type.TEXT, false),
                        new Field("signOffMembership", "Membership number", Type.TEXT, false), new Field("signOffDate", "Sign-off date", Type.DATE, false)), "statutoryrules"));
    }
}
