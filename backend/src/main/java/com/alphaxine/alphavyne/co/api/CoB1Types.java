package com.alphaxine.alphavyne.co.api;

import static com.alphaxine.alphavyne.co.api.CoB1.*;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/** Wave B1 document types, reference kinds and permissions of Controlling. Nothing ships as data. */
final class CoB1Types {
    private CoB1Types() {}

    static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_ACTPRICE_ANALYSE, "View the activity price analysis: planned price, actual price and under- or over-absorption per activity type"),
                new PermissionDef(P_ACTPRICE_PROPOSE, "Calculate proposed activity prices from the approved plan (nothing is changed)"),
                new PermissionDef(P_GROUP_REPORT, "Run cost element group reports and user-defined report definitions"),
                new PermissionDef(P_BUDGETHOLDER, "View own cost centres as budget holder: plan, actual, available"),
                new PermissionDef(P_ACCESS_ALL, "See every cost centre even when access by responsibility is on"),
                new PermissionDef(P_REPORT_RUN, "Export a user-defined report as CSV"));
    }

    static List<DocType> docTypes() {
        DocType u = DocType.of("co", ACT_USAGE, "Activity consumption").prefix("AU").statuses("POSTED", "REVERSED").initial("POSTED").editable().company("companyCode").date("usageDate").currency("currency").amount("amount")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("costCentre", "Sender cost centre", Type.TEXT, true)).field(new Field("activityType", "Activity type", Type.TEXT, true))
                .field(new Field("usageDate", "Date", Type.DATE, true)).field(new Field("qtyMilli", "Quantity in thousandths of an hour", Type.NUMBER, true)).field(new Field("amount", "Value (minor units)", Type.MONEY, true))
                .field(new Field("currency", "Currency", Type.CURRENCY, true)).field(new Field("source", "Source document", Type.TEXT, true)).field(new Field("receiver", "Receiver (project and WBS element, cost centre or order)", Type.TEXT, false))
                .transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", "co.actusage.reverse", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        return List.of(u);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind("co", ACTIVITY_TYPE, "Activity types of service cost centres (code = the row, for example IT-SUPPORT-2027): price per hour fixed by hand (MANUAL) or planned cost divided by planned hours (PLAN); one row per validity period keeps old prices",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("activityType", "Activity type the row prices (several rows of one type differ in validity)", Type.TEXT, true), new Field("costCentre", "Sender cost centre", Type.TEXT, true), Field.enumOf("method", "Price method", true, "MANUAL", "PLAN"),
                                new Field("pricePerHour", "Price per hour in minor units (MANUAL)", Type.NUMBER, false), new Field("planYear", "Plan year (PLAN)", Type.NUMBER, false), new Field("planVersion", "Plan version label (PLAN; blank = the one approved plan of the year)", Type.TEXT, false),
                                new Field("planHours", "Planned activity in whole hours (PLAN)", Type.NUMBER, false), new Field("elementFrom", "Planned cost elements from (inclusive; blank = all)", Type.TEXT, false), new Field("elementTo", "... to (inclusive)", Type.TEXT, false),
                                new Field("companyCode", "Company code (blank = every company)", Type.COMPANY, false), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "activitytype"),
                new RefKind("co", CE_GROUP, "Cost element groups for reports (code = group; members are element codes or ranges FROM-TO, separated by commas; a member may name another group with =CODE)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("members", "Members (for example 510100,520000-529999,=TRAVEL)", Type.TEXT, true)), "cegroup"),
                new RefKind("co", REPORT_DEF, "User-defined cost report (code = report id): one row per cost element group, columns plan, actual and variance for a year and months",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("groups", "Cost element groups, one per row, separated by commas", Type.TEXT, true), new Field("costCentre", "Cost centre (blank = all)", Type.TEXT, false),
                                new Field("year", "Year (blank = the report asks)", Type.NUMBER, false), new Field("plan", "Plan number (blank = the approved plan of the year)", Type.TEXT, false), new Field("fromMonth", "From month (1-12)", Type.NUMBER, false), new Field("toMonth", "To month (1-12)", Type.NUMBER, false),
                                new Field("owner", "Owner (user name; blank = shared)", Type.TEXT, false)), "reportdef"));
    }
}
