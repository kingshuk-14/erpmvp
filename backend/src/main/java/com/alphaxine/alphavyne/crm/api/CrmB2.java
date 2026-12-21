package com.alphaxine.alphavyne.crm.api;

import static com.alphaxine.alphavyne.crm.api.CrmDocTypes.MODULE;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import com.alphaxine.alphavyne.platform.security.PermissionDef;
import java.util.List;

/**
 * Wave B2 CRM: CRM-019 competitors and loss reasons with win/loss analysis, CRM-018 opportunity team and sales credit split, CRM-035 ticket classification, CRM-040 customer satisfaction survey, CRM-047 record-level
 * visibility (own, team, all) and CRM-051 field history of leads, opportunities and tickets. Every switch defaults to off; with all of them off a record, a list and a report behave exactly as before.
 */
public final class CrmB2 {
    private CrmB2() {}

    public static final String COMPETITOR = "COMPETITOR", LOSS_REASON = "LOSS_REASON", TICKET_CATEGORY = "TICKET_CATEGORY", OPP_TEAM = "OPPTEAM", CSAT = "CSAT";
    public static final String[] TEAM_ROLES = {"SALES_ENGINEER", "PRE_SALES", "DELIVERY_LEAD", "PARTNER", "OTHER"};
    public static final String[] TICKET_KINDS = {"INCIDENT", "REQUEST", "PROBLEM", "QUESTION"};

    public static final String CFG_WINLOSS = "crm.winloss.required", CFG_TEAM = "crm.opportunity.team_enabled", CFG_CLASSIFY = "crm.ticket.classification_required", CFG_CSAT = "crm.csat.enabled", CFG_RECORD_ACCESS = "crm.access.record_level",
            CFG_HISTORY = "crm.history.enabled", CFG_HISTORY_FIELDS = "crm.history.fields";

    public static final String P_WINLOSS_READ = "crm.winloss.read", P_CREDIT_READ = "crm.salescredit.read", P_TICKET_ANALYSIS = "crm.ticketanalysis.read", P_CSAT_READ = "crm.csatreport.read", P_ACCESS_ALL = "crm.access.all", P_HISTORY_READ = "crm.history.read";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_WINLOSS_READ, "View the win/loss analysis by reason and competitor"),
                new PermissionDef(P_CREDIT_READ, "View the sales credit of won opportunities by team member"),
                new PermissionDef(P_TICKET_ANALYSIS, "View tickets by category, kind and root cause"),
                new PermissionDef(P_CSAT_READ, "View the customer satisfaction results"),
                new PermissionDef(P_ACCESS_ALL, "See every lead, opportunity and ticket although record-level visibility is on (managers, administrators)"),
                new PermissionDef(P_HISTORY_READ, "View the field history of a lead, opportunity or ticket"));
    }

    public static List<Field> opportunityFields() {
        return List.of(Field.ref("competitor", "Main competitor (CRM-019)", false, COMPETITOR), Field.ref("lossReasonCode", "Loss reason (set when the opportunity is lost)", false, LOSS_REASON));
    }

    public static List<Field> lostParams() {
        return List.of(Field.ref("lossReasonCode", "Loss reason (required while crm.winloss.required is on)", false, LOSS_REASON), Field.ref("competitor", "Competitor that won (optional)", false, COMPETITOR));
    }

    public static List<Field> ticketFields() {
        return List.of(Field.ref("category", "Category (CRM-035)", false, TICKET_CATEGORY), Field.ref("subCategory", "Sub-category (a child of the category)", false, TICKET_CATEGORY), Field.enumOf("ticketKind", "Incident, request, problem or question", false, TICKET_KINDS),
                new Field("product", "Product or asset concerned", Type.TEXT, false), new Field("rootCause", "Root cause (set when resolved)", Type.TEXT, false), Field.doc("relatedTicket", "Related or parent ticket (problem record)", false, CrmDocTypes.TICKET));
    }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of(MODULE, OPP_TEAM, "Opportunity team member").prefix("OT").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null)
                        .field(Field.doc("opportunity", "Opportunity", true, CrmDocTypes.OPPORTUNITY)).field(new Field("user", "User name", Type.TEXT, true)).field(Field.enumOf("role", "Role on the deal", true, TEAM_ROLES))
                        .field(new Field("splitBp", "Share of the sales credit in basis points (0 = no credit); the shares of the team must not exceed 10000, the owner keeps the rest", Type.NUMBER, true))
                        .transition(new Transition("end", "End the membership", List.of("ACTIVE"), "ENDED", "crm.oppteam.end")).build(),
                DocType.of(MODULE, CSAT, "Customer satisfaction survey result").prefix("CS").statuses("RECORDED").initial("RECORDED").editable().company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                        .field(Field.doc("ticket", "Ticket", true, CrmDocTypes.TICKET)).field(new Field("customer", "Customer account", Type.PARTNER, false)).field(new Field("score", "Score 1 (very dissatisfied) to 5 (very satisfied)", Type.NUMBER, true))
                        .field(new Field("comment", "Comment", Type.TEXT, false)).field(Field.enumOf("channel", "How it was collected", false, "EMAIL", "PORTAL", "PHONE", "OTHER")).field(CrmW1.csatFields().get(0)).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, COMPETITOR, "Competitors (CRM-019): the name and a note; named on an opportunity and when it is lost. None ship", List.of(new Field("name", "Name", Type.TEXT, true), new Field("note", "Strengths, weaknesses, how we beat them", Type.TEXT, false)), "competitor"),
                new RefKind(MODULE, LOSS_REASON, "Loss reasons (CRM-019): why an opportunity was lost, with a group for analysis. Used when crm.winloss.required is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("reasonGroup", "Group", true, "PRICE", "FIT", "COMPETITOR", "NO_DECISION", "TIMING", "OTHER")), "lossreason"),
                new RefKind(MODULE, TICKET_CATEGORY, "Ticket categories and sub-categories (CRM-035): a sub-category names its parent category. Required at resolution while crm.ticket.classification_required is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("parent", "Parent category (blank = a top-level category)", Type.TEXT, false)), "ticketcategory"));
    }
}
