package com.alphaxine.alphavyne.ps.api;

import static com.alphaxine.alphavyne.ps.api.PsB1.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave B1 document types, reference kinds and permissions of the Project System: forecast to complete (PS-059), project partners (PS-058), allocation of activity and overhead to projects (PS-025, CO-019, CO-049)
 * and the period-end run that books labour cost on a schedule (PS-057). Nothing ships as data: rates, partner roles and cost elements are the customer's.
 */
public final class PsB1Types {
    private PsB1Types() {}

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_FORECAST_READ, "View the forecast to complete, forecast revenue and margin of a project"),
                new PermissionDef(P_PROGRESS_READ, "View progress measured by method (0-100, 0-50-100, milestones, effort) with weighting"),
                new PermissionDef(P_PROGRESS_RECORD, "Record the measured progress as a progress report"),
                new PermissionDef(P_DATES_READ, "View planned, forecast and actual dates of a project with the slip"),
                new PermissionDef(P_CLOSING_READ, "View the project period-end closing cockpit"),
                new PermissionDef(P_DUE_READ, "View the project due list (billing, results analysis, forecast, labour)"),
                new PermissionDef(P_IMPORT_FORECAST, "Import project forecasts (data migration)"));
    }

    private static Field money(String n, String l, boolean req) { return new Field(n, l, Type.MONEY, req); }

    /** Fields added to the project WBS lines (PS-005 dates, PS-017 measurement, PS-058 notes). */
    public static List<Field> projectLineFields() {
        return List.of(new Field("forecastStart", "Forecast start (blank = the planned start)", Type.DATE, false), new Field("forecastFinish", "Forecast finish (blank = the planned finish)", Type.DATE, false),
                new Field("actualStart", "Actual start", Type.DATE, false), new Field("actualFinish", "Actual finish", Type.DATE, false),
                Field.enumOf("progressMethod", "Progress measurement method (blank = MANUAL: the latest progress report; the others need ps.progress.methods_enabled)", false, PROGRESS_METHODS),
                new Field("weight", "Weight in the roll-up of progress (blank = the budget of the element, or 1 when there is none)", Type.NUMBER, false),
                new Field("estimatedHours", "Estimated effort in whole hours (progress method EFFORT)", Type.NUMBER, false),
                new Field("notes", "Notes and long text of the element", Type.TEXTAREA, false));
    }

    public static List<DocType> docTypes() {
        DocType fc = DocType.of("ps", FORECAST, "Project forecast").prefix("FC").statuses("DRAFT", "ACTIVE", "SUPERSEDED").initial("DRAFT").editable("DRAFT").company(null).date("asOf").currency(null)
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("asOf", "Forecast as of", Type.DATE, true)).field(new Field("note", "Basis of the forecast", Type.TEXT, false))
                .line(new Field("wbs", "WBS element (a leaf); blank on a revenue line of the whole project", Type.TEXT, false)).line(Field.enumOf("kind", "Kind", true, "COST", "REVENUE"))
                .line(new Field("period", "Period (YYYY-MM; blank = not phased)", Type.TEXT, false)).line(money("amount", "Cost still to be incurred (COST) or revenue still to be earned (REVENUE) from the date, minor units", true)).line(new Field("note", "Note", Type.TEXT, false))
                .transition(new Transition("activate", "Activate (the previous active forecast of the project is superseded)", List.of("DRAFT"), "ACTIVE", "ps.forecast.activate")).build();
        DocType pa = DocType.of("ps", PARTNER, "Project partner (customer contact, sponsor...)").prefix("PP").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null)
                .field(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).field(new Field("wbs", "WBS element (blank = the whole project)", Type.TEXT, false)).field(Field.ref("role", "Partner role (configuration)", true, PARTNER_ROLE))
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("email", "E-mail", Type.TEXT, false)).field(new Field("phone", "Phone", Type.TEXT, false)).field(new Field("partnerId", "Business partner number (optional)", Type.TEXT, false))
                .transition(new Transition("end", "End", List.of("ACTIVE"), "ENDED", "ps.pspartner.update")).build();
        DocType al = DocType.of("ps", ALLOC, "Allocation of activity and overhead to projects").prefix("AA").statuses("DRAFT", "EXECUTED", "REVERSED").initial("DRAFT").editable("DRAFT").company("companyCode").date("postingDate").currency("currency").amount("sum:amount")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true)).field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true))
                .field(Field.enumOf("allocKind", "ACTIVITY: hours of a service cost centre at its activity price; OVERHEAD: a surcharge rate on a base amount", true, "ACTIVITY", "OVERHEAD"))
                .field(new Field("senderCostCentre", "Sender cost centre (credited)", Type.TEXT, true)).field(new Field("activityType", "Activity type (ACTIVITY)", Type.TEXT, false)).field(Field.ref("overheadRate", "Overhead rate (OVERHEAD; configuration)", false, OVERHEAD_RATE))
                .line(Field.doc("project", "Project", true, PsDocTypes.PROJECT)).line(new Field("wbs", "WBS element (a leaf)", Type.TEXT, true)).line(new Field("hoursMilli", "Activity quantity in thousandths of an hour (ACTIVITY)", Type.NUMBER, false))
                .line(money("baseAmount", "Base amount the surcharge applies to (OVERHEAD)", false)).line(money("amount", "Amount allocated (set by the system)", false))
                .transition(new Transition("execute", "Execute: debit the project, credit the sender", List.of("DRAFT"), "EXECUTED", P_ALLOC_EXEC))
                .transition(new Transition("reverse", "Reverse", List.of("EXECUTED"), "REVERSED", P_ALLOC_EXEC, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType pr = DocType.of("ps", PERIODRUN, "Project period run").prefix("PRN").statuses("DRAFT", "EXECUTED").initial("DRAFT").editable("DRAFT").company("companyCode").date("runDate").currency(null)
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("runDate", "Run date", Type.DATE, true)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true))
                .field(new Field("result", "Result of the run (set by the system)", Type.TEXTAREA, false))
                .transition(new Transition("execute", "Execute: book the approved labour hours of the period", List.of("DRAFT"), "EXECUTED", P_PERIODRUN_EXEC)).build();
        return List.of(fc, pa, al, pr);
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind("ps", PARTNER_ROLE, "Project partner roles (customer sponsor, customer contact, subcontractor lead...; none ship)", List.of(new Field("name", "Name", Type.TEXT, true)), "partnerrole"),
                new RefKind("ps", OVERHEAD_RATE, "Overhead rates for allocation to projects (a surcharge in basis points on a base; the receiving side of CO-049; none ship, no statutory rate)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("rateBp", "Surcharge in basis points (1500 = 15 %)", Type.NUMBER, true), new Field("costElement", "Cost element the surcharge is booked under", Type.TEXT, true),
                                new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "overheadrate"));
    }
}
