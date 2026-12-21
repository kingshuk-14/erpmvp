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
 * Wave W2 CRM: CRM-008 marketing consent and data-subject export and erasure, CRM-011 lead intake (web form definitions, e-mail to lead, duplicate check), CRM-036 replies from templates, CRM-039 time and cost on tickets with
 * billing to Sales, CRM-030 target groups and mailings with opt-out. Every switch defaults to off; with all of them off a record, a list and a report behave as in wave W1.
 */
public final class CrmW2 {
    private CrmW2() {}

    public static final String TARGET_GROUP = "TARGET_GROUP", MAILING = "MAILING", TICKET_TIME = "TICKET_TIME", WEB_FORM = "WEB_FORM", SERVICE_RATE = "SERVICE_RATE";
    public static final String[] CONSENT = {"UNKNOWN", "OPT_IN", "OPT_OUT"};
    public static final String[] AUDIENCES = {"LEADS", "CONTACTS", "BOTH"};
    public static final String[] CHANNELS = {"EMAIL", "SMS", "WHATSAPP"};

    public static final String CFG_CONSENT = "crm.consent.enabled", CFG_CONSENT_SOURCE = "crm.consent.source_required", CFG_ERASE = "crm.subject.erase_enabled", CFG_INTAKE = "crm.intake.enabled", CFG_INTAKE_SOURCE = "crm.intake.default_source",
            CFG_MAILING = "crm.mailing.enabled", CFG_MAILING_FOOTER = "crm.mailing.footer", CFG_MAILING_MAX = "crm.mailing.max_recipients", CFG_GROUP_MAX = "crm.targetgroup.max_members", CFG_TIME = "crm.tickettime.enabled",
            CFG_TIME_ENTITLEMENT = "crm.tickettime.respect_entitlement", CFG_TEMPLATE_REPLY = "crm.ticket.template_reply_enabled";

    public static final String P_SUBJECT_EXPORT = "crm.subject.export", P_SUBJECT_ERASE = "crm.subject.erase", P_OPTOUT = "crm.consent.optout", P_INTAKE = "crm.lead.intake", P_TIME_BILL = "crm.tickettime.bill", P_TIME_READ = "crm.tickettime.report",
            P_GROUP_REFRESH = "crm.target_group.refresh", P_MAILING_SEND = "crm.mailing.send", P_TEMPLATE_REPLY = "crm.ticket.template_reply", P_FILES = "crm.files.upload", P_FILES_READ = "crm.files.read";
    public static final String CFG_FILES = "crm.files.enabled", CFG_FILES_MAX = "crm.files.max_bytes", CFG_FILES_TYPES = "crm.files.content_types";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_SUBJECT_EXPORT, "Export everything held about one person (lead, contacts, touches) for a data-subject request"),
                new PermissionDef(P_SUBJECT_ERASE, "Erase the personal data of one person from leads and contacts (only while crm.subject.erase_enabled is on)"),
                new PermissionDef(P_OPTOUT, "Record an opt-out of a person from marketing messages"),
                new PermissionDef(P_INTAKE, "Create leads through the intake interface (web form, webhook, e-mail to lead)"),
                new PermissionDef(P_TIME_BILL, "Bill approved ticket time to the customer as a draft service invoice in Sales"),
                new PermissionDef(P_TIME_READ, "View time and cost recorded on tickets"),
                new PermissionDef(P_TEMPLATE_REPLY, "Reply to a ticket from a canned response"), new PermissionDef(P_FILES, "Attach a file to a ticket, lead, opportunity or quotation"), new PermissionDef(P_FILES_READ, "List the files attached to a CRM document"));
    }

    public static List<Field> consentFields() {
        return List.of(Field.enumOf("consent", "Marketing consent (CRM-008); blank = unknown", false, CONSENT), new Field("consentAt", "Date the consent last changed (set by the system)", Type.DATE, false),
                new Field("consentSource", "Where the consent was given (form, event, e-mail ...); required for OPT_IN while crm.consent.source_required is on", Type.TEXT, false),
                new Field("consentChannels", "Channels consented to, comma separated (EMAIL, SMS, WHATSAPP); blank = all", Type.TEXT, false), new Field("erasedAt", "Erased on (set by the system)", Type.TEXT, false));
    }

    public static List<Field> leadFields() {
        return List.of(new Field("intakeForm", "Web form it came in through (set by the system)", Type.TEXT, false), new Field("intakeCount", "Times the same person asked again (set by the system)", Type.NUMBER, false));
    }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of(MODULE, TARGET_GROUP, "Target group (campaign segment)").prefix("TG").statuses("DRAFT", "ACTIVE", "ARCHIVED").initial("DRAFT").editable("DRAFT", "ACTIVE").company(null).date(null).currency(null)
                        .field(new Field("name", "Name", Type.TEXT, true)).field(Field.enumOf("audience", "Who it is made from", true, AUDIENCES)).field(Field.enumOf("channel", "Channel (the consent checked)", true, CHANNELS))
                        .field(Field.ref("industry", "Industry (blank = any)", false, CrmW1.INDUSTRY)).field(Field.ref("territory", "Territory (blank = any)", false, CrmW1.TERRITORY)).field(new Field("country", "Country (two letters, blank = any)", Type.TEXT, false))
                        .field(new Field("region", "State or region (blank = any)", Type.TEXT, false)).field(Field.enumOf("source", "Lead source (blank = any)", false, CrmDocTypes.SOURCES)).field(new Field("customer", "Only the contacts of this customer (blank = any)", Type.PARTNER, false))
                        .field(Field.doc("campaign", "Campaign it serves", false, CrmDocTypes.CAMPAIGN)).field(new Field("memberCount", "Members after the last refresh (set by the system)", Type.NUMBER, false)).field(new Field("excludedCount", "People left out for lack of consent (set by the system)", Type.NUMBER, false))
                        .field(new Field("refreshedAt", "Last refreshed (set by the system)", Type.TEXT, false))
                        .transition(new Transition("activate", "Activate", List.of("DRAFT"), "ACTIVE", P_GROUP_REFRESH)).transition(new Transition("refresh", "Resolve the members now", List.of("DRAFT", "ACTIVE"), null, P_GROUP_REFRESH))
                        .transition(new Transition("archive", "Archive", List.of("DRAFT", "ACTIVE"), "ARCHIVED", P_GROUP_REFRESH)).build(),
                DocType.of(MODULE, MAILING, "Mailing to a target group").prefix("ML").statuses("DRAFT", "SENT", "CANCELLED").initial("DRAFT").editable("DRAFT").company(null).date("sentOn").currency(null)
                        .field(Field.doc("targetGroup", "Target group", true, TARGET_GROUP)).field(Field.doc("campaign", "Campaign (a touch is recorded on it for every person reached)", false, CrmDocTypes.CAMPAIGN)).field(new Field("subject", "Subject", Type.TEXT, true))
                        .field(new Field("body", "Text; {name} is replaced by the person's name", Type.TEXTAREA, true)).field(new Field("sentOn", "Sent on (set by the system)", Type.DATE, false)).field(new Field("recipients", "People addressed (set by the system)", Type.NUMBER, false))
                        .field(new Field("delivered", "Messages accepted by the mail channel (set by the system)", Type.NUMBER, false)).field(new Field("suppressed", "Left out: opted out or no consent at send time (set by the system)", Type.NUMBER, false)).field(new Field("failed", "Not sent (set by the system)", Type.NUMBER, false))
                        .transition(new Transition("send", "Send now", List.of("DRAFT"), "SENT", P_MAILING_SEND)).transition(new Transition("cancel", "Cancel", List.of("DRAFT"), "CANCELLED", P_MAILING_SEND)).build(),
                DocType.of(MODULE, TICKET_TIME, "Time and cost on a ticket").prefix("TT").statuses("LOGGED", "APPROVED", "BILLED", "WRITTEN_OFF").initial("LOGGED").editable("LOGGED").company(null).date("workDate").currency("currency").partner("customer", "CUSTOMER").amount("amount")
                        .field(Field.doc("ticket", "Service ticket", true, CrmDocTypes.TICKET)).field(new Field("customer", "Customer (from the ticket)", Type.PARTNER, false)).field(new Field("workDate", "Date worked", Type.DATE, true)).field(new Field("minutes", "Minutes worked", Type.NUMBER, true))
                        .field(new Field("agent", "Agent (user name; blank = the person who records it)", Type.TEXT, false)).field(Field.ref("rate", "Service rate (the role or level worked at)", false, SERVICE_RATE)).field(new Field("billable", "Billable to the customer", Type.BOOL, false))
                        .field(new Field("description", "What was done", Type.TEXT, false)).field(new Field("currency", "Currency of the rate (set by the system)", Type.CURRENCY, false)).field(new Field("ratePerHour", "Rate per hour in minor units (set by the system)", Type.MONEY, false))
                        .field(new Field("coveredMinutes", "Minutes covered by the entitlement (set at approval)", Type.NUMBER, false)).field(new Field("billableMinutes", "Minutes billed (set at approval)", Type.NUMBER, false)).field(new Field("amount", "Amount to bill in minor units (set at approval)", Type.MONEY, false))
                        .field(new Field("invoice", "Draft service invoice (set when billed)", Type.TEXT, false))
                        .transition(new Transition("approve", "Approve for billing", List.of("LOGGED"), "APPROVED", "crm.tickettime.approve")).transition(new Transition("write_off", "Write off (not billed)", List.of("LOGGED", "APPROVED"), "WRITTEN_OFF", "crm.tickettime.approve", false, List.of(new Field("reason", "Reason", Type.TEXT, true)))).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(
                new RefKind(MODULE, WEB_FORM, "Web forms (CRM-011): the defaults of a lead that comes in through the intake interface with this form code. None ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), Field.enumOf("source", "Lead source", false, CrmDocTypes.SOURCES), Field.doc("campaign", "Campaign", false, CrmDocTypes.CAMPAIGN), new Field("owner", "Owner (user name; blank = the territory rules or the caller)", Type.TEXT, false),
                                Field.ref("industry", "Industry", false, CrmW1.INDUSTRY), new Field("consentRequired", "The request must carry the visitor's consent", Type.BOOL, false), new Field("consentSource", "Consent wording or form version recorded with the lead", Type.TEXT, false)), "webform"),
                new RefKind(MODULE, SERVICE_RATE, "Service rates (CRM-039): the hourly rate of a role or level for ticket time; a rate for one customer beats the general one. None ship",
                        List.of(new Field("name", "Role or level", Type.TEXT, true), new Field("currency", "Currency", Type.CURRENCY, true), new Field("ratePerHour", "Rate per hour (minor units)", Type.MONEY, true), new Field("customer", "Only for this customer (blank = everyone)", Type.PARTNER, false),
                                new Field("validFrom", "Valid from", Type.DATE, false), new Field("validTo", "Valid until", Type.DATE, false)), "servicerate"));
    }
}
