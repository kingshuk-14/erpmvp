package com.alphaxine.alphavyne.crm.api;

import static com.alphaxine.alphavyne.crm.api.CrmDocTypes.MODULE;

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
 * Wave A1 additions of CRM (CRM-002, 003, 009, 014, 020, 032, 033, 034, 044, 049): the account lifecycle, owners and account teams, administrator-defined custom fields and picklists, quotes with versions and
 * approval, business-hours SLAs with pause, entitlements, ticket queues and escalation, contract renewals and CSV import.
 */
public final class CrmA1Types {
    private CrmA1Types() {}

    public static final String ACCOUNT = "ACCOUNT", ACCOUNT_TEAM = "ACCOUNT_TEAM", ENTITLEMENT = "ENTITLEMENT", QUOTE = "QUOTE";
    public static final String QUEUE = "TICKET_QUEUE", CALENDAR = "BUSINESS_CALENDAR", CUSTOM_FIELD = "CUSTOM_FIELD", PICKLIST = "PICKLIST";
    public static final String[] TEAM_ROLES = {"OWNER", "SALES", "PRE_SALES", "SUPPORT", "SPECIALIST"};
    public static final String[] CUSTOM_TYPES = {"TEXT", "NUMBER", "DATE", "BOOL", "PICKLIST"};
    public static final String P_REASSIGN = "crm.owner.reassign", P_TKT_ASSIGN = "crm.ticket.assign", P_SLA_SWEEP = "crm.sla.sweep", P_RENEWAL_READ = "crm.renewal.read", P_RENEWAL_RUN = "crm.renewal.generate",
            P_MASS_UPDATE = "crm.record.mass_update", P_EXPORT = "crm.record.export", P_ACCOUNT_BECOME = "crm.account.promote", P_QUOTE_SEND = "crm.quote.send", P_QUOTE_DECIDE = "crm.quote.decide", P_QUOTE_HANDOFF = "crm.quote.handoff",
            P_IMPORT_LEAD = "crm.lead.import", P_IMPORT_CONTACT = "crm.contact.import", P_IMPORT_OPP = "crm.opportunity.import", P_ENT_CANCEL = "crm.entitlement.cancel", P_TEAM_END = "crm.account_team.end", P_WORKLOAD = "crm.ticket.workload";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_SLA_SWEEP, "Run the SLA sweep (publishes at-risk and breach events and escalates tickets)"), new PermissionDef(P_RENEWAL_READ, "View contracts and subscriptions that are due for renewal"),
                new PermissionDef(P_RENEWAL_RUN, "Create renewal opportunities and tasks from expiring contracts and subscriptions"), new PermissionDef(P_MASS_UPDATE, "Change the owner, stage or source of many CRM records at once"),
                new PermissionDef(P_EXPORT, "Export leads, contacts, opportunities and tickets as CSV"), new PermissionDef(P_QUOTE_HANDOFF, "Create the sales document from an accepted quote"),
                new PermissionDef(P_IMPORT_LEAD, "Import leads (data migration)"), new PermissionDef(P_IMPORT_CONTACT, "Import contacts (data migration)"), new PermissionDef(P_IMPORT_OPP, "Import opportunities (data migration)"),
                new PermissionDef(P_WORKLOAD, "View ticket workload per agent and queue"));
    }

    private static Field owner() { return new Field("owner", "Owner (user name; blank = the person who creates it)", Type.TEXT, false); }

    public static List<Field> ownerField() { return List.of(owner()); }

    public static List<Field> ticketFields() {
        return List.of(owner(), new Field("assignee", "Assigned agent (user name)", Type.TEXT, false), Field.ref("queue", "Queue (auto-routing and escalation)", false, QUEUE), new Field("entitlement", "Entitlement (set by the system)", Type.TEXT, false),
                new Field("escalationLevel", "Escalation level (set by the system)", Type.NUMBER, false));
    }

    public static List<DocType> docTypes() {
        DocType account = DocType.of(MODULE, ACCOUNT, "Account (lifecycle)").prefix("AC").statuses("PROSPECT", "CUSTOMER", "INACTIVE").initial("PROSPECT").editable("PROSPECT", "CUSTOMER").company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                .field(new Field("customer", "Business partner (customer)", Type.PARTNER, true)).field(owner()).field(Field.doc("lead", "Originating lead", false, CrmDocTypes.LEAD)).field(new Field("segment", "Segment or tier (free text, for reports)", Type.TEXT, false)).field(new Field("firstOrderOn", "First order on (set by the system)", Type.DATE, false))
                .transition(new Transition("become_customer", "Mark as customer (first order)", List.of("PROSPECT"), "CUSTOMER", P_ACCOUNT_BECOME)).transition(new Transition("deactivate", "Deactivate", List.of("PROSPECT", "CUSTOMER"), "INACTIVE", P_ACCOUNT_BECOME))
                .transition(new Transition("reactivate", "Reactivate", List.of("INACTIVE"), "PROSPECT", P_ACCOUNT_BECOME)).build();
        for (Field f : CrmW1.accountFields()) account = account.withField(f);
        DocType team = DocType.of(MODULE, ACCOUNT_TEAM, "Account team member").prefix("AT").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                .field(new Field("customer", "Customer account", Type.PARTNER, true)).field(new Field("user", "User name", Type.TEXT, true)).field(Field.enumOf("role", "Role in the team", true, TEAM_ROLES))
                .transition(new Transition("end", "End the membership", List.of("ACTIVE"), "ENDED", P_TEAM_END)).build();
        DocType ent = DocType.of(MODULE, ENTITLEMENT, "Entitlement (service coverage)").prefix("EN").statuses("ACTIVE", "CANCELLED").initial("ACTIVE").editable("ACTIVE").company(null).date("validFrom").currency(null).partner("customer", "CUSTOMER")
                .field(new Field("customer", "Customer account", Type.PARTNER, true)).field(new Field("contract", "Service contract or subscription number in Sales (reference)", Type.TEXT, false)).field(Field.ref("slaPolicy", "SLA policy this coverage gives (overrides the policy by priority)", false, CrmDocTypes.SLA_POLICY))
                .field(new Field("validFrom", "Covered from", Type.DATE, true)).field(new Field("validTo", "Covered until", Type.DATE, true)).field(new Field("hoursBucketMinutes", "Support minutes included (blank = unlimited)", Type.NUMBER, false)).field(new Field("minutesUsed", "Minutes used (set by the system)", Type.NUMBER, false))
                .transition(new Transition("cancel", "Cancel the coverage", List.of("ACTIVE"), "CANCELLED", P_ENT_CANCEL, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build();
        DocType quote = DocType.of(MODULE, QUOTE, "Quote (version of an opportunity offer)").prefix("QT").statuses("DRAFT", "SENT", "ACCEPTED", "REJECTED", "SUPERSEDED").initial("DRAFT").editable("DRAFT").company(null).date("validUntil").currency("currency").partner("customer", "CUSTOMER").amount("totalNet")
                .field(Field.doc("opportunity", "Opportunity", true, CrmDocTypes.OPPORTUNITY)).field(new Field("customer", "Customer account (from the opportunity)", Type.PARTNER, false)).field(new Field("currency", "Currency (from the opportunity)", Type.CURRENCY, false))
                .field(new Field("version", "Version (set by the system)", Type.NUMBER, false)).field(new Field("validUntil", "Valid until", Type.DATE, false)).field(new Field("discountBp", "Discount on the whole quote in basis points (above the configured limit the quote needs approval to be sent)", Type.NUMBER, false))
                .field(new Field("terms", "Terms and conditions", Type.TEXTAREA, false)).field(new Field("totalNet", "Net total after discount (set by the system)", Type.MONEY, false)).field(new Field("acceptedBy", "Accepted by (set when accepted)", Type.TEXT, false))
                .line(new Field("description", "Description", Type.TEXT, false)).line(new Field("material", "Material (optional)", Type.MATERIAL, false)).line(new Field("qty", "Quantity", Type.QTY, true)).line(new Field("uom", "Unit", Type.UOM, false)).line(new Field("unitPrice", "Unit price", Type.MONEY, true))
                .transition(new Transition("send", "Send to the customer", List.of("DRAFT"), "SENT", P_QUOTE_SEND)).transition(new Transition("accept", "Record the customer's acceptance", List.of("SENT"), "ACCEPTED", P_QUOTE_DECIDE, false, List.of(new Field("acceptedBy", "Accepted by (name)", Type.TEXT, true), new Field("reference", "Customer's reference (PO, signed copy)", Type.TEXT, false))))
                .transition(new Transition("reject", "Record the customer's rejection", List.of("SENT"), "REJECTED", P_QUOTE_DECIDE, false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).transition(new Transition("supersede", "Replace by a new version", List.of("DRAFT", "SENT", "REJECTED"), "SUPERSEDED", P_QUOTE_SEND)).build();
        for (Field f : CrmW1.quoteFields()) quote = quote.withField(f);
        return List.of(account, team, ent, quote);
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, QUEUE, "Ticket queues (members, auto-routing and who a ticket is escalated to)",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("members", "Members (user names, comma separated)", Type.TEXT, false), Field.enumOf("strategy", "Routing: MANUAL leaves it unassigned, LEAST_LOADED gives it to the member with the fewest open tickets", true, "MANUAL", "LEAST_LOADED"),
                                new Field("escalateTo", "Escalation target (user name)", Type.TEXT, false)), "ticketqueue"),
                new RefKind(MODULE, CALENDAR, "Business-hours calendars for SLA policies (working days, hours and holidays); the product ships none",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("workdays", "Days worked, for example MON,TUE,WED,THU,FRI", Type.TEXT, true), new Field("startTime", "Day starts (HH:mm)", Type.TEXT, true), new Field("endTime", "Day ends (HH:mm)", Type.TEXT, true),
                                new Field("zone", "Time zone (for example Asia/Kolkata)", Type.TEXT, true), new Field("holidays", "Holidays as dates (YYYY-MM-DD), comma or line separated; maintained by you", Type.TEXTAREA, false)), "businesscalendar"),
                new RefKind(MODULE, PICKLIST, "Picklists (the values a custom field of type PICKLIST offers)", List.of(new Field("name", "Name", Type.TEXT, true), new Field("values", "Values, one per line", Type.TEXTAREA, true)), "picklist"),
                new RefKind(MODULE, CUSTOM_FIELD, "Custom fields on documents (added without a code change; stored under the document's custom values)",
                        List.of(new Field("name", "Label", Type.TEXT, true), new Field("module", "Module of the document (crm, sd, mm, ps...)", Type.TEXT, true), new Field("docKind", "Document type (for example LEAD, OPPORTUNITY, TICKET, ORDER)", Type.TEXT, true), Field.enumOf("fieldType", "Type", true, CUSTOM_TYPES),
                                new Field("required", "Required", Type.BOOL, false), Field.ref("picklist", "Picklist (type PICKLIST)", false, PICKLIST), new Field("section", "Section heading on the form", Type.TEXT, false), new Field("sequence", "Order on the form", Type.NUMBER, false)), "customfield"));
    }

    public static List<RefSeed> demoReferenceData() {
        return List.of(new RefSeed(QUEUE, "SUPPORT-L1", Map.of("name", "Support level 1 (demo)", "strategy", "MANUAL")), new RefSeed(PICKLIST, "INDUSTRY", Map.of("name", "Industry (demo)", "values", "Healthcare\nEducation\nManufacturing\nServices")));
    }
}
