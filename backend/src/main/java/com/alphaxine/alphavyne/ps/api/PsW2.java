package com.alphaxine.alphavyne.ps.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Gap wave 2 Project System (FI, CO and PS worktree w57): PS-049 assignment of employees to WBS elements with the cost and billing rate of the grade, PS-061 service levels and the link between the customer contract
 * and its billing plan, PS-050 controlled documents linked to WBS elements, PS-006 activity types and cost elements on network activities, PS-024 interest on the cost a project has funded. Every rule that refuses
 * something is behind a switch that is off by default; the reports read and change nothing. No statutory value ships.
 */
public final class PsW2 {
    private PsW2() {}

    public static final String ASSIGNMENT = "PS_ASSIGNMENT", SLA = "PS_SLA", WBS_DOCUMENT = "PS_WBS_DOCUMENT", INTEREST_RATE = "PS_INTEREST_RATE", ORDER_LINK = "PS_ORDER_LINK", MATERIAL_REQ = "PS_MATERIAL_REQ";

    /** PS-049: with this on, an assignment that would put an employee over ps.assignment.day_hours on any working day is refused. Off: the overlap is only reported. */
    public static final String CFG_ASSIGN_ENFORCE = "ps.assignment.enforce_capacity", CFG_DAY_HOURS_MILLI = "ps.assignment.day_hours_milli";
    /** PS-061: with this on, a contract can be activated only when its value equals the contract value of its billing plan. */
    public static final String CFG_CONTRACT_MATCH_PLAN = "ps.contract.match_billing_plan";
    /** PS-050: with this on, a RELEASED document of a WBS element and title makes the earlier RELEASED version OBSOLETE and two released versions of one title are refused. */
    public static final String CFG_DOC_SINGLE_RELEASED = "ps.documents.single_released";
    /** PS-006: with this on, a network activity that carries a planned cost or hours must also name its activity type (internal, external, general cost, service). */
    public static final String CFG_ACTIVITY_TYPE_REQUIRED = "ps.network.activity_type_required";

    /** PS-051: service entry sheets of external staff or subcontractors on a project. Off by default; booking needs an MM implementation of ServiceEntryBooker. */
    public static final String SES = "PS_SES", CFG_SES_ENABLED = "ps.ses.enabled";

    public static List<DocType> docTypes() {
        return List.of(DocType.of("ps", SES, "Service entry sheet (external staff or subcontractor)").prefix("SE").statuses("DRAFT", "SUBMITTED", "APPROVED", "BOOKED", "REJECTED", "CANCELLED").editable("DRAFT")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("project", "Project number", Type.TEXT, true)).field(new Field("wbs", "WBS element (blank = the whole project)", Type.TEXT, false))
                .field(new Field("purchaseOrder", "Purchase order of the service", Type.TEXT, true)).field(new Field("poLine", "Purchase order line", Type.NUMBER, true)).field(new Field("docDate", "Sheet date", Type.DATE, true))
                .field(new Field("period", "Period of the work (text, for example 2026-11)", Type.TEXT, true)).field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("receipt", "Service receipt (set by the system)", Type.TEXT, false))
                .line(new Field("description", "Work done", Type.TEXT, true)).line(new Field("qtyMilli", "Quantity in thousandths (hours or days x 1000)", Type.NUMBER, true)).line(new Field("unitPrice", "Price per unit (minor units)", Type.MONEY, true))
                .transition(new Transition("submit", "Submit for approval", List.of("DRAFT"), "SUBMITTED", "ps.pses.submit"))
                .transition(new Transition("approve", "Approve (not the creator)", List.of("SUBMITTED"), "APPROVED", "ps.pses.approve"))
                .transition(new Transition("reject", "Reject", List.of("SUBMITTED"), "REJECTED", "ps.pses.approve"))
                .transition(new Transition("book", "Book as a service receipt (needs Materials Management)", List.of("APPROVED"), "BOOKED", "ps.pses.book"))
                .transition(new Transition("cancel", "Cancel", List.of("DRAFT", "SUBMITTED"), "CANCELLED", "ps.pses.submit")).build());
    }

    public static final String P_ASSIGNMENT_REPORT = "ps.assignmentreport.read", P_CONTRACT_LINK = "ps.contractlink.read", P_WBS_DOCS = "ps.wbsdocuments.read", P_NETWORK_COST = "ps.networkcost.read", P_INTEREST = "ps.projectinterest.read", P_ORDER_BACKLOG = "ps.orderbacklog.read", P_REBILLABLE = "ps.rebillable.read", P_MATERIAL_REQ = "ps.materialreqs.read";

    public static final String[] ACTIVITY_TYPES = {"INTERNAL", "EXTERNAL", "GENERAL_COST", "SERVICE"};

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ASSIGNMENT_REPORT, "View the assignments of employees to a project with hours, cost and billing at the rate of the grade, and the employees that are over-allocated"),
                new PermissionDef(P_CONTRACT_LINK, "View the customer contract of a project against its billing plan and what has been billed"),
                new PermissionDef(P_WBS_DOCS, "View the controlled documents linked to the WBS elements of a project"),
                new PermissionDef(P_NETWORK_COST, "View the planned cost of a network by activity type and cost element"),
                new PermissionDef(P_MATERIAL_REQ, "View the material requirements of a project (requirement records and the components of its network activities) by material and month"),
                new PermissionDef(P_REBILLABLE, "View the employee expenses booked to a project that are marked re-billable, by WBS element and category"),
                new PermissionDef(P_ORDER_BACKLOG, "View the sales orders linked to projects with their value, and the open orders of project customers that are not linked"),
                new PermissionDef(P_INTEREST, "View the interest on the cost a project has funded before it was billed (management accounting; nothing is posted)"));
    }

    /** Line fields added to the activity network (PS-006). */
    public static List<Field> networkLineFields() {
        return List.of(Field.enumOf("activityType", "Activity type (INTERNAL: own staff at a rate, EXTERNAL: bought in, GENERAL_COST: expense, SERVICE: service); blank = not typed", false, ACTIVITY_TYPES),
                new Field("costElement", "Cost element the planned cost belongs to", Type.TEXT, false), new Field("plannedHours", "Planned work in thousandths of an hour (8000 = 8 hours; INTERNAL and SERVICE)", Type.NUMBER, false), new Field("ratePerHour", "Planned cost per hour in minor units (INTERNAL and SERVICE)", Type.MONEY, false),
                new Field("componentMaterial", "Component material needed by the activity (PS-006, PS-047; blank = none)", Type.TEXT, false), new Field("componentQtyMilli", "Component quantity in thousandths (1000 = 1)", Type.NUMBER, false), new Field("componentUom", "Component unit", Type.TEXT, false));
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind("ps", ASSIGNMENT, "Assignment of an employee to a project or WBS element for a period (PS-049): grade, hours per working day and whether the hours are billable. The report prices the hours at the cost rate and the billing rate card of the grade. None ship",
                        List.of(new Field("project", "Project number", Type.TEXT, true), new Field("wbs", "WBS element (blank = the whole project)", Type.TEXT, false), new Field("employee", "Employee number", Type.TEXT, true), new Field("grade", "Grade (as on the cost rates and rate cards)", Type.TEXT, true),
                                new Field("fromDate", "From (YYYY-MM-DD)", Type.DATE, true), new Field("toDate", "To (YYYY-MM-DD)", Type.DATE, true), new Field("hoursMilliPerDay", "Hours per working day in thousandths (8000 = 8 hours)", Type.NUMBER, true), Field.enumOf("billable", "Billable", true, "YES", "NO")), "assignment"),
                new RefKind("ps", SLA, "Service level of a customer contract (PS-061): response and resolution targets in minutes, availability in basis points, the hours the service runs and the credit in basis points of the monthly fee when it is missed. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("responseMinutes", "Response target in minutes (0 = none)", Type.NUMBER, true), new Field("resolutionMinutes", "Resolution target in minutes (0 = none)", Type.NUMBER, true),
                                new Field("availabilityBp", "Availability target in basis points (9950 = 99.5 %, 0 = none)", Type.NUMBER, true), new Field("serviceHours", "Service hours (text, for example Mon-Fri 09:00-18:00 IST)", Type.TEXT, false), new Field("creditBp", "Credit when missed, basis points of the monthly fee (0 = none)", Type.NUMBER, true)), "sla"),
                new RefKind("ps", WBS_DOCUMENT, "Controlled document linked to a project or WBS element (PS-050): its kind, title, reference (document number or location), version and status. While ps.documents.single_released is on a title has one released version. None ship",
                        List.of(new Field("project", "Project number", Type.TEXT, true), new Field("wbs", "WBS element (blank = the whole project)", Type.TEXT, false), Field.enumOf("docKind", "Kind", true, "SPECIFICATION", "CONTRACT", "DESIGN", "TEST", "REPORT", "ACCEPTANCE", "OTHER"),
                                new Field("title", "Title", Type.TEXT, true), new Field("reference", "Document number or location", Type.TEXT, true), new Field("version", "Version", Type.TEXT, true), Field.enumOf("docStatus", "Status", true, "DRAFT", "RELEASED", "OBSOLETE")), "wbsdocument"),
                new RefKind("ps", INTEREST_RATE, "Annual interest rate for the cost a project has funded before billing (PS-024), in basis points, for a company code or one project, over a period. The most specific row wins; two equally specific rows are refused. Management accounting only. None ship",
                        List.of(new Field("companyCode", "Company code", Type.TEXT, true), new Field("project", "Project number (blank = every project of the company)", Type.TEXT, false), new Field("annualBp", "Interest per year in basis points", Type.NUMBER, true),
                                new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false), Field.enumOf("dayBasis", "Days in the year", true, "360", "365")), "interestrate"),
                new RefKind("ps", ORDER_LINK, "Link of a sales order to a project or WBS element (PS-048): which sales order funds which project. The order and project must exist in the same company; the order stays in Sales and is not changed. The backlog by order reads these links. None ship",
                        List.of(new Field("salesOrder", "Sales order number", Type.TEXT, true), new Field("project", "Project number", Type.TEXT, true), new Field("wbs", "WBS element (blank = the whole project)", Type.TEXT, false),
                                new Field("note", "Note", Type.TEXT, false)), "orderlink"),
                new RefKind("ps", MATERIAL_REQ, "Material a project needs (PS-047): the material, quantity, the date it is needed, the WBS element and its status (PLANNED, ORDERED, ISSUED). The requirement list reads these with the components of the network activities; it creates no purchase requisition and no planned order. None ship",
                        List.of(new Field("project", "Project number", Type.TEXT, true), new Field("wbs", "WBS element (blank = the whole project)", Type.TEXT, false), new Field("material", "Material number", Type.TEXT, true), new Field("qtyMilli", "Quantity in thousandths (1000 = 1)", Type.NUMBER, true),
                                new Field("uom", "Unit", Type.TEXT, true), new Field("requiredDate", "Needed on", Type.DATE, true), Field.enumOf("reqStatus", "Status", true, "PLANNED", "ORDERED", "ISSUED")), "materialreq"));
    }
}
