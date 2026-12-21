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
 * Wave W1 CRM (CRM-001 account classification, CRM-004 contacts linked to several accounts, CRM-014 lead conversion creating the customer, CRM-024 territories, CRM-035 installed assets on tickets, CRM-038 knowledge base
 * and canned replies, CRM-040 NPS, CRM-048 automation rules, and the owner restriction on every record kind). Every switch defaults to off; with all of them off a record, a list and a report behave as in wave B2.
 */
public final class CrmW1 {
    private CrmW1() {}

    public static final String CONTACT_LINK = "CONTACT_LINK", KB_ARTICLE = "KB_ARTICLE", ASSET = "INSTALLED_ASSET";
    public static final String INDUSTRY = "INDUSTRY", TERRITORY = "TERRITORY", CANNED_REPLY = "CANNED_REPLY", AUTOMATION_RULE = "AUTOMATION_RULE";
    public static final String[] SIZE_BANDS = {"MICRO", "SMALL", "MEDIUM", "LARGE", "ENTERPRISE"};
    public static final String[] RULE_OBJECTS = {"LEAD", "OPPORTUNITY", "TICKET"};
    public static final String[] RULE_EVENTS = {"SAVE", "TRANSITION"};
    public static final String[] RULE_OPS = {"EQ", "NE", "GT", "GE", "LT", "LE", "CONTAINS", "BLANK", "NOT_BLANK"};
    public static final String[] RULE_ACTIONS = {"SET_FIELD", "CREATE_TASK", "NOTIFY", "BLOCK", "ROUTE_APPROVAL"};

    public static final String CFG_CREATE_ACCOUNT = "crm.lead.create_customer_enabled", CFG_TERRITORY = "crm.territory.enabled", CFG_AUTOMATION = "crm.automation.enabled", CFG_OWNER_ALL = "crm.owner.restrict_all_kinds",
            CFG_ASSET_REQUIRED = "crm.ticket.asset_must_match_customer", CFG_KB_SUGGEST = "crm.kb.suggest_limit", CFG_QUOTE_PAYMENT = "crm.quote.payment_terms", CFG_QUOTE_ACCEPTANCE = "crm.quote.acceptance_block", CFG_QUOTE_PREPARED = "crm.quote.show_prepared_by";

    public static final String P_CREATE_CUSTOMER = "crm.lead.create_customer", P_QUOTE_MAIL = "crm.quote.mail", P_KB_PUBLISH = "crm.kb.publish", P_KB_SEARCH = "crm.kb.search", P_LINK_END = "crm.contact_link.end", P_ASSET_RETIRE = "crm.asset.retire", P_AUTOMATION_OVERRIDE = "crm.automation.override",
            P_TERRITORY_REPORT = "crm.territory.report", P_IMPORT_CONTACT_LINK = "crm.contact_link.import", P_IMPORT_ASSET = "crm.asset.import", P_IMPORT_KB = "crm.kb.import";

    public static List<PermissionDef> permissions() {
        return List.of(new PermissionDef(P_CREATE_CUSTOMER, "Create the customer business partner while converting a lead (only while crm.lead.create_customer is on)"),
                new PermissionDef(P_QUOTE_MAIL, "E-mail the quote PDF to the customer"),
                new PermissionDef(P_TERRITORY_REPORT, "View accounts, leads and open pipeline per territory"),
                new PermissionDef(P_AUTOMATION_OVERRIDE, "Save a record although an automation rule of action BLOCK would refuse it"),
                new PermissionDef(P_IMPORT_CONTACT_LINK, "Import contact-to-account links (data migration)"), new PermissionDef(P_IMPORT_ASSET, "Import installed assets (data migration)"), new PermissionDef(P_IMPORT_KB, "Import knowledge articles (data migration)"));
    }

    public static List<Field> accountFields() {
        return List.of(Field.ref("industry", "Industry (CRM-001)", false, INDUSTRY), Field.enumOf("sizeBand", "Size of the organisation", false, SIZE_BANDS), Field.ref("territory", "Territory (set by the territory rules while crm.territory.enabled is on)", false, TERRITORY),
                new Field("country", "Country (two letters, from the business partner when blank)", Type.TEXT, false), new Field("region", "State or region", Type.TEXT, false), new Field("employees", "Number of employees", Type.NUMBER, false),
                new Field("annualRevenue", "Annual revenue (minor units, estimate)", Type.MONEY, false), new Field("website", "Web site", Type.TEXT, false));
    }

    public static List<Field> leadFields() {
        return List.of(Field.ref("industry", "Industry", false, INDUSTRY), new Field("country", "Country (two letters)", Type.TEXT, false), new Field("region", "State or region", Type.TEXT, false), Field.ref("territory", "Territory (set by the rules)", false, TERRITORY));
    }

    public static List<Field> ownerFields() { return List.of(new Field("owner", "Owner (user name; blank = the person who creates it)", Type.TEXT, false)); }

    public static List<Field> ticketFields() { return List.of(Field.doc("asset", "Installed asset the ticket is about (CRM-035)", false, ASSET)); }

    public static List<Field> quoteFields() { return List.of(new Field("attention", "Attention of (contact person printed on the quote PDF)", Type.TEXT, false), new Field("paymentTerms", "Payment terms printed on the quote (blank = crm.quote.payment_terms)", Type.TEXT, false)); }

    public static List<Field> csatFields() { return List.of(new Field("npsScore", "How likely to recommend, 0 to 10 (CRM-040; blank = not asked)", Type.NUMBER, false)); }

    public static List<DocType> docTypes() {
        return List.of(
                DocType.of(MODULE, CONTACT_LINK, "Contact at an account (a contact may work for several accounts)").prefix("CL").statuses("ACTIVE", "ENDED").initial("ACTIVE").editable("ACTIVE").company(null).date(null).currency(null).partner("customer", "CUSTOMER")
                        .field(Field.doc("contact", "Contact", true, CrmDocTypes.CONTACT)).field(new Field("customer", "Customer account", Type.PARTNER, true)).field(new Field("role", "Role at this account (decision maker, technical, billing ...)", Type.TEXT, false))
                        .field(new Field("primary", "Primary contact of this account", Type.BOOL, false)).field(new Field("since", "Since", Type.DATE, false))
                        .transition(new Transition("end", "End the link (the contact left the account)", List.of("ACTIVE"), "ENDED", P_LINK_END)).build(),
                DocType.of(MODULE, KB_ARTICLE, "Knowledge article (solution)").prefix("KB").statuses("DRAFT", "PUBLISHED", "RETIRED").initial("DRAFT").editable("DRAFT").company(null).date(null).currency(null)
                        .field(new Field("title", "Title", Type.TEXT, true)).field(new Field("category", "Category", Type.TEXT, false)).field(new Field("tags", "Tags, comma separated (searched with extra weight)", Type.TEXT, false))
                        .field(new Field("product", "Product or service it applies to", Type.TEXT, false)).field(new Field("body", "Solution", Type.TEXTAREA, true)).field(new Field("usedCount", "Times used on a ticket (set by the system)", Type.NUMBER, false))
                        .transition(new Transition("publish", "Publish", List.of("DRAFT"), "PUBLISHED", P_KB_PUBLISH)).transition(new Transition("retire", "Retire", List.of("PUBLISHED"), "RETIRED", P_KB_PUBLISH)).transition(new Transition("use", "Record that the article solved a ticket", List.of("PUBLISHED"), "PUBLISHED", P_KB_SEARCH, false, List.of(Field.doc("ticket", "Ticket", true, CrmDocTypes.TICKET))))
                        .transition(new Transition("revise", "Take back to draft", List.of("PUBLISHED", "RETIRED"), "DRAFT", P_KB_PUBLISH)).build(),
                DocType.of(MODULE, ASSET, "Installed asset or covered service of a customer").prefix("IA").statuses("ACTIVE", "RETIRED").initial("ACTIVE").editable("ACTIVE").company(null).date("installedOn").currency(null).partner("customer", "CUSTOMER")
                        .field(new Field("customer", "Customer account", Type.PARTNER, true)).field(new Field("product", "Product, system or service", Type.TEXT, true)).field(new Field("serialNo", "Serial number, licence key or instance id", Type.TEXT, false))
                        .field(new Field("installedOn", "Installed or go-live date", Type.DATE, false)).field(new Field("warrantyUntil", "Warranty or support until", Type.DATE, false)).field(new Field("site", "Site or environment", Type.TEXT, false))
                        .transition(new Transition("retire", "Retire (decommissioned)", List.of("ACTIVE"), "RETIRED", P_ASSET_RETIRE)).build());
    }

    public static List<RefKind> refKinds() {
        return List.of(new RefKind(MODULE, INDUSTRY, "Industries (CRM-001): the list an account or lead is classified by; none ship", List.of(new Field("name", "Name", Type.TEXT, true), new Field("parent", "Parent industry (blank = top level)", Type.TEXT, false)), "industry"),
                new RefKind(MODULE, TERRITORY, "Territories (CRM-024): the first matching rule by sequence gives the owner pool of a new lead or account. A blank list matches everything; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("sequence", "Order of evaluation (low first)", Type.NUMBER, true), new Field("countries", "Countries (two letters, comma separated; blank = any)", Type.TEXT, false), new Field("regions", "States or regions, comma separated; blank = any", Type.TEXT, false),
                                new Field("industries", "Industry codes, comma separated; blank = any", Type.TEXT, false), Field.enumOf("sizeBands", "Size band (blank = any)", false, SIZE_BANDS), new Field("owners", "Owner pool (user names, comma separated); the one with the fewest open leads gets the lead", Type.TEXT, false)), "territory"),
                new RefKind(MODULE, CANNED_REPLY, "Canned responses for tickets (CRM-038): a subject and a text the agent copies into a reply", List.of(new Field("name", "Name", Type.TEXT, true), new Field("category", "Ticket category it fits (blank = all)", Type.TEXT, false), new Field("subject", "Subject", Type.TEXT, false), new Field("body", "Text", Type.TEXTAREA, true)), "cannedreply"),
                new RefKind(MODULE, AUTOMATION_RULE, "Automation rules (CRM-048): when a lead, opportunity or ticket is saved or an action runs and the condition holds, do the action. Only while crm.automation.enabled is on; none ship",
                        List.of(new Field("name", "Name", Type.TEXT, true), new Field("sequence", "Order of evaluation (low first)", Type.NUMBER, true), Field.enumOf("object", "Applies to", true, RULE_OBJECTS), Field.enumOf("event", "SAVE = when saved; TRANSITION = when the action named below runs", true, RULE_EVENTS),
                                new Field("transition", "Action name for TRANSITION (win, lose, resolve, qualify ...)", Type.TEXT, false), new Field("field", "Condition: field of the record (blank = always)", Type.TEXT, false), Field.enumOf("op", "Condition: operator", false, RULE_OPS), new Field("value", "Condition: value", Type.TEXT, false),
                                Field.enumOf("action", "Action", true, RULE_ACTIONS), new Field("targetField", "SET_FIELD: field to set", Type.TEXT, false), new Field("targetValue", "SET_FIELD: value; CREATE_TASK: subject; NOTIFY and BLOCK: the message", Type.TEXT, false)), "automation"));
    }
}
