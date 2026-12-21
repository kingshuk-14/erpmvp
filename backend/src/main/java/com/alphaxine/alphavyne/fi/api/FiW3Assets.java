package com.alphaxine.alphavyne.fi.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 3, Finance, fixed assets and leases (worktree w60): FI-105 depreciation areas, FI-106 depreciation methods, FI-110 assets under construction, FI-111 retirement, FI-113 impairment and netted
 * revaluation, FI-107 income-tax block engine, FI-117 leases (Ind AS 116). Every rule is configuration (reference kinds below); NO rate, life, method row, discount rate or account ships. Every posting is a
 * new event of migration fi V36, used only behind a switch that ships off; with all switches off the ledger is byte-identical to before.
 */
public final class FiW3Assets {
    private FiW3Assets() {}

    // ---- reference kinds (configuration, none shipped)
    public static final String DEP_AREA = "FI_DEP_AREA", DEP_METHOD = "FI_DEP_METHOD", DEP_RULE = "FI_DEP_RULE", ASSET_AREA = "FI_ASSET_AREA";
    public static final String TAX_BLOCK = "FI_TAX_BLOCK", TAX_BLOCK_YEAR = "FI_TAX_BLOCK_YEAR", LEASE_RATE = "FI_LEASE_RATE";
    // ---- documents
    public static final String AREA_RUN = "DEPAREARUN", AUC = "AUC", RETIRE = "ASSETRETIRE", IMPAIR = "ASSETIMPAIR", LEASE = "LEASE";

    // ---- switches (all default off, per company code)
    public static final String CFG_AREAS = "fi.asset.areas.enabled", CFG_AUC = "fi.asset.auc.enabled", CFG_AUC_CAPEX_SETTLEMENT = "fi.asset.auc.capex_settlement_enabled",
            CFG_RETIRE = "fi.asset.retirement.enabled", CFG_IMPAIR = "fi.asset.impairment.enabled", CFG_TAXBLOCK = "fi.asset.taxblock.enabled", CFG_LEASE = "fi.lease.enabled",
            CFG_LEASE_SHORT_MONTHS = "fi.lease.short_term_max_months", CFG_LEASE_LOW_VALUE = "fi.lease.low_value_max_minor", EV_LEASE_EXEMPT_PAYMENT = "LEASE_EXEMPT_PAYMENT";

    // ---- business events (migration fi V36)
    public static final String EV_AUC_CAPEX = "ASSET_AUC_CAPEX", EV_AUC_SETTLEMENT = "ASSET_AUC_SETTLEMENT", EV_SCRAP = "ASSET_SCRAP", EV_IMPAIRMENT = "ASSET_IMPAIRMENT",
            EV_IMPAIRMENT_REVERSAL = "ASSET_IMPAIRMENT_REVERSAL", EV_REVALUATION_NET = "ASSET_REVALUATION_NET", EV_LEASE_COMMENCEMENT = "LEASE_COMMENCEMENT", EV_LEASE_PAYMENT = "LEASE_PAYMENT",
            EV_LEASE_REMEASUREMENT = "LEASE_REMEASUREMENT";

    public static final String[] AREA_TYPES = {"BOOK", "TAX", "GROUP"};
    public static final String[] BASE_METHODS = {"STRAIGHT_LINE", "WDV", "UNITS", "MANUAL", "NONE"};

    // ---- permissions of document actions (enforced by the document engine) and of endpoints (enforced by the controller)
    public static final String P_AREA_RUN_POST = "fi.deparearun.post", P_AUC_OPEN = "fi.auc.open", P_AUC_POST = "fi.auc.post", P_AUC_SETTLE = "fi.auc.settle", P_AUC_CLOSE = "fi.auc.close",
            P_RETIRE_POST = "fi.assetretire.post", P_IMPAIR_POST = "fi.assetimpair.post", P_LEASE_COMMENCE = "fi.lease.commence", P_LEASE_PAY = "fi.lease.pay", P_LEASE_REMEASURE = "fi.lease.remeasure",
            P_LEASE_END = "fi.lease.end";
    public static final String P_AREA_LIFE = "fi.assetareas.life", P_AREA_REPORT = "fi.assetareas.report", P_TAXBLOCK_COMPUTE = "fi.taxblock.compute", P_TAXBLOCK_COMMIT = "fi.taxblock.commit",
            P_LEASE_REPORT = "fi.lease.report", P_AUC_REPORT = "fi.auc.report";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_AREA_LIFE, "Change the useful life of one depreciation area of an asset (prospective catch-up; no history is rewritten)"),
                new PermissionDef(P_AREA_REPORT, "View the values of the depreciation areas of the fixed assets (cost, accumulated depreciation, net book value per area)"),
                new PermissionDef(P_TAXBLOCK_COMPUTE, "Compute the income-tax block depreciation workings for a year from the configured block rules (nothing is posted)"),
                new PermissionDef(P_TAXBLOCK_COMMIT, "Save the closing written-down value of a tax block for a year so it becomes the next year's opening value"),
                new PermissionDef(P_LEASE_REPORT, "View lease schedules, the maturity analysis of lease liabilities and the right-of-use roll-forward"),
                new PermissionDef(P_AUC_REPORT, "View assets under construction with their open and settled line items"));
    }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of("fi", AREA_RUN, "Depreciation area run").prefix("DA").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT").optionalLines()
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("area", "Depreciation area", true, DEP_AREA)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true))
                        .field(new Field("postingDate", "Posting date", Type.DATE, true)).date("postingDate")
                        .line(new Field("asset", "Asset number (FA-...)", Type.TEXT, true)).line(new Field("units", "Units produced or used in the period (units-of-production method)", Type.NUMBER, false))
                        .line(new Field("amount", "Depreciation of the period, minor units (manual method)", Type.MONEY, false))
                        .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", P_AREA_RUN_POST))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + AREA_RUN.toLowerCase() + ".update")).build(),
                DocType.of("fi", AUC, "Asset under construction").prefix("AUC").statuses("DRAFT", "OPEN", "SETTLED", "CANCELLED").editable("DRAFT").optionalLines()
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("description", "Description", Type.TEXT, true)).field(new Field("openedOn", "Opened on", Type.DATE, true)).date("openedOn")
                        .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(Field.ref("targetClass", "Asset class of the finished asset", false, "ASSET_CLASS"))
                        .field(new Field("costCentre", "Cost centre", Type.TEXT, false)).field(new Field("capexOrder", "Capex internal order (reference only)", Type.TEXT, false))
                        .transition(new Transition("open", "Open", List.of("DRAFT"), "OPEN", P_AUC_OPEN))
                        .transition(new Transition("add_cost", "Book a cost line item", List.of("OPEN"), "OPEN", P_AUC_POST, false,
                                List.of(new Field("date", "Posting date", Type.DATE, true), new Field("amount", "Amount (minor units)", Type.MONEY, true), new Field("description", "Description", Type.TEXT, true),
                                        new Field("source", "Source document (invoice, journal, order)", Type.TEXT, false), Field.enumOf("itemType", "Kind of cost", false, "EXTERNAL", "INTERNAL", "OTHER"))))
                        .transition(new Transition("settle", "Settle line items to an asset", List.of("OPEN"), "OPEN", P_AUC_SETTLE, false,
                                List.of(new Field("items", "Line item numbers separated by commas, or ALL", Type.TEXT, true), new Field("target", "Existing asset number, or NEW for a new asset", Type.TEXT, true),
                                        new Field("assetClass", "Asset class of a NEW asset (blank = the class of the AuC)", Type.TEXT, false), new Field("description", "Description of a NEW asset", Type.TEXT, false),
                                        new Field("date", "Settlement date (capitalisation date of a NEW asset)", Type.DATE, true))))
                        .transition(new Transition("close", "Close", List.of("OPEN"), "SETTLED", P_AUC_CLOSE))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + AUC.toLowerCase() + ".update")).build(),
                DocType.of("fi", RETIRE, "Asset retirement").prefix("RET").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT").optionalLines()
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("asset", "Fixed asset", true, "ASSET")).field(new Field("retirementDate", "Retirement date", Type.DATE, true)).date("retirementDate")
                        .field(Field.enumOf("retirementType", "Retirement", true, "SALE", "SCRAP", "WITHOUT_REVENUE")).field(new Field("percentBp", "Share retired, basis points (10000 = the whole asset)", Type.NUMBER, true))
                        .field(new Field("proceeds", "Proceeds, minor units (sale price or scrap value; 0 for retirement without revenue)", Type.MONEY, false)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                        .field(new Field("reason", "Reason", Type.TEXT, false)).amount("proceeds")
                        .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", P_RETIRE_POST, true))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + RETIRE.toLowerCase() + ".update")).build(),
                DocType.of("fi", IMPAIR, "Asset impairment or revaluation").prefix("IMP").statuses("DRAFT", "POSTED", "CANCELLED").editable("DRAFT").optionalLines()
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("asset", "Fixed asset", true, "ASSET")).field(new Field("eventDate", "Date", Type.DATE, true)).date("eventDate")
                        .field(Field.enumOf("adjustment", "Adjustment", true, "IMPAIRMENT", "IMPAIRMENT_REVERSAL", "REVALUATION"))
                        .field(new Field("targetCarrying", "Target carrying amount, minor units (recoverable amount, or fair value for a revaluation)", Type.MONEY, true))
                        .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("reason", "Basis (valuation report, indicator)", Type.TEXT, false))
                        .transition(new Transition("post", "Post", List.of("DRAFT"), "POSTED", P_IMPAIR_POST, true))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + IMPAIR.toLowerCase() + ".update")).build(),
                DocType.of("fi", LEASE, "Lease (Ind AS 116)").prefix("LS").statuses("DRAFT", "ACTIVE", "ENDED", "CANCELLED").editable("DRAFT").optionalLines()
                        .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("description", "Description", Type.TEXT, true)).field(new Field("lessor", "Lessor", Type.TEXT, false))
                        .field(new Field("commencementDate", "Commencement date", Type.DATE, true)).date("commencementDate").field(new Field("termMonths", "Lease term (months)", Type.NUMBER, true))
                        .field(Field.enumOf("frequency", "Payment frequency", true, "MONTHLY", "QUARTERLY", "HALF_YEARLY", "ANNUAL")).field(Field.enumOf("timing", "Payments fall due", true, "ADVANCE", "ARREARS"))
                        .field(new Field("paymentAmount", "Payment of the first period (minor units)", Type.MONEY, true)).field(new Field("escalationBp", "Fixed escalation each year, basis points (0 = none)", Type.NUMBER, false))
                        .field(Field.ref("rateCode", "Discount rate (incremental borrowing rate) record (not needed for an exempt lease)", false, LEASE_RATE)).field(new Field("underlyingValue", "Value of the underlying asset when new, minor units (low-value exemption)", Type.MONEY, false)).field(Field.enumOf("exemption", "Exemption from recognition (blank = recognise): SHORT_TERM or LOW_VALUE, within the limits in fi.lease.short_term_max_months or fi.lease.low_value_max_minor", false, "SHORT_TERM", "LOW_VALUE")).field(new Field("initialDirectCosts", "Initial direct costs paid (minor units)", Type.MONEY, false))
                        .field(new Field("prepaidAmount", "Lease payments made at or before commencement beyond the schedule (minor units)", Type.MONEY, false)).field(new Field("incentives", "Lease incentives received (minor units)", Type.MONEY, false))
                        .field(Field.ref("rouClass", "Asset class of the right-of-use asset (not needed for an exempt lease)", false, "ASSET_CLASS")).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                        .transition(new Transition("commence", "Commence", List.of("DRAFT"), "ACTIVE", P_LEASE_COMMENCE, true))
                        .transition(new Transition("pay", "Post a lease payment", List.of("ACTIVE"), "ACTIVE", P_LEASE_PAY, false,
                                List.of(new Field("payment", "Payment number from the schedule", Type.NUMBER, true), new Field("postingDate", "Posting date", Type.DATE, true))))
                        .transition(new Transition("remeasure", "Remeasure", List.of("ACTIVE"), "ACTIVE", P_LEASE_REMEASURE, true,
                                List.of(new Field("effectiveDate", "Effective date", Type.DATE, true), new Field("newTermMonths", "New remaining term in months from the effective date (blank = unchanged)", Type.NUMBER, false),
                                        new Field("newPaymentAmount", "New payment per period from the effective date (minor units; blank = unchanged)", Type.MONEY, false),
                                        new Field("newRateCode", "New discount rate record (needed when the term changes; blank = keep the original rate)", Type.TEXT, false), new Field("reason", "Reason", Type.TEXT, true))))
                        .transition(new Transition("end", "End the lease", List.of("ACTIVE"), "ENDED", P_LEASE_END))
                        .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", "fi." + LEASE.toLowerCase() + ".update")).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("fi", DEP_AREA, "Depreciation area (FI-105): a valuation view of the assets (book, income-tax or group). A BOOK or GROUP area may name a non-leading ledger it posts to (FI_LEDGER); an income-tax area never posts (approval A-13). A derived area takes a percentage of another area. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("areaType", "Kind", true, AREA_TYPES), new Field("companyCode", "Company code (blank = every company)", Type.TEXT, false),
                                new Field("ledger", "Non-leading ledger it posts to (blank = values kept in the asset sub-ledger only)", Type.TEXT, false), new Field("derivedFrom", "Area it is derived from (blank = own rules)", Type.TEXT, false),
                                new Field("derivedPercentBp", "Share of the parent area's depreciation, basis points (derived areas)", Type.NUMBER, false)), "depareas"),
                new RefKind("fi", DEP_METHOD, "Depreciation method (FI-106): a named combination of a calculation (straight line, written-down value, units of production, manual, none) and the month the first depreciation falls in. Rates and lives are on the rules, not here. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("baseMethod", "Calculation", true, BASE_METHODS), Field.enumOf("startConvention", "First depreciation (blank = fi.asset.depreciation_start)", false, "ACQUISITION_MONTH", "NEXT_MONTH")), "depmethods"),
                new RefKind("fi", DEP_RULE, "Depreciation rule (FI-105, FI-106): for an area and an asset class, the method, useful life, rate and residual value, with effective dates. A rule is used only when signed off (name, membership number, date) or fi.asset.allow_unsigned_rates is true (approval A-13). None ship",
                        List.of(new Field("area", "Depreciation area", Type.TEXT, true), new Field("assetClass", "Asset class", Type.TEXT, true), new Field("method", "Method (FI_DEP_METHOD code)", Type.TEXT, true),
                                new Field("lifeMonths", "Useful life (months; straight line)", Type.NUMBER, false), new Field("rateBp", "Rate, basis points a year (written-down value)", Type.NUMBER, false),
                                new Field("residualBp", "Residual value, basis points of cost", Type.NUMBER, false), new Field("effectiveFrom", "Effective from", Type.DATE, false), new Field("effectiveTo", "Effective to (blank = open)", Type.DATE, false),
                                new Field("signOffName", "Signed off by (blank until signed)", Type.TEXT, false), new Field("signOffMembership", "Membership number (blank until signed)", Type.TEXT, false), new Field("signOffDate", "Signed off on (blank until signed)", Type.DATE, false)), "deprules"),
                new RefKind("fi", ASSET_AREA, "Value of one asset in one depreciation area (code ASSET|AREA): accumulated depreciation, months, units, and optional overrides of the base value, residual and life. Created by the system on the first area run; an override may be keyed here",
                        List.of(new Field("asset", "Asset number", Type.TEXT, true), new Field("area", "Depreciation area", Type.TEXT, true), new Field("companyCode", "Company code", Type.TEXT, true),
                                new Field("baseValue", "Area-specific acquisition value, minor units (blank = the asset's gross value)", Type.MONEY, false), new Field("residual", "Area-specific residual value, minor units (blank = from the rule)", Type.MONEY, false),
                                new Field("lifeMonths", "Area-specific useful life, months (blank = from the rule)", Type.NUMBER, false), new Field("unitsTotal", "Total units expected over the life (units-of-production method)", Type.NUMBER, false),
                                new Field("unitsDone", "Units used so far", Type.NUMBER, false), new Field("accum", "Accumulated depreciation, minor units", Type.MONEY, false), new Field("months", "Months depreciated", Type.NUMBER, false),
                                new Field("depreciatedTo", "Depreciated through (YYYY-MM)", Type.TEXT, false)), "assetareas"),
                new RefKind("fi", TAX_BLOCK, "Income-tax block of assets (FI-107): the asset classes in it, the block rate, the days below which an addition gets the reduced rate, that reduced share, and an additional depreciation share. Every number is yours; none ship. Used only when signed off or fi.asset.allow_unsigned_rates is true",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("companyCode", "Company code", Type.TEXT, true), new Field("assetClasses", "Asset classes in the block, separated by commas", Type.TEXT, true),
                                new Field("rateBp", "Block rate, basis points a year", Type.NUMBER, true), new Field("shortUseDays", "Additions used for fewer days than this get the reduced rate (0 = no rule)", Type.NUMBER, false),
                                new Field("shortUseFactorBp", "Reduced share of the rate for such additions, basis points (5000 = half)", Type.NUMBER, false), new Field("additionalDepBp", "Additional depreciation on additions of the year, basis points of their cost (0 = none)", Type.NUMBER, false),
                                new Field("additionalShortFactorBp", "Share of the additional depreciation for additions used fewer days than the limit, basis points", Type.NUMBER, false),
                                new Field("effectiveFrom", "Effective from", Type.DATE, false), new Field("effectiveTo", "Effective to (blank = open)", Type.DATE, false),
                                new Field("signOffName", "Signed off by (blank until signed)", Type.TEXT, false), new Field("signOffMembership", "Membership number (blank until signed)", Type.TEXT, false), new Field("signOffDate", "Signed off on (blank until signed)", Type.DATE, false)), "taxblocks"),
                new RefKind("fi", TAX_BLOCK_YEAR, "Tax block workings saved for a year (code BLOCK|YEAR): opening, additions, sales, depreciation and closing written-down value. Written by the system on commit; an opening value for the first year may be keyed here",
                        List.of(new Field("block", "Block code", Type.TEXT, true), new Field("companyCode", "Company code", Type.TEXT, true), new Field("year", "Tax year (the year the fiscal year starts in)", Type.NUMBER, true),
                                new Field("opening", "Opening written-down value (minor units)", Type.MONEY, true), new Field("closing", "Closing written-down value (minor units)", Type.MONEY, false), new Field("depreciation", "Depreciation (minor units)", Type.MONEY, false),
                                new Field("capitalGain", "Short-term capital gain when the block is negative (minor units)", Type.MONEY, false)), "taxblockyears"),
                new RefKind("fi", LEASE_RATE, "Lease discount rate (FI-117): the incremental borrowing rate the company applies to leases starting on or after the date, annual nominal rate in basis points. The rate is an accounting estimate the finance lead signs; none ship",
                        List.of(new Field("name", "Name (term band, currency)", Type.TEXT, true), new Field("annualRateBp", "Annual rate, basis points", Type.NUMBER, true), new Field("effectiveFrom", "Applies to leases commencing from", Type.DATE, false),
                                new Field("effectiveTo", "Applies to leases commencing until (blank = open)", Type.DATE, false), new Field("basis", "Basis of the rate (for the file)", Type.TEXT, false)), "leaserates"));
    }
}
