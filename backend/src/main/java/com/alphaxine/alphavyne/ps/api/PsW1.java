package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 1 Project System (the A1 and B1 remainder): PS-013 budget by fiscal year, PS-056 export of the project structure to Microsoft Project, PS-053 the WIP report obeys project access. Every switch
 * defaults to off; with all of them off a project, its reports and its postings are exactly as before. No statutory value ships (the fiscal year start month is configuration).
 */
public final class PsW1 {
    private PsW1() {}

    /** PS-013: the part of a leaf element's budget that belongs to one fiscal year (project, element, fiscal year, amount). */
    public static final String BUDGET_YEAR = "PS_BUDGET_YEAR";

    public static final String CFG_BUDGET_YEARS = "ps.budget.year_split_enabled", CFG_FY_START_MONTH = "ps.budget.fy_start_month";

    /** PS-061: the customer contract (statement of work) of a project: customer, validity, value, billing plan and service level. */
    public static final String CONTRACT = "PSCONTRACT";
    public static final String CFG_CONTRACT_RATE_CARD = "ps.contract.require_rate_card";
    public static final String P_CONTRACT_ACTIVATE = "ps.pscontract.activate", P_CONTRACT_CLOSE = "ps.pscontract.close", P_BACKLOG_READ = "ps.backlog.read", P_RESOURCE_FIND = "ps.resourcefinder.read";

    public static final String P_BUDGET_YEAR_READ = "ps.budgetyear.read", P_PROJECT_EXPORT = "ps.projectexport.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_BUDGET_YEAR_READ, "View the budget of a project by fiscal year against the actual cost of each year"),
                new PermissionDef(P_CONTRACT_ACTIVATE, "Activate a customer contract of a project (checks the customer, the dates and the billing plan)"), new PermissionDef(P_CONTRACT_CLOSE, "Close a customer contract of a project"),
                new PermissionDef(P_BACKLOG_READ, "View the contract backlog of projects: contract value, billed to date and what is left to bill"),
                new PermissionDef(P_RESOURCE_FIND, "Find project resources by skill and see the employee behind each"),
                new PermissionDef(P_PROJECT_EXPORT, "Download the structure and dates of a project as a Microsoft Project file"));
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("ps", BUDGET_YEAR, "Budget by fiscal year (PS-013): the part of a leaf WBS element's budget that is released in one fiscal year; used only when ps.budget.year_split_enabled is on (none ship). The fiscal year is the calendar year in which it starts",
                List.of(new Field("project", "Project number", Type.TEXT, true), new Field("wbs", "Leaf WBS element", Type.TEXT, true), new Field("fiscalYear", "Fiscal year (the year it starts in, for example 2026 for 2026-27 when the year starts in April)", Type.NUMBER, true),
                        new Field("amount", "Budget of the year (minor units of the project currency)", Type.MONEY, true), new Field("note", "Note", Type.TEXT, false)), "budgetyear"));
    }

    public static List<DocType> docTypes() {
        return List.of(DocType.of("ps", CONTRACT, "Customer contract (statement of work) of a project").prefix("SOW").statuses("DRAFT", "ACTIVE", "CLOSED").initial("DRAFT").editable("DRAFT").company("companyCode").date("validFrom").currency("currency")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("customer", "Customer", Type.PARTNER, true))
                .field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to (blank = open)", Type.DATE, false)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("contractValue", "Contract value (net of tax, minor units)", Type.MONEY, true)).field(Field.doc("billingPlan", "Billing plan that bills this contract (optional)", false, PsDocTypes.BILLPLAN))
                .field(new Field("serviceLevel", "Service level agreed (text)", Type.TEXT, false)).field(Field.ref("sla", "Service level agreement (configuration; PS-061)", false, PsW2.SLA)).field(new Field("reference", "Customer purchase order or contract reference", Type.TEXT, false))
                .transition(new Transition("activate", "Activate the contract", List.of("DRAFT"), "ACTIVE", P_CONTRACT_ACTIVATE)).transition(new Transition("close", "Close the contract", List.of("ACTIVE"), "CLOSED", P_CONTRACT_CLOSE)).build());
    }
}
