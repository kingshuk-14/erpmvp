package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider.RefSeed;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;
import java.util.Map;

/**
 * Wave A1 additions of the Project System (gap rows PS-001, 003, 004, 008, 012, 013, 014, 015, 019, 035, 042, 045, 046, 052, 053): project profiles and types, WBS element attributes and status,
 * project team membership, plans, budget documents, availability control profiles, commitments, report variants, close checks and reconciliation runs. Every behaviour change sits behind a
 * configuration key that defaults to off (see {@code PsA1Config}), so an installation that changes nothing behaves as before.
 */
public final class PsA1Types {
    private PsA1Types() {}

    public static final String MODULE = "ps";
    public static final String MEMBER = "PSMEMBER", PLAN = "PSPLAN", BUDGET = "PSBUDGET", RECON = "PSRECON";
    public static final String PROFILE = "PS_PROFILE", PROJECT_TYPE = "PS_PROJECT_TYPE", AVC_PROFILE = "PS_AVC_PROFILE", WBS_USER_STATUS = "WBS_USER_STATUS", COST_ELEMENT = "PS_COST_ELEMENT", MILESTONE_TYPE = "PS_MILESTONE_TYPE", VARIANT = "PS_VARIANT";
    public static final String[] ELEMENT_STATUSES = {"CRTD", "REL", "TECO", "CLSD", "LKD"};
    public static final String[] MEMBER_ROLES = {"MANAGER", "MEMBER", "VIEWER"};
    public static final String[] BUDGET_KINDS = {"ORIGINAL", "SUPPLEMENT", "RETURN", "TRANSFER", "RELEASE"};
    public static final String[] MILESTONE_USAGES = {"BILLING", "PROGRESS", "CUSTOMER_APPROVAL", "INTERNAL"};
    public static final String[] COST_CATEGORIES = {"MATERIAL", "LABOUR", "SUBCONTRACT", "TRAVEL", "OTHER"};

    public static final String P_WBS_STATUS = "ps.wbs.status", P_ACCESS_ALL = "ps.project.access_all", P_ARCHIVE = "ps.project.archive", P_CLOSE_OVERRIDE = "ps.project.close_override",
            P_BUDGET_APPLY = "ps.psbudget.apply", P_PLAN_ACTIVATE = "ps.psplan.activate", P_REPORT_READ = "ps.report.read", P_MARGIN_READ = "ps.margin.read", P_MILESTONE_TREND = "ps.milestone.trend",
            P_MEMBER_END = "ps.psmember.end", P_RECON_RUN = "ps.psrecon.run", P_RECON_SIGNOFF = "ps.psrecon.signoff", P_CLOSE_CHECK = "ps.project.close_check", P_COMMIT_READ = "ps.commitment.read",
            P_IMPORT_PROJECT = "ps.project.import", P_IMPORT_BUDGET = "ps.budget.import", P_IMPORT_BILLING = "ps.billplan.import";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_WBS_STATUS, "Release, technically complete, close, lock or unlock a WBS element or branch"),
                new PermissionDef(P_ACCESS_ALL, "See every project even when project-level access control is on (otherwise only projects the person manages or is a team member of)"),
                new PermissionDef(P_ARCHIVE, "Archive a closed project (read only afterwards)"),
                new PermissionDef(P_CLOSE_OVERRIDE, "Close a project although close checks report open items (a reason is recorded)"),
                new PermissionDef(P_CLOSE_CHECK, "Run the project close checks"),
                new PermissionDef(P_REPORT_READ, "View project line items, hierarchy report and the plan, actual and commitment report by cost element"),
                new PermissionDef(P_MARGIN_READ, "View project margin by project characteristics"),
                new PermissionDef(P_MILESTONE_TREND, "View milestone trend analysis and record milestone forecast dates"),
                new PermissionDef(P_COMMIT_READ, "View open purchasing commitments of a project"),
                new PermissionDef(P_IMPORT_PROJECT, "Import projects with WBS elements (data migration)"),
                new PermissionDef(P_IMPORT_BUDGET, "Import project budgets (data migration)"),
                new PermissionDef(P_IMPORT_BILLING, "Import project billing plans (data migration)"));
    }

    private static Field money(String n, String l, boolean req) { return new Field(n, l, Type.MONEY, req); }

    /** The header and line fields A1 adds to the project document (PS-001, PS-003, PS-004). */
    public static List<Field> projectFields() {
        return List.of(Field.ref("profile", "Project profile (defaults for type, profit centre and availability control; blank = none)", false, PROFILE),
                Field.ref("projectType", "Project type (blank = from the profile)", false, PROJECT_TYPE),
                new Field("profitCentre", "Profit centre of the project (blank = from the profile)", Type.TEXT, false),
                new Field("responsible", "Responsible person (applicant)", Type.TEXT, false),
                Field.ref("avcProfile", "Availability control profile (blank = from the profile)", false, AVC_PROFILE));
    }

    public static List<Field> projectLineFields() {
        return List.of(new Field("responsible", "Person responsible for the element", Type.TEXT, false),
                new Field("acctAssign", "Account assignment element: cost may be booked (blank = leaf elements)", Type.BOOL, false),
                new Field("billingElement", "Billing element: milestones may be linked to it", Type.BOOL, false),
                new Field("planningElement", "Planning element: plans may be entered on it", Type.BOOL, false),
                new Field("category", "Element category or classification (free text, for reports)", Type.TEXT, false),
                Field.enumOf("status", "Element status (set by the system: CRTD created, REL released, TECO technically complete, CLSD closed, LKD locked)", false, ELEMENT_STATUSES),
                Field.ref("userStatus", "User status (configuration)", false, WBS_USER_STATUS),
                new Field("userText1", "User field 1", Type.TEXT, false), new Field("userText2", "User field 2", Type.TEXT, false), new Field("userText3", "User field 3", Type.TEXT, false));
    }

    public static List<DocType> docTypes() {
        DocType member = DocType.of(MODULE, MEMBER, "Project team member").prefix("TM").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE").company(null).date("fromDate").currency(null)
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("user", "User name (sign-in name)", Type.TEXT, true)).field(Field.enumOf("role", "Role in the project", true, MEMBER_ROLES))
                .field(new Field("fromDate", "Member from", Type.DATE, false)).field(new Field("toDate", "Member until (blank = open)", Type.DATE, false)).field(new Field("wbs", "Limit to this WBS element and below (blank = whole project)", Type.TEXT, false))
                .transition(new Transition("end", "End the membership", List.of("ACTIVE"), "ENDED", P_MEMBER_END)).build();
        DocType plan = DocType.of(MODULE, PLAN, "Project plan (costs and revenue)").prefix("PL").statuses("DRAFT", "ACTIVE", "SUPERSEDED").initial("DRAFT").editable("DRAFT").company(null).date(null).currency(null).amount("sum:amount")
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(Field.enumOf("purpose", "Purpose (ESTIMATE: proposal-stage cost estimate; PLAN: the plan the project is controlled against)", true, "ESTIMATE", "PLAN")).field(new Field("title", "Title", Type.TEXT, false))
                .line(new Field("wbs", "WBS element (a planning element; blank for an estimate line)", Type.TEXT, false)).line(Field.enumOf("kind", "Plan kind", true, "COST", "REVENUE")).line(new Field("costElement", "Cost element (cost lines)", Type.TEXT, false))
                .line(new Field("period", "Period (YYYY-MM)", Type.TEXT, true)).line(new Field("qty", "Quantity (unit costing)", Type.QTY, false)).line(money("unitCost", "Unit cost (unit costing)", false)).line(money("amount", "Amount (blank = quantity times unit cost)", false))
                .line(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("activate", "Activate (the previous active plan of the same purpose is superseded)", List.of("DRAFT"), "ACTIVE", P_PLAN_ACTIVATE)).build();
        DocType budget = DocType.of(MODULE, BUDGET, "Budget document").prefix("BD").statuses("DRAFT", "APPLIED", "REJECTED").initial("DRAFT").editable("DRAFT").company(null).date("docDate").currency(null).amount("sum:amount")
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(Field.enumOf("budgetKind", "Kind: ORIGINAL first budget, SUPPLEMENT adds, RETURN gives back, TRANSFER moves between elements, RELEASE releases budget for spending", true, BUDGET_KINDS))
                .field(new Field("docDate", "Document date", Type.DATE, true)).field(new Field("fiscalYear", "Fiscal year the budget is for (information)", Type.NUMBER, false)).field(new Field("reason", "Reason", Type.TEXT, true))
                .line(new Field("wbs", "WBS element (a leaf); for a transfer the element the budget moves FROM", Type.TEXT, true)).line(new Field("toWbs", "Transfer: the element the budget moves TO", Type.TEXT, false)).line(money("amount", "Amount", true))
                .transition(new Transition("apply", "Apply to the project budget", List.of("DRAFT"), "APPLIED", P_BUDGET_APPLY, true))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_BUDGET_APPLY, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType recon = DocType.of(MODULE, RECON, "Project reconciliation run").prefix("RR").statuses("OPEN", "SIGNED_OFF").initial("OPEN").editable().company(null).date("runDate").currency(null)
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("runDate", "Run date", Type.DATE, true)).field(new Field("note", "Explanation of the differences", Type.TEXTAREA, false))
                .transition(new Transition("explain", "Record the explanation", List.of("OPEN"), "OPEN", P_RECON_RUN, false, List.of(new Field("note", "Explanation", Type.TEXTAREA, true))))
                .transition(new Transition("signoff", "Sign off", List.of("OPEN"), "SIGNED_OFF", P_RECON_SIGNOFF)).build();
        return List.of(member, plan, budget, recon);
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, PROFILE, "Project profiles (defaults a project takes over: type, profit centre, availability control; whether elements need a responsible person)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.ref("projectType", "Default project type", false, PROJECT_TYPE), new Field("profitCentre", "Default profit centre", Type.TEXT, false), Field.ref("avcProfile", "Default availability control profile", false, AVC_PROFILE),
                                new Field("requireElementResponsible", "Every leaf element needs a responsible person", Type.BOOL, false), new Field("billingElementDefault", "Leaf elements are billing elements unless stated otherwise", Type.BOOL, false)), "psprofile"),
                new RefKind(MODULE, PROJECT_TYPE, "Project types (classification for reports and margin analysis)", List.of(new Field("name", "Name", Type.TEXT, true), new Field("description", "Description", Type.TEXT, false)), "psprojecttype"),
                new RefKind(MODULE, AVC_PROFILE, "Availability control profiles (warning and error thresholds against the budget; whether commitments count)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("warnAtBp", "Warning when budget usage reaches (basis points, 8500 = 85 %; 0 = no warning)", Type.NUMBER, true), new Field("errorAtBp", "Block the booking when budget usage exceeds (basis points, 10000 = 100 %)", Type.NUMBER, true),
                                new Field("includeCommitments", "Open purchase order commitments count as used budget", Type.BOOL, false), new Field("useReleasedBudget", "Spending is limited to the released budget where a release exists", Type.BOOL, false)), "avcprofile"),
                new RefKind(MODULE, WBS_USER_STATUS, "WBS user statuses (extra statuses with their own rules for cost and billing)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("allowsCost", "Cost may be booked while the element has this status", Type.BOOL, false), new Field("allowsBilling", "Milestones of the element may be invoiced while it has this status", Type.BOOL, false)), "wbsuserstatus"),
                new RefKind(MODULE, COST_ELEMENT, "Project cost elements (category for plan, actual and commitment reports; strict checking is switched on by configuration)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("category", "Category", true, COST_CATEGORIES)), "pscostelement"),
                new RefKind(MODULE, MILESTONE_TYPE, "Milestone types (usage of a milestone and what happens when it is achieved)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("usage", "Usage", true, MILESTONE_USAGES), new Field("publishEvent", "Publish a milestone-achieved event (workflow and integrations can react to it)", Type.BOOL, false)), "psmilestonetype"),
                new RefKind(MODULE, VARIANT, "Report variants for project line items and the hierarchy report (columns, filters, grouping); leave the owner blank to share the variant",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("report", "Report", true, "LINE_ITEMS", "HIERARCHY"), new Field("columns", "Columns, comma separated (line items: type,project,wbs,date,costElement,amount,reference; hierarchy: budget,plan,actual,commitment,available,usedPct,progress)", Type.TEXT, false),
                                new Field("groupBy", "Group by (line items: costElement, wbs, project, period, type)", Type.TEXT, false), new Field("status", "Filter: element or booking status (blank = all)", Type.TEXT, false), new Field("owner", "Owner (user name; blank = shared)", Type.TEXT, false)), "psvariant"));
    }

    public static List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(PROJECT_TYPE, "CUSTOMER", Map.of("name", "Customer project (demo)")), new RefSeed(PROJECT_TYPE, "INTERNAL", Map.of("name", "Internal project (demo)")),
                new RefSeed(AVC_PROFILE, "AVC-STD", Map.of("name", "Standard availability control (demo)", "warnAtBp", 8500L, "errorAtBp", 10000L, "includeCommitments", true, "useReleasedBudget", false)),
                new RefSeed(PROFILE, "STD", Map.of("name", "Standard project profile (demo)", "requireElementResponsible", false, "billingElementDefault", false)),
                new RefSeed(WBS_USER_STATUS, "ONHOLD", Map.of("name", "On hold (demo)", "allowsCost", false, "allowsBilling", false)),
                new RefSeed(COST_ELEMENT, "SUBCONTRACT", Map.of("name", "Subcontract (demo)", "category", "SUBCONTRACT")),
                new RefSeed(MILESTONE_TYPE, "BILLING", Map.of("name", "Billing milestone (demo)", "usage", "BILLING", "publishEvent", true)));
    }
}
