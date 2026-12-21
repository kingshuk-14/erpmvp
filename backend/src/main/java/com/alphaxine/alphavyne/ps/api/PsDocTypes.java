package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import org.springframework.stereotype.Component;

/** Project system documents: projects with a work-breakdown structure and budgets, and actual cost bookings against work-breakdown elements (PS-001, PS-006 basics). */
@Component
public class PsDocTypes implements DocTypeProvider {
    public static final String MODULE = "ps";
    public static final String PROJECT = "PROJECT", COST = "PSCOST", PROGRESS = "PSPROGRESS", BILLPLAN = "BILLPLAN", CHANGE = "CHANGEORDER", GATEREVIEW = "GATEREVIEW", STAGE_GATE = "STAGE_GATE", NETWORK = "PSNETWORK", CALENDAR = "PS_CALENDAR", RESOURCE = "PS_RESOURCE", TEMPLATE = "PSTEMPLATE";
    public static final String[] BILL_KINDS = {"STAGE", "VARIATION"};
    public static final String P_TEMPLATE_USE = "ps.template.instantiate", P_PRJ_RELEASE = "ps.project.release", P_PRJ_CLOSE = "ps.project.close", P_COST_POST = "ps.pscost.post", P_COST_OVERRIDE = "ps.pscost.override", P_EVM_READ = "ps.evm.read", P_PORTFOLIO_READ = "ps.portfolio.read", P_BILL_ACTIVATE = "ps.billplan.activate", P_BILL_INVOICE = "ps.billplan.invoice", P_CO_APPROVE = "ps.changeorder.approve", P_GATE_DECIDE = "ps.gatereview.decide", P_NET_ANALYSE = "ps.network.analyse", P_NET_LEVEL = "ps.network.level", P_NET_EXCHANGE = "ps.network.exchange";

    @Override
    public List<DocType> docTypes() {
        DocType prj = DocType.of(MODULE, PROJECT, "Project").prefix("PJ").statuses("PLANNED", "ACTIVE", "CLOSED", "CANCELLED", "ARCHIVED").initial("PLANNED").editable("PLANNED").date("startDate").currency("currency")
                .field(new Field("name", "Project name", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("startDate", "Start date", Type.DATE, true)).field(new Field("endDate", "Planned end date", Type.DATE, true))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("costCentre", "Cost centre that collects the project cost (organisation unit code)", Type.TEXT, true))
                .field(new Field("manager", "Project manager", Type.TEXT, false)).field(new Field("site", "Site or location (for portfolio views)", Type.TEXT, false)).field(new Field("customer", "Customer (optional)", Type.PARTNER, false))
                .line(new Field("wbs", "WBS element (for example 1, 1.1, 1.2)", Type.TEXT, true)).line(new Field("name", "Name", Type.TEXT, true)).line(new Field("parent", "Parent WBS element", Type.TEXT, false)).line(new Field("budget", "Budget (leaf elements only)", Type.MONEY, false)).line(new Field("start", "Planned start (blank = project start)", Type.DATE, false)).line(new Field("finish", "Planned finish (blank = project end)", Type.DATE, false))
                .transition(new Transition("release", "Release (cost can be booked)", List.of("PLANNED"), "ACTIVE", P_PRJ_RELEASE))
                .transition(new Transition("close", "Close", List.of("ACTIVE"), "CLOSED", P_PRJ_CLOSE, false, List.of(new Field("overrideReason", "Reason for closing although the close checks report open items (needs ps.project.close_override)", Type.TEXT, false))))
                .transition(new Transition("archive", "Archive (read only from then on)", List.of("CLOSED"), "ARCHIVED", PsA1Types.P_ARCHIVE))
                .transition(new Transition("cancel", "Cancel", List.of("PLANNED"), "CANCELLED", P_PRJ_CLOSE)).build();
        for (Field f : PsA1Types.projectFields()) prj = prj.withField(f);
        for (Field f : PsA1Types.projectLineFields()) prj = prj.withLine(f);
        for (Field f : PsB1Types.projectLineFields()) prj = prj.withLine(f);   // B1
        for (Field f : PsB2.projectFields()) prj = prj.withField(f);   // B2
        DocType cost = DocType.of(MODULE, COST, "Project cost booking").prefix("PC").statuses("POSTED", "BLOCKED", "REJECTED", "REVERSED").initial("POSTED").editable().date("postingDate").currency("currency").company("companyCode")
                .field(Field.doc("project", "Project", true, PROJECT)).field(new Field("wbs", "WBS element (a leaf)", Type.TEXT, true)).field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true))
                .field(new Field("amount", "Amount", Type.MONEY, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("costElement", "Cost element (for example material, subcontract, travel)", Type.TEXT, true))
                .field(new Field("description", "Description", Type.TEXT, false)).amount("amount")
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_COST_POST, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("release_overrun", "Allow the overrun and post", List.of("BLOCKED"), "POSTED", P_COST_OVERRIDE))
                .transition(new Transition("reject_overrun", "Reject the booking", List.of("BLOCKED"), "REJECTED", P_COST_OVERRIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType prog = DocType.of(MODULE, PROGRESS, "Progress report").prefix("PR").statuses("RECORDED").initial("RECORDED").editable().company(null).date("asOf").currency(null)
                .field(Field.doc("project", "Project", true, PROJECT)).field(new Field("asOf", "Progress as of", Type.DATE, true)).field(new Field("note", "Note", Type.TEXT, false))
                .line(new Field("wbs", "WBS element (a leaf)", Type.TEXT, true)).line(new Field("percentBp", "Physical percent complete, in basis points (10000 = 100 %)", Type.NUMBER, true)).build();
        DocType plan = DocType.of(MODULE, BILLPLAN, "Project billing plan").prefix("BP").statuses("DRAFT", "ACTIVE", "CANCELLED").initial("DRAFT").editable("DRAFT").company(null).date(null).currency("currency")
                .field(Field.doc("project", "Project", true, PROJECT)).field(new Field("contractValue", "Contract value to bill (net of tax, minor units)", Type.MONEY, true)).field(new Field("currency", "Currency (the project currency)", Type.CURRENCY, false))
                .field(new Field("advanceBp", "Advance in basis points of the contract value (0 = none); recovered pro rata from each stage invoice", Type.NUMBER, false)).field(new Field("retentionReleaseDate", "Retention release date: when the retention falls due as its own receivable (A-32); with ps.billing.retention_receivable on, it cannot be invoiced earlier", Type.DATE, false)).field(new Field("retentionBp", "Retention in basis points withheld from each stage invoice (0 = none)", Type.NUMBER, false))
                .line(new Field("name", "Milestone", Type.TEXT, true)).line(new Field("percentBp", "Share of the contract value in basis points (stages must total 10000)", Type.NUMBER, false)).line(new Field("amount", "Fixed amount (variation stages)", Type.MONEY, false))
                .line(new Field("wbs", "WBS element whose progress evidences the milestone (optional)", Type.TEXT, false)).line(new Field("dueDate", "Planned date", Type.DATE, false))
                .line(Field.ref("milestoneType", "Milestone type (usage; configuration)", false, PsA1Types.MILESTONE_TYPE)).line(new Field("forecastDate", "Forecast date (blank = the planned date); changes are kept as the milestone trend", Type.DATE, false))
                .transition(new Transition("activate", "Activate the plan", List.of("DRAFT"), "ACTIVE", P_BILL_ACTIVATE))
                .transition(new Transition("achieve", "Mark a milestone achieved", List.of("ACTIVE"), "ACTIVE", P_BILL_INVOICE, false, List.of(new Field("line", "Milestone line number", Type.NUMBER, true), new Field("on", "Achieved on", Type.DATE, true), new Field("evidence", "Evidence (certificate, sign-off reference)", Type.TEXT, true))))
                .transition(new Transition("invoice_advance", "Invoice the advance", List.of("ACTIVE"), "ACTIVE", P_BILL_INVOICE, false, List.of(new Field("tax", "Tax amount (entered, not calculated; A-32)", Type.MONEY, false))))
                .transition(new Transition("invoice_stage", "Invoice an achieved milestone", List.of("ACTIVE"), "ACTIVE", P_BILL_INVOICE, false, List.of(new Field("line", "Milestone line number", Type.NUMBER, true), new Field("tax", "Tax amount (entered, not calculated; A-32)", Type.MONEY, false))))
                .transition(new Transition("release_retention", "Invoice the retention", List.of("ACTIVE"), "ACTIVE", P_BILL_INVOICE, false, List.of(new Field("amount", "Amount to release (blank = everything withheld)", Type.MONEY, false), new Field("tax", "Tax amount (entered, not calculated; A-32)", Type.MONEY, false))))
                .transition(new Transition("reforecast", "Record a new forecast date of a milestone", List.of("ACTIVE"), "ACTIVE", PsA1Types.P_MILESTONE_TREND, false, List.of(new Field("line", "Milestone line number", Type.NUMBER, true), new Field("on", "New forecast date", Type.DATE, true), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("cancel_invoice", "Cancel an invoice of this plan", List.of("ACTIVE"), "ACTIVE", P_BILL_INVOICE, false, List.of(new Field("invoice", "Project invoice number", Type.TEXT, true), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("credit_invoice", "Request a credit note for a project invoice (PS-030; a memo request in Sales)", List.of("ACTIVE"), "ACTIVE", "ps.billplan.credit", false, List.of(new Field("invoice", "Project invoice number", Type.TEXT, true), new Field("amount", "Net amount to credit (blank = the whole invoice)", Type.MONEY, false), new Field("tax", "Tax amount of the credit (entered, not calculated)", Type.MONEY, false), new Field("reason", "Reason", Type.TEXT, true), new Field("reopen", "Bill the milestone again once the credit is released (YES/NO)", Type.TEXT, false))))
                .transition(new Transition("refund_advance", "Request a refund of the advance not yet recovered (PS-030; a memo request in Sales)", List.of("ACTIVE"), "ACTIVE", "ps.billplan.credit", false, List.of(new Field("amount", "Net amount to refund (blank = all that is not recovered)", Type.MONEY, false), new Field("tax", "Tax amount of the credit (entered, not calculated)", Type.MONEY, false), new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("confirm_credit", "Apply a released credit memo to the plan (PS-030)", List.of("ACTIVE"), "ACTIVE", "ps.billplan.confirmcredit", false, List.of(new Field("memo", "Memo request number in Sales", Type.TEXT, true))))
                .transition(new Transition("cancel", "Cancel the plan (nothing invoiced yet)", List.of("DRAFT", "ACTIVE"), "CANCELLED", P_BILL_ACTIVATE)).build();
        DocType co = DocType.of(MODULE, CHANGE, "Change order").prefix("CO").statuses("DRAFT", "APPROVED", "REJECTED").initial("DRAFT").editable("DRAFT").company(null).date(null).currency(null).optionalLines()
                .field(Field.doc("project", "Project", true, PROJECT)).field(new Field("title", "Title", Type.TEXT, true)).field(new Field("reason", "Reason or customer instruction", Type.TEXTAREA, true))
                .field(new Field("contractDelta", "Change of the contract value in minor units (negative = reduction; adds a variation milestone to the billing plan)", Type.NUMBER, false)).field(new Field("newEndDate", "New planned end date (blank = unchanged)", Type.DATE, false))
                .line(new Field("wbs", "WBS element (a leaf)", Type.TEXT, true)).line(new Field("budgetDelta", "Budget change in minor units (negative = reduction)", Type.NUMBER, false)).line(new Field("newFinish", "New planned finish (blank = unchanged)", Type.DATE, false))
                .line(new Field("addName", "Name of a NEW WBS element added by this change (the WBS code above must not exist yet)", Type.TEXT, false)).line(new Field("addParent", "Parent of the new WBS element (blank = top level)", Type.TEXT, false))
                .transition(new Transition("approve", "Approve and re-baseline the project", List.of("DRAFT"), "APPROVED", P_CO_APPROVE, true))
                .transition(new Transition("reject", "Reject", List.of("DRAFT"), "REJECTED", P_CO_APPROVE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType gate = DocType.of(MODULE, GATEREVIEW, "Stage-gate review").prefix("GR").statuses("OPEN", "PASSED", "FAILED").initial("OPEN").editable("OPEN").company(null).date(null).currency(null).optionalLines()
                .field(Field.doc("project", "Project", true, PROJECT)).field(Field.ref("gate", "Gate (configuration)", true, STAGE_GATE)).field(new Field("reviewer", "Reviewer", Type.TEXT, false))
                .line(new Field("criterion", "Criterion", Type.TEXT, true)).line(Field.enumOf("met", "Met", true, "YES", "NO")).line(new Field("evidence", "Evidence", Type.TEXT, false))
                .transition(new Transition("pass", "Pass the gate", List.of("OPEN"), "PASSED", P_GATE_DECIDE, true))
                .transition(new Transition("fail", "Fail the gate", List.of("OPEN"), "FAILED", P_GATE_DECIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType net = DocType.of(MODULE, NETWORK, "Activity network").prefix("NW").statuses("ACTIVE", "CLOSED").initial("ACTIVE").editable("ACTIVE").company("companyCode").date("startDate").currency(null)
                .field(Field.doc("project", "Project", true, PROJECT)).field(new Field("name", "Network name", Type.TEXT, true)).field(new Field("companyCode", "Company code (the project's)", Type.COMPANY, true)).field(new Field("startDate", "Network start (blank = project start)", Type.DATE, false))
                .field(Field.ref("calendar", "Working calendar (blank = Monday to Friday, no holidays)", false, CALENDAR)).field(new Field("targetDate", "Target finish date (blank = none); activities later than it get negative float", Type.DATE, false))
                .line(new Field("id", "Activity ID", Type.TEXT, true)).line(new Field("name", "Name", Type.TEXT, true)).line(new Field("wbs", "WBS element (a leaf; optional)", Type.TEXT, false)).line(new Field("duration", "Duration in working days (0 = milestone)", Type.NUMBER, true))
                .line(new Field("preds", "Predecessors: ID TYPE LAG, comma separated, for example A10 FS+2, A20 SS (FS if no type, lag in working days)", Type.TEXT, false)).line(new Field("optimistic", "Optimistic duration (risk simulation; blank = duration)", Type.NUMBER, false)).line(new Field("pessimistic", "Pessimistic duration (risk simulation; blank = duration)", Type.NUMBER, false))
                .line(Field.ref("resource", "Resource (configuration)", false, RESOURCE)).line(new Field("units", "Resource units needed per working day", Type.NUMBER, false)).line(new Field("site", "Site (blank = the project's)", Type.TEXT, false)).line(new Field("cost", "Planned cost of the activity (exchanged with MS Project and Primavera)", Type.MONEY, false))
                .line(new Field("notBefore", "Start no earlier than", Type.DATE, false)).line(new Field("deadline", "Finish no later than", Type.DATE, false)).line(new Field("levelledStart", "Start set by resource levelling (cleared by the next levelling run)", Type.DATE, false))
                .transition(new Transition("close", "Close the network", List.of("ACTIVE"), "CLOSED", P_NET_LEVEL))
                .transition(new Transition("reopen", "Reopen the network", List.of("CLOSED"), "ACTIVE", P_NET_LEVEL)).build();
        DocType tpl = DocType.of(MODULE, TEMPLATE, "Project template").prefix("PT").statuses("ACTIVE", "RETIRED").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null)
                .field(new Field("name", "Template name", Type.TEXT, true)).field(new Field("industry", "Industry (for example construction, software, shipbuilding)", Type.TEXT, false)).field(new Field("description", "Description", Type.TEXT, false))
                .field(new Field("durationDays", "Project duration in calendar days (blank = to the last WBS finish)", Type.NUMBER, false)).field(new Field("calendar", "Working calendar code for the network created from it (configuration; blank = standard)", Type.TEXT, false))
                .line(Field.enumOf("kind", "Line kind", true, "WBS", "ACTIVITY")).line(new Field("id", "WBS element code or activity ID", Type.TEXT, true)).line(new Field("name", "Name", Type.TEXT, true)).line(new Field("parent", "Parent WBS element (WBS lines)", Type.TEXT, false))
                .line(new Field("budgetBp", "Share of the project budget in basis points (leaf WBS lines; 2500 = 25%)", Type.NUMBER, false)).line(new Field("startOffset", "Start, calendar days after the project start (WBS lines)", Type.NUMBER, false)).line(new Field("length", "Length: calendar days (WBS) or working days (activity)", Type.NUMBER, false))
                .line(new Field("wbs", "WBS element of the activity (a leaf)", Type.TEXT, false)).line(new Field("preds", "Predecessors, as in an activity network (A10 FS+2, A20 SS)", Type.TEXT, false)).line(new Field("resource", "Resource code (configuration)", Type.TEXT, false)).line(new Field("units", "Resource units per working day", Type.NUMBER, false))
                .transition(new Transition("retire", "Retire (no longer offered for new projects)", List.of("ACTIVE"), "RETIRED", P_TEMPLATE_USE)).build();
        for (Field f : PsW2.networkLineFields()) net = net.withLine(f);   // gap wave 2 (PS-006)
        List<DocType> all = new java.util.ArrayList<>(List.of(prj, cost, prog, plan, co, gate, net, tpl));
        all.addAll(PsRevenueTypes.docTypes());   // A-1301
        all.addAll(PsA1Types.docTypes());
        all.addAll(PsB1Types.docTypes());   // B1
        all.addAll(PsB2.docTypes());   // B2
        all.addAll(PsW1.docTypes());   // gap wave 1
        all.addAll(PsW2.docTypes());   // gap wave 2
        all.addAll(PsW3.docTypes());   // gap wave W3
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(baseRefKinds());
        all.add(new RefKind(MODULE, PsA1.UTIL_CATEGORY, "Utilisation rules (CO-048): the hours charged to an activity that equals the prefix or starts with it count as billable, non-billable or bench; the longest matching prefix wins; hours that match no rule are reported as unclassified (none ship)",
                List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("utilClass", "Counts as", true, "BILLABLE", "NON_BILLABLE", "BENCH"), new Field("activityPrefix", "Activity prefix (the project number, an internal code...)", Type.TEXT, true)), "utilcategory"));
        all.addAll(PsRevenueTypes.refKinds());   // A-1301
        all.addAll(PsA1Types.refKinds());
        all.addAll(PsB1Types.refKinds());   // B1
        all.addAll(PsW1.refKinds());   // gap wave 1
        all.addAll(PsW2.refKinds());   // gap wave 2
        all.addAll(PsW3.refKinds());   // gap wave W3
        return all;
    }

    @Override
    public List<RefSeed> demoReferenceData() { return PsA1Types.demoReferenceData(); }

    private List<RefKind> baseRefKinds() {
        return List.of(new RefKind(MODULE, STAGE_GATE, "Stage gates (sequence, criteria, and what stays blocked until the gate is passed); the approval chain of the review document is configured in the workflow settings",
                List.of(new Field("name", "Name", Type.TEXT, true), new Field("sequence", "Sequence (gates are passed in ascending order)", Type.NUMBER, true), new Field("criteria", "Criteria, one per line (copied onto each review)", Type.TEXTAREA, false),
                        new Field("blocksCost", "Cost cannot be booked on the project until this gate is passed", Type.BOOL, false), new Field("blocksBilling", "Nothing can be invoiced until this gate is passed", Type.BOOL, false)), "stagegate"),
                new RefKind(MODULE, CALENDAR, "Working calendars for activity networks (weekdays worked and holidays)", List.of(new Field("name", "Name", Type.TEXT, true), new Field("workdays", "Days worked, for example MON,TUE,WED,THU,FRI (blank = Monday to Friday)", Type.TEXT, false), new Field("holidays", "Holidays as dates (YYYY-MM-DD), separated by commas or lines; maintained by you, the product ships none", Type.TEXTAREA, false)), "calendar"),
                new RefKind(MODULE, RESOURCE, "Schedulable resources with the units available per working day (resource loading and levelling)", List.of(new Field("name", "Name", Type.TEXT, true), new Field("capacityPerDay", "Units available per working day", Type.NUMBER, true), new Field("site", "Home site (information; blank = any)", Type.TEXT, false),
                        new Field("employee", "Employee number behind the resource (PS-049; blank = none; one resource per employee)", Type.TEXT, false), new Field("skills", "Skills, comma separated (PS-049; for the resource finder)", Type.TEXT, false)), "resource"));
    }
}
