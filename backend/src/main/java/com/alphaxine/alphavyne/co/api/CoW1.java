package com.alphaxine.alphavyne.co.api;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave 1 (gap register waves A1 and B1, remainder) Controlling: CO-005 period lock follows the Finance period, CO-022 close checklist item, CO-047 / CO-024 / CO-025 budget against actual and commitment,
 * CO-064 / CO-079 plan export and printable variance report, CO-080 scheduled period-end runs, CO-075 cost-rate change approval. Every switch defaults to off.
 */
public final class CoW1 {
    private CoW1() {}

    public static final String CFG_FOLLOW_FI = "co.period.follow_fi", CFG_AVAIL_WARN_BP = "co.availability.warn_bp", CFG_AVAIL_ERROR_BP = "co.availability.error_bp", CFG_AVAIL_COMMITMENTS = "co.availability.include_commitments";
    public static final String CLOSE_CHECK = "CO_RUNS_COMPLETE", SCHEDULED_RUN = "CO_SCHEDULED_RUN", PA_TARGET = "CO_PA_TARGET", CFG_JOB_PERIOD_RUNS = "co.jobs.period_runs_enabled", CFG_COSTRATE_CONTROL = "co.costrate.change_control";

    public static final String P_AVAILABILITY_READ = "co.availability.read", P_VARIANCE_PRINT = "co.variance.print", P_ESTIMATE_PRINT = "co.costestimate.print", P_MULTIYEAR_READ = "co.multiyear.read", P_PA_TARGET_READ = "co.patarget.read", P_COSTRUN_RELEASE = "co.costrun.release", P_RECON_EXPORT = "co.reconciliation.export";
    public static final String P_IMPORT_ORDER = "co.intorder.import", P_IMPORT_ACTUAL = "co.coactual.import";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_IMPORT_ORDER, "Import internal orders (data migration)"), new PermissionDef(P_IMPORT_ACTUAL, "Import opening cost-centre actuals (data migration)"),
                new PermissionDef(P_AVAILABILITY_READ, "View plan, actual, open commitments and what is still available per cost centre and per internal order"),
                new PermissionDef(P_VARIANCE_PRINT, "Print the plan against actual variance report of a year as PDF"),
                new PermissionDef(P_MULTIYEAR_READ, "View the plans of several years side by side per cost centre with the actual of each year"), new PermissionDef(P_ESTIMATE_PRINT, "Print a calculated cost estimate as PDF"), new PermissionDef(P_RECON_EXPORT, "Download the FI-CO reconciliation as a CSV file"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("co", PA_TARGET, "Revenue and margin target (CO-053): for a year, a customer, product, channel or project, the planned revenue and the target contribution margin in basis points of revenue. Compared with the profitability actuals on the target report; none ship",
                        List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("year", "Year (YYYY)", Type.NUMBER, true), Field.enumOf("by", "Target set for", true, "customer", "product", "channel", "project"), new Field("key", "Customer, product, channel or project code", Type.TEXT, true),
                                new Field("revenue", "Planned revenue (minor units)", Type.MONEY, true), new Field("marginBp", "Target contribution margin, basis points of revenue (0 to 10000)", Type.NUMBER, true), new Field("currency", "Currency", Type.CURRENCY, true)), "patarget"),
                new RefKind("co", SCHEDULED_RUN, "Period-end runs the monthly job starts (CO-080): an allocation sequence (its cycles in order) or a costing run of a plant, for the previous month, from the given day. Costing runs are created and executed with release NO: releasing the estimates stays a person's decision. Used only when co.jobs.period_runs_enabled is on and the job co-period-runs is named in alphavyne.jobs.names; none ship",
                List.of(new Field("companyCode", "Company code", Type.TEXT, true), Field.enumOf("runKind", "What to run", true, "SEQUENCE", "COSTING"), new Field("target", "Allocation sequence code, or plant for a costing run", Type.TEXT, true),
                        new Field("dayOfMonth", "Run on or after this day of the month (1 to 28)", Type.NUMBER, true)), "scheduledrun"));
    }
}
