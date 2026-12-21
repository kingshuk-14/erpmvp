package com.alphaxine.alphavyne.crm.api;

import com.alphaxine.alphavyne.platform.records.api.DocType;
import com.alphaxine.alphavyne.platform.records.api.DocType.Field;
import com.alphaxine.alphavyne.platform.records.api.DocType.Transition;
import com.alphaxine.alphavyne.platform.records.api.DocType.Type;
import com.alphaxine.alphavyne.platform.records.api.DocTypeProvider;
import com.alphaxine.alphavyne.platform.records.api.RefKind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** CRM documents: leads, contacts, opportunities with configurable pipeline stages, activities, service tickets with SLA policies and campaigns (CRM-001..006). */
@Component
public class CrmDocTypes implements DocTypeProvider {
    public static final String MODULE = "crm";
    public static final String LEAD = "LEAD", CONTACT = "CONTACT", OPPORTUNITY = "OPPORTUNITY", ACTIVITY = "ACTIVITY", TICKET = "TICKET", CAMPAIGN = "CAMPAIGN", TICKETMSG = "TICKETMSG", ACCOUNT_LINK = "ACCOUNT_LINK", TOUCH = "TOUCH";
    public static final String[] RELATIONS = {"SUBSIDIARY", "BRANCH", "DIVISION", "DEALER", "OTHER"};
    public static final String[] TOUCH_TYPES = {"EMAIL", "EVENT", "WEBINAR", "AD", "CALL", "OTHER"};
    public static final String[] ATTRIBUTION_MODELS = {"FIRST", "LAST", "LINEAR"};
    public static final String P_LINK_END = "crm.account_link.end";
    public static final String PIPELINE_STAGE = "PIPELINE_STAGE", SLA_POLICY = "SLA_POLICY", QUEUE_REF = "TICKET_QUEUE";
    public static final String[] SOURCES = {"WEB", "REFERRAL", "EVENT", "CAMPAIGN", "COLD", "OTHER"};
    public static final String[] PRIORITIES = {"LOW", "MEDIUM", "HIGH", "CRITICAL"};
    public static final String[] ACTIVITY_TYPES = {"CALL", "MEETING", "EMAIL", "TASK"};
    public static final String QUOTA = "QUOTA";
    public static final String[] FORECAST_CATEGORIES = {"PIPELINE", "BEST_CASE", "COMMIT", "OMITTED"};
    public static final String[] RELATED = {"LEAD", "OPPORTUNITY", "TICKET", "CUSTOMER", "CAMPAIGN"};
    public static final String P_LEAD_QUALIFY = "crm.lead.qualify", P_LEAD_CONVERT = "crm.lead.convert", P_OPP_STAGE = "crm.opportunity.stage", P_OPP_CLOSE = "crm.opportunity.close", P_OPP_HANDOFF = "crm.opportunity.handoff",
            P_ACT_COMPLETE = "crm.activity.complete", P_TKT_WORK = "crm.ticket.work", P_TKT_CLOSE = "crm.ticket.close", P_CMP_RUN = "crm.campaign.run", P_CONTACT_STATE = "crm.contact.update";

    @Override
    public List<DocType> docTypes() {
        DocType lead = DocType.of(MODULE, LEAD, "Lead").prefix("LD").statuses("NEW", "QUALIFIED", "CONVERTED", "DISQUALIFIED").initial("NEW").editable("NEW", "QUALIFIED").company(null).date(null).currency(null)
                .field(new Field("name", "Contact name", Type.TEXT, true)).field(new Field("organisation", "Organisation", Type.TEXT, false)).field(new Field("email", "Email", Type.TEXT, false)).field(new Field("phone", "Phone", Type.TEXT, false))
                .field(Field.enumOf("source", "Source", true, SOURCES)).field(Field.doc("campaign", "Campaign", false, CAMPAIGN)).field(new Field("estimatedValue", "Estimated deal value (minor units)", Type.MONEY, false))
                .field(new Field("note", "Note", Type.TEXTAREA, false)).field(new Field("owner", "Owner (user name; blank = the person who creates it)", Type.TEXT, false))
                .transition(new Transition("reassign", "Reassign the owner", List.of("NEW", "QUALIFIED"), null, CrmA1Types.P_REASSIGN, false, List.of(new Field("owner", "New owner (user name)", Type.TEXT, true), new Field("reason", "Reason", Type.TEXT, false))))
                .transition(new Transition("qualify", "Qualify", List.of("NEW"), "QUALIFIED", P_LEAD_QUALIFY))
                .transition(new Transition("disqualify", "Disqualify", List.of("NEW", "QUALIFIED"), "DISQUALIFIED", P_LEAD_QUALIFY, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("convert", "Mark converted", List.of("NEW", "QUALIFIED"), "CONVERTED", P_LEAD_CONVERT, false, List.of(Field.doc("opportunity", "Opportunity", true, OPPORTUNITY)))).build();
        DocType contact = DocType.of(MODULE, CONTACT, "Contact").prefix("CT").statuses("ACTIVE", "INACTIVE").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                .field(new Field("name", "Name", Type.TEXT, true)).field(new Field("customer", "Customer account", Type.PARTNER, false)).field(new Field("role", "Role / title", Type.TEXT, false))
                .field(new Field("email", "Email", Type.TEXT, false)).field(new Field("phone", "Phone", Type.TEXT, false)).field(Field.doc("lead", "Originating lead", false, LEAD))
                .transition(new Transition("deactivate", "Deactivate", List.of("ACTIVE"), "INACTIVE", P_CONTACT_STATE)).transition(new Transition("activate", "Activate", List.of("INACTIVE"), "ACTIVE", P_CONTACT_STATE)).build();
        DocType opp = DocType.of(MODULE, OPPORTUNITY, "Opportunity").optionalLines().prefix("OP").statuses("OPEN", "WON", "LOST").initial("OPEN").editable("OPEN").company(null).date("expectedClose").partner("customer", "CUSTOMER")
                .field(new Field("name", "Opportunity", Type.TEXT, true)).field(new Field("customer", "Customer account", Type.PARTNER, false)).field(Field.doc("lead", "Originating lead", false, LEAD))
                .field(Field.ref("stage", "Pipeline stage", true, PIPELINE_STAGE)).field(new Field("expectedClose", "Expected close date", Type.DATE, false)).field(new Field("currency", "Currency", Type.CURRENCY, true))
                .field(new Field("estimatedValue", "Estimated value when there are no lines (minor units)", Type.MONEY, false)).field(Field.enumOf("forecastCategory", "Forecast category (blank = from the stage probability)", false, FORECAST_CATEGORIES)).field(new Field("note", "Note", Type.TEXTAREA, false))
                .line(new Field("material", "Material", Type.MATERIAL, true)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, true)).line(new Field("unitPrice", "Expected unit price", Type.MONEY, true))
                .field(new Field("owner", "Owner (user name; blank = the person who creates it)", Type.TEXT, false)).field(new Field("renewalOf", "Renewal of this contract or subscription (set by the renewal run)", Type.TEXT, false))
                .transition(new Transition("reassign", "Reassign the owner", List.of("OPEN", "WON"), null, CrmA1Types.P_REASSIGN, false, List.of(new Field("owner", "New owner (user name)", Type.TEXT, true), new Field("reason", "Reason", Type.TEXT, false))))
                .transition(new Transition("set_stage", "Move to stage", List.of("OPEN"), "OPEN", P_OPP_STAGE, false, List.of(Field.ref("stage", "Pipeline stage", true, PIPELINE_STAGE))))
                .transition(new Transition("win", "Mark won", List.of("OPEN"), "WON", P_OPP_CLOSE))
                .transition(new Transition("lose", "Mark lost", List.of("OPEN"), "LOST", P_OPP_CLOSE, false, java.util.stream.Stream.concat(List.of(new Field("reason", "Reason lost", Type.TEXT, true)).stream(), CrmB2.lostParams().stream()).toList()))
                .transition(new Transition("to_quotation", "Record sales hand-off", List.of("OPEN"), "OPEN", P_OPP_HANDOFF, false, List.of(new Field("salesDocument", "Sales document", Type.TEXT, true))))
                .transition(new Transition("to_order", "Record sales hand-off", List.of("WON"), "WON", P_OPP_HANDOFF, false, List.of(new Field("salesDocument", "Sales document", Type.TEXT, true)))).build();
        for (Field f : CrmB1Types.opportunityFields()) opp = opp.withField(f);
        for (Field f : CrmB2.opportunityFields()) opp = opp.withField(f);
        for (Field f : CrmB1Types.opportunityLineFields()) opp = opp.withLine(f);
        DocType act = DocType.of(MODULE, ACTIVITY, "Activity").prefix("AC").statuses("OPEN", "DONE", "CANCELLED").initial("OPEN").editable("OPEN").company(null).date("dueDate").currency(null)
                .field(Field.enumOf("type", "Type", true, ACTIVITY_TYPES)).field(new Field("subject", "Subject", Type.TEXT, true)).field(Field.enumOf("relatedKind", "Related to", true, RELATED))
                .field(new Field("relatedNumber", "Related number", Type.TEXT, true)).field(new Field("dueDate", "Due date", Type.DATE, false)).field(new Field("note", "Note", Type.TEXTAREA, false))
                .transition(new Transition("complete", "Complete", List.of("OPEN"), "DONE", P_ACT_COMPLETE, false, List.of(new Field("outcome", "Outcome", Type.TEXT, false))))
                .transition(new Transition("cancel", "Cancel", List.of("OPEN"), "CANCELLED", P_ACT_COMPLETE)).build();
        DocType tkt = DocType.of(MODULE, TICKET, "Service ticket").prefix("TK").statuses("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER", "RESOLVED", "CLOSED").initial("OPEN").editable("OPEN").company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                .field(new Field("subject", "Subject", Type.TEXT, true)).field(new Field("customer", "Customer account", Type.PARTNER, true)).field(Field.enumOf("priority", "Priority", true, PRIORITIES))
                .field(Field.ref("slaPolicy", "SLA policy (blank = the policy for the priority)", false, SLA_POLICY)).field(new Field("description", "Description", Type.TEXTAREA, false))
                .field(Field.enumOf("channel", "Channel (set by the system for tickets raised in the customer portal)", false, "INTERNAL", "PORTAL")).field(new Field("raisedBy", "Raised by (portal login)", Type.TEXT, false))
                .transition(new Transition("start", "Start work (first response)", List.of("OPEN"), "IN_PROGRESS", P_TKT_WORK))
                .transition(new Transition("resolve", "Resolve", List.of("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER"), "RESOLVED", P_TKT_WORK, false, List.of(new Field("resolution", "Resolution", Type.TEXT, true), new Field("minutesSpent", "Support minutes spent (charged to the entitlement's hours bucket)", Type.NUMBER, false))))
                .transition(new Transition("wait", "Waiting for the customer (the SLA clock pauses)", List.of("OPEN", "IN_PROGRESS"), "WAITING_CUSTOMER", P_TKT_WORK)).transition(new Transition("resume", "Customer replied (the SLA clock resumes)", List.of("WAITING_CUSTOMER"), "IN_PROGRESS", P_TKT_WORK))
                .transition(new Transition("assign", "Assign to an agent or queue", List.of("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER"), null, CrmA1Types.P_TKT_ASSIGN, false, List.of(new Field("assignee", "Agent (user name)", Type.TEXT, false), Field.ref("queue", "Queue", false, QUEUE_REF))))
                .transition(new Transition("escalate", "Escalate to the queue's escalation target", List.of("OPEN", "IN_PROGRESS", "WAITING_CUSTOMER"), null, CrmA1Types.P_TKT_ASSIGN, false, List.of(new Field("reason", "Reason", Type.TEXT, true))))
                .transition(new Transition("reopen", "Reopen", List.of("RESOLVED"), "OPEN", P_TKT_WORK)).transition(new Transition("close", "Close", List.of("RESOLVED"), "CLOSED", P_TKT_CLOSE)).build();
        for (Field f : CrmA1Types.ticketFields()) tkt = tkt.withField(f);
        for (Field f : CrmB2.ticketFields()) tkt = tkt.withField(f);
        for (Field f : CrmW1.ticketFields()) tkt = tkt.withField(f);
        for (Field f : CrmW1.leadFields()) lead = lead.withField(f);
        for (Field f : CrmW1.ownerFields()) { contact = contact.withField(f); act = act.withField(f); }
        for (Field f : CrmW2.consentFields()) { lead = lead.withField(f); contact = contact.withField(f); }
        for (Field f : CrmW2.leadFields()) lead = lead.withField(f);
        DocType cmp = DocType.of(MODULE, CAMPAIGN, "Campaign").prefix("CM").statuses("PLANNED", "ACTIVE", "COMPLETED", "CANCELLED").initial("PLANNED").editable("PLANNED", "ACTIVE").company(null).date("startDate").currency(null)
                .field(new Field("name", "Campaign", Type.TEXT, true)).field(new Field("channel", "Channel", Type.TEXT, false)).field(new Field("startDate", "Start date", Type.DATE, false)).field(new Field("endDate", "End date", Type.DATE, false))
                .field(Field.doc("parentCampaign", "Parent campaign (programme this campaign belongs to; response rolls up)", false, CAMPAIGN)).field(new Field("budget", "Budget (minor units)", Type.MONEY, false))
                .transition(new Transition("launch", "Launch", List.of("PLANNED"), "ACTIVE", P_CMP_RUN)).transition(new Transition("complete", "Complete", List.of("ACTIVE"), "COMPLETED", P_CMP_RUN))
                .transition(new Transition("cancel", "Cancel", List.of("PLANNED", "ACTIVE"), "CANCELLED", P_CMP_RUN)).build();
        List<DocType> all = new java.util.ArrayList<>(List.of(lead, contact, opp, act, tkt, cmp));
        all.addAll(CrmExtTypes.docTypes());
        all.addAll(CrmA1Types.docTypes());
        all.addAll(CrmB2.docTypes());
        all.addAll(CrmW1.docTypes());
        all.addAll(CrmW2.docTypes());
        return all;
    }

    @Override
    public List<RefKind> refKinds() {
        List<RefKind> all = new java.util.ArrayList<>(baseRefKinds());
        all.addAll(CrmA1Types.refKinds());
        all.addAll(CrmB1Types.refKinds());
        all.addAll(CrmB2.refKinds());
        all.addAll(CrmW1.refKinds());
        all.addAll(CrmW2.refKinds());
        return all;
    }

    private List<RefKind> baseRefKinds() {
        return List.of(new RefKind(MODULE, QUOTA, "Sales quotas (target per owner and month; code is free, for example ALICE-2026-12)",
                        List.of(new Field("owner", "Owner (user name that creates the opportunities)", Type.TEXT, true), new Field("period", "Month (YYYY-MM)", Type.TEXT, true),
                                new Field("currency", "Currency", Type.CURRENCY, true), new Field("amount", "Quota (minor units)", Type.MONEY, true)), "quota"),
                new RefKind(MODULE, PIPELINE_STAGE, "Pipeline stages (sequence and win probability of an opportunity at the stage)",
                        java.util.stream.Stream.concat(List.of(new Field("name", "Name", Type.TEXT, true), new Field("sequence", "Sequence", Type.NUMBER, true), new Field("probabilityBp", "Win probability (basis points, 2500 = 25%)", Type.NUMBER, true)).stream(), CrmB1Types.stageFields().stream()).toList(), "pipelinestage"),
                new RefKind(MODULE, SLA_POLICY, "Service SLA policies (hours counted on the calendar clock, not business hours)",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("priority", "Applies to priority", true, PRIORITIES), new Field("responseHours", "First response within (hours)", Type.NUMBER, true),
                                new Field("resolveHours", "Resolution within (hours)", Type.NUMBER, true), Field.ref("calendar", "Business-hours calendar (blank = hours count on the calendar clock)", false, CrmA1Types.CALENDAR)), "slapolicy"));
    }

    @Override
    public List<RefSeed> demoReferenceData() {
        List<RefSeed> a1 = CrmA1Types.demoReferenceData();
        List<RefSeed> base = List.of(
                new RefSeed(PIPELINE_STAGE, "PROSPECTING", Map.of("name", "Prospecting (demo)", "sequence", 1L, "probabilityBp", 1000L)),
                new RefSeed(PIPELINE_STAGE, "QUALIFICATION", Map.of("name", "Qualification (demo)", "sequence", 2L, "probabilityBp", 2500L)),
                new RefSeed(PIPELINE_STAGE, "PROPOSAL", Map.of("name", "Proposal (demo)", "sequence", 3L, "probabilityBp", 5000L)),
                new RefSeed(PIPELINE_STAGE, "NEGOTIATION", Map.of("name", "Negotiation (demo)", "sequence", 4L, "probabilityBp", 7500L)),
                new RefSeed(SLA_POLICY, "SLA-CRITICAL", Map.of("name", "Critical (demo)", "priority", "CRITICAL", "responseHours", 1L, "resolveHours", 8L)),
                new RefSeed(SLA_POLICY, "SLA-HIGH", Map.of("name", "High (demo)", "priority", "HIGH", "responseHours", 4L, "resolveHours", 24L)),
                new RefSeed(SLA_POLICY, "SLA-MEDIUM", Map.of("name", "Medium (demo)", "priority", "MEDIUM", "responseHours", 8L, "resolveHours", 72L)),
                new RefSeed(SLA_POLICY, "SLA-LOW", Map.of("name", "Low (demo)", "priority", "LOW", "responseHours", 24L, "resolveHours", 120L)));
        List<RefSeed> all = new java.util.ArrayList<>(base);
        all.addAll(a1);
        return all;
    }
}
