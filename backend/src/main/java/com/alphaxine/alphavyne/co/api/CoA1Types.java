package com.alphaxine.alphavyne.co.api;

import static com.alphaxine.alphavyne.co.api.CoA1.*;

import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;

/** Reference kinds of wave A1 Controlling. The kinds ship empty (demo rows come from {@link CoDocTypes#demoReferenceData()} only); nothing here is a statutory value. */
final class CoA1Types {
    private CoA1Types() {}

    static List<DocType> docTypes() {
        DocType repost = DocType.of("co", REPOST, "Cost reposting (cost transfer between cost centres and cost elements)").prefix("CRP").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").date("postingDate").currency("currency")
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(new Field("postingDate", "Posting date", Type.DATE, true)).field(new Field("fromCostCentre", "From cost centre", Type.TEXT, true)).field(new Field("fromCostElement", "From cost element", Type.TEXT, true))
                .field(new Field("toCostCentre", "To cost centre", Type.TEXT, true)).field(new Field("toCostElement", "To cost element (blank = the same element)", Type.TEXT, false)).field(new Field("amount", "Amount (minor units, positive)", Type.MONEY, true))
                .field(new Field("currency", "Currency (the company currency)", Type.CURRENCY, true)).field(new Field("reason", "Reason (required: it is the audit trail of the transfer)", Type.TEXT, true))
                .field(Field.enumOf("statistical", "Statistical: only recorded, nothing is moved (needs co.repost.allow_statistical; blank = NO)", false, "YES", "NO")).amount("amount")
                .transition(new Transition("post", "Post the transfer", List.of("DRAFT"), "POSTED", P_REPOST_POST)).transition(new Transition("reverse", "Reverse the transfer", List.of("POSTED"), "REVERSED", P_REPOST_POST, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType stat = DocType.of("co", STAT_VALUES, "Statistical key figure values").prefix("SKV").statuses("DRAFT", "POSTED", "REVERSED").initial("DRAFT").editable("DRAFT").company("companyCode").date(null).currency(null)
                .field(new Field("companyCode", "Company code", Type.COMPANY, true)).field(Field.ref("statKey", "Statistical key figure", true, STAT_KEY)).field(new Field("period", "Period (YYYY-MM)", Type.TEXT, true))
                .line(new Field("costCentre", "Cost centre", Type.TEXT, true)).line(new Field("value", "Value (whole units)", Type.NUMBER, true))
                .transition(new Transition("post", "Post the values", List.of("DRAFT"), "POSTED", P_STAT_POST)).transition(new Transition("reverse", "Reverse", List.of("POSTED"), "REVERSED", P_STAT_POST)).build();
        return List.of(repost, stat);
    }

    static List<RefKind> refKinds() {
        return List.of(
                new RefKind("co", COST_ELEMENT, "Cost element master (code = the cost element used on cost-centre actuals; a primary element normally mirrors a ledger expense account, a secondary one is created by allocations, activity and settlement)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("category", "Category", true, "PRIMARY", "SECONDARY_ALLOCATION", "SECONDARY_ACTIVITY", "SECONDARY_SETTLEMENT"),
                                new Field("glAccount", "Ledger account it mirrors (six digits; primary elements)", Type.TEXT, false), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "costelement"),
                new RefKind("co", CC_CATEGORY, "Cost centre categories of the customer (delivery, bench, sales, administration...; none ship)", List.of(new Field("name", "Name", Type.TEXT, true)), "cccategory"),
                new RefKind("co", PC_SEGMENT, "Segments for segment reporting (a profit centre belongs to one; none ship)", List.of(new Field("name", "Name", Type.TEXT, true)), "pcsegment"),
                new RefKind("co", PC_ATTR, "Profit centre master (code = the profit centre code of the organisation structure: segment, responsible person and validity)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.ref("segment", "Segment", false, PC_SEGMENT), new Field("responsible", "Responsible person (user or employee number)", Type.TEXT, false),
                                new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "pcattr"),
                new RefKind("co", PC_ASSIGNMENT, "Profit centre assignment rule (an object of a type, valid for a period, belongs to a profit centre; used when co.profitcentre.derive is on)",
                        List.of(Field.enumOf("objectType", "Object type", true, "COST_CENTRE", "ORDER", "PROJECT", "MATERIAL", "CUSTOMER"), new Field("objectId", "Object (cost centre code, order or project number, material or customer number)", Type.TEXT, true),
                                new Field("profitCentre", "Profit centre", Type.TEXT, true), new Field("validFrom", "Valid from", Type.DATE, true), new Field("validTo", "Valid to (blank = open)", Type.DATE, false)), "pcassignment"),
                new RefKind("co", STAT_KEY, "Statistical key figures (headcount, area, seats...) usable as allocation bases", List.of(new Field("name", "Name", Type.TEXT, true), new Field("unit", "Unit", Type.TEXT, true)), "statkey"),
                new RefKind("co", PERIOD_LOCK, "Controlling period lock (an active row locks the period of a version for postings; deactivate it to reopen; used when co.period.lock_enabled is on)",
                        List.of(new Field("companyCode", "Company code", Type.COMPANY, true), new Field("period", "Period (YYYY-MM)", Type.TEXT, true), Field.enumOf("version", "Version", true, "ACTUAL", "PLAN"), new Field("reason", "Reason", Type.TEXT, false)), "periodlock"),
                new RefKind("co", ORDER_TYPE, "Internal order types (CO-023): the base behaviour (capex, R&D or campaign) of an order type of your own (none ship); orders name one when co.order.enforce_types is on",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("baseType", "Behaves like", true, "CAPEX", "RD", "CAMPAIGN")), "ordertype"),
                new RefKind("co", REPORT_VARIANT, "Saved report variants (CO-012): the selection a user returns to (cost centre, cost element range, report)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("report", "Report", true, "LINE_ITEMS", "PERIOD_REPORT"), new Field("costCentre", "Cost centre (blank = all)", Type.TEXT, false),
                                new Field("elementFrom", "Cost elements from (inclusive; blank = all)", Type.TEXT, false), new Field("elementTo", "Cost elements to (inclusive)", Type.TEXT, false)), "reportvariant"),
                new RefKind("co", ALLOC_SEQUENCE, "Allocation sequence (the cycles of a period-end allocation in the order they must run; code = your sequence id)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("cycles", "Allocation cycle numbers in running order, separated by commas (for example ACY-0000001,ACY-0000002)", Type.TEXT, true)), "allocsequence"));
    }
}
