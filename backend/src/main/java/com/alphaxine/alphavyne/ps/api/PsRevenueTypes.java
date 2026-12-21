package com.alphaxine.alphavyne.ps.api;

import static com.alphaxine.alphavyne.ps.api.PsDocTypes.MODULE;
import static com.alphaxine.alphavyne.ps.api.PsRevenue.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Documents and reference data of wave A2 billing and revenue recognition (A-1301). */
final class PsRevenueTypes {
    private PsRevenueTypes() {}

    static List<DocType> docTypes() {
        DocType plan = DocType.of(MODULE, SVCPLAN, "Service billing plan").prefix("SP").statuses("DRAFT", "ACTIVE", "CLOSED", "CANCELLED").editable("DRAFT").company("companyCode").date("validFrom").currency("currency").optionalLines()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(Field.enumOf("mode", "MILESTONE = invoice achieved milestones, PERIODIC = invoice on dates, TM = time and material from approved hours at the rate card", true, PLAN_MODES))
                .field(new Field("currency", "Currency (the project currency)", Type.CURRENCY, false)).field(new Field("validFrom", "Valid from", Type.DATE, true)).field(new Field("validTo", "Valid to (blank = open)", Type.DATE, false))
                .field(new Field("revenueContract", "Revenue contract (performance obligation) the billing belongs to", Type.TEXT, false)).field(new Field("capNet", "Time and material: not-to-exceed net amount in minor units (blank = none)", Type.MONEY, false))
                .field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("name", "Milestone or period", Type.TEXT, true)).line(new Field("dueDate", "Planned date (a periodic line is billed from this date)", Type.DATE, false)).line(new Field("amount", "Net amount in minor units", Type.MONEY, true)).line(new Field("wbs", "WBS element", Type.TEXT, false))
                .transition(new Transition("activate", "Activate the plan", List.of("DRAFT"), "ACTIVE", P_PLAN_ACTIVATE))
                .transition(new Transition("achieve", "Mark a milestone achieved", List.of("ACTIVE"), "ACTIVE", P_PLAN_ACHIEVE, false, List.of(new Field("line", "Line number", Type.NUMBER, true), new Field("on", "Achieved on", Type.DATE, true), new Field("evidence", "Evidence (certificate, sign-off reference)", Type.TEXT, true))))
                .transition(new Transition("close", "Close (no further billing)", List.of("ACTIVE"), "CLOSED", P_PLAN_CLOSE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE"), "CANCELLED", P_PLAN_ACTIVATE)).build();
        DocType run = DocType.of(MODULE, BILLRUN, "Billing run").prefix("BR").statuses("DRAFT", "EXECUTED", "CANCELLED").editable("DRAFT").company("companyCode").date("runDate").currency(null).optionalLines()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("runDate", "Invoice date of the drafts", Type.DATE, true)).field(new Field("periodFrom", "Bill work from", Type.DATE, true)).field(new Field("periodTo", "Bill work to", Type.DATE, true))
                .field(new Field("project", "Only this project (blank = every active plan)", Type.TEXT, false)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("execute", "Run: create draft invoices", List.of("DRAFT"), "EXECUTED", P_RUN_EXECUTE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_RUN_EXECUTE)).build();
        DocType rc = DocType.of(MODULE, REVCONTRACT, "Revenue contract (performance obligation)").prefix("RC").statuses("DRAFT", "ACTIVE", "COMPLETED", "CANCELLED").editable("DRAFT").company("companyCode").date("startDate").currency("currency").optionalLines().partner("customer", "CUSTOMER")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("name", "Name", Type.TEXT, true)).field(new Field("customer", "Customer", Type.PARTNER, true)).field(Field.doc("project", "Project (cost and hours are measured on it; blank for a ratable or point-in-time contract)", false, PsDocTypes.PROJECT))
                .field(Field.enumOf("method", "Recognition method (as signed by the chartered accountant, A-1301)", true, METHODS)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("transactionPrice", "Transaction price allocated to this obligation, net of tax, minor units", Type.MONEY, true))
                .field(new Field("startDate", "Start of performance", Type.DATE, true)).field(new Field("endDate", "End of performance (ratable: required)", Type.DATE, false))
                .field(new Field("estTotalCost", "Estimated total cost to complete the obligation, minor units (cost to cost: required)", Type.MONEY, false)).field(new Field("estTotalHours", "Estimated total hours (input method on hours: required)", Type.NUMBER, false))
                .field(new Field("profitCentre", "Profit centre of the revenue (ledger dimension)", Type.TEXT, false)).field(new Field("wbs", "WBS element of the revenue (ledger dimension)", Type.TEXT, false))
                .line(new Field("name", "Milestone", Type.TEXT, true)).line(new Field("weightBp", "Share of the price in basis points (the milestones total 10000)", Type.NUMBER, true))
                .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_RC_ACTIVATE))
                .transition(new Transition("achieve", "Mark a milestone achieved", List.of("ACTIVE"), "ACTIVE", P_RC_PROGRESS, false, List.of(new Field("line", "Line number", Type.NUMBER, true), new Field("on", "Achieved on", Type.DATE, true), new Field("evidence", "Evidence", Type.TEXT, true))))
                .transition(new Transition("transfer", "Control transferred (point in time)", List.of("ACTIVE"), "ACTIVE", P_RC_PROGRESS, false, List.of(new Field("on", "Date control passed to the customer", Type.DATE, true), new Field("evidence", "Evidence (acceptance, delivery)", Type.TEXT, true))))
                .transition(new Transition("revise", "Revise the estimates (cumulative catch-up)", List.of("ACTIVE"), "ACTIVE", P_RC_PROGRESS, false, List.of(new Field("estTotalCost", "New estimated total cost", Type.MONEY, false), new Field("estTotalHours", "New estimated total hours", Type.NUMBER, false), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("complete", "Complete", List.of("ACTIVE"), "COMPLETED", P_RC_CLOSE))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "ACTIVE"), "CANCELLED", P_RC_CLOSE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType ra = DocType.of(MODULE, RARUN, "Results analysis run (revenue recognition)").prefix("RA").statuses("DRAFT", "CALCULATED", "POSTED", "REVERSED", "CANCELLED").editable("DRAFT").company("companyCode").date("periodEnd").currency(null).optionalLines()
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("periodStart", "Period start (the reversal of the previous run is dated this day)", Type.DATE, true)).field(new Field("periodEnd", "Period end (the postings are dated this day)", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("calculate", "Calculate", List.of("DRAFT", "CALCULATED"), "CALCULATED", P_RA_CALCULATE))
                .transition(new Transition("post", "Post to the ledger (reverses the previous run first)", List.of("CALCULATED"), "POSTED", P_RA_POST, true))
                .transition(new Transition("reverse", "Reverse the postings", List.of("POSTED"), "REVERSED", P_RA_REVERSE, false, List.of(new Field("on", "Reversal date (blank = the day after the period end)", Type.DATE, false), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "CALCULATED"), "CANCELLED", P_RA_CANCEL)).build();
        return List.of(plan, run, rc, ra);
    }

    static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, RATE_CARD, "Billing rate cards for time and material: one row per rate, per role (grade) and/or consultant, optionally for one customer or one project, in one currency, effective-dated. The most specific row wins (consultant, then project, then customer, then role); two equally specific rows are refused as ambiguous. None ships",
                List.of(new Field("grade", "Role (grade)", Type.TEXT, false), new Field("consultant", "Consultant (employee number)", Type.TEXT, false), new Field("customer", "Customer (blank = any)", Type.TEXT, false), new Field("project", "Project (blank = any)", Type.TEXT, false),
                        new Field("currency", "Currency", Type.CURRENCY, true), new Field("ratePerHour", "Rate per hour in minor units", Type.MONEY, true), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false), new Field("note", "Note", Type.TEXT, false)), "ratecard"));
    }
}
