package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmB2;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.crm.internal.service.CrmFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.platform.security.Principal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W1 CRM over the real hooks (in-memory stores): lead conversion creating the customer (CRM-014), territories and classification (CRM-024, CRM-001), contact links (CRM-004), owner restriction on every kind (CRM-002),
 *  assets (CRM-035), knowledge base (CRM-038), NPS (CRM-040) and automation rules (CRM-048). */
class CrmW1Test {
    static final class Fix {
        final CommercialW1Env e = CommercialW1Env.inMemory();
        final String cust = e.partner("CUSTOMER");

        Fix() { ref(CrmDocTypes.PIPELINE_STAGE, "PROSPECTING", Map.of("name", "Prospecting", "sequence", 1L, "probabilityBp", 1000L)); }

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("crm", kind, new Change(code, true, data), e.user); }

        Doc lead(Map<String, Object> extra) {
            Map<String, Object> h = m("name", "A. Sharma", "organisation", "Acme Health Ltd", "source", "WEB", "email", "a@acme.example", "phone", "9830000000");
            h.putAll(extra);
            return e.create("crm", CrmDocTypes.LEAD, h, null);
        }

        Doc ticket(Map<String, Object> extra) {
            Map<String, Object> h = m("subject", "SAP login fails after password reset", "priority", "HIGH", "customer", cust, "description", "User cannot log in to SAP after the reset");
            h.putAll(extra);
            return e.create("crm", CrmDocTypes.TICKET, h, null);
        }
    }

    @Test void leadConversionCreatesTheCustomerOnlyWhenSwitchedOnAndAllowed() {
        Fix f = new Fix();
        Doc off = f.lead(Map.of("country", "IN"));
        Map<String, Object> r0 = f.e.crm.convertLead(new CrmFlows.ConvertRequest(off.number(), null, null, "PROSPECTING", "INR", null), f.e.power);
        assertNull(r0.get("customerCreated"), "switch off: no customer is created and the opportunity has none");
        assertNull(f.e.engine.get("crm", CrmDocTypes.OPPORTUNITY, (String) r0.get("opportunity"), f.e.power).partnerId());
        f.cfg(CrmW1.CFG_CREATE_ACCOUNT, true);
        Doc l2 = f.lead(Map.of("country", "IN"));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.crm.convertLead(new CrmFlows.ConvertRequest(l2.number(), null, null, "PROSPECTING", "INR", null), f.e.user), "needs crm.lead.create_customer");
        Map<String, Object> r = f.e.crm.convertLead(new CrmFlows.ConvertRequest(l2.number(), null, null, "PROSPECTING", "INR", null), f.e.power);
        String created = (String) r.get("customerCreated");
        assertNotNull(created);
        assertTrue(f.e.p.md().businessPartnerHasRole(created, "CUSTOMER"));
        assertEquals(created, f.e.engine.get("crm", CrmDocTypes.OPPORTUNITY, (String) r.get("opportunity"), f.e.power).partnerId());
        assertEquals(created, f.e.engine.get("crm", CrmDocTypes.CONTACT, (String) r.get("contact"), f.e.power).partnerId());
        Doc l3 = f.lead(Map.of());
        Map<String, Object> r3 = f.e.crm.convertLead(new CrmFlows.ConvertRequest(l3.number(), f.cust, null, "PROSPECTING", "INR", null), f.e.power);
        assertNull(r3.get("customerCreated"), "a customer named in the request is used as is");
    }

    @Test void territoriesAssignOwnersAndClassifyAccounts() {
        Fix f = new Fix();
        f.ref(CrmW1.INDUSTRY, "HEALTH", Map.of("name", "Healthcare"));
        f.ref(CrmW1.TERRITORY, "EAST", Map.of("name", "East India", "sequence", 1L, "countries", "IN", "regions", "WB,OD", "owners", "asha,bikram"));
        f.ref(CrmW1.TERRITORY, "ROW", Map.of("name", "Rest of world", "sequence", 9L, "owners", "chris"));
        Doc off = f.lead(Map.of("country", "IN", "region", "WB"));
        assertNull(off.data().get("territory"), "switch off");
        f.cfg(CrmW1.CFG_TERRITORY, true);
        Doc a = f.lead(Map.of("country", "IN", "region", "WB", "industry", "HEALTH"));
        assertEquals("EAST", a.data().get("territory"));
        assertEquals("asha", a.data().get("owner"));
        Doc b = f.lead(Map.of("country", "IN", "region", "OD"));
        assertEquals("bikram", b.data().get("owner"), "least open leads");
        Doc c = f.lead(Map.of("country", "US"));
        assertEquals("ROW", c.data().get("territory"));
        assertEquals("chris", c.data().get("owner"));
        Doc named = f.lead(Map.of("country", "IN", "region", "WB", "owner", "dana"));
        assertEquals("dana", named.data().get("owner"), "a named owner is kept");
        Doc acc = f.e.create("crm", CrmA1Types.ACCOUNT, m("customer", f.cust, "industry", "HEALTH", "region", "WB", "sizeBand", "MEDIUM"), null);
        assertEquals("IN", acc.data().get("country"), "country from the business partner");
        assertEquals("EAST", acc.data().get("territory"));
        Map<String, Object> rep = f.e.crmW1.territoryReport(f.e.power);
        assertTrue(((List<?>) rep.get("rows")).size() >= 2);
    }

    @Test void aContactCanWorkForSeveralAccountsWithOnePrimaryPerAccount() {
        Fix f = new Fix();
        String other = f.e.partner("CUSTOMER");
        Doc c = f.e.create("crm", CrmDocTypes.CONTACT, m("name", "R. Das", "customer", f.cust, "email", "r@x.example"), null);
        Doc l1 = f.e.create("crm", CrmW1.CONTACT_LINK, m("contact", c.number(), "customer", other, "role", "Technical", "primary", true), null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("crm", CrmW1.CONTACT_LINK, m("contact", c.number(), "customer", other), null), "duplicate link");
        Doc c2 = f.e.create("crm", CrmDocTypes.CONTACT, m("name", "S. Roy", "customer", f.cust), null);
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("crm", CrmW1.CONTACT_LINK, m("contact", c2.number(), "customer", other, "primary", true), null), "second primary");
        Map<String, Object> acc = f.e.crmW1.contactAccounts(c.number(), f.e.power);
        assertEquals(2, ((List<?>) acc.get("accounts")).size());
        Map<String, Object> contacts = f.e.crmW1.accountContacts(other, f.e.power);
        assertEquals(1, ((List<?>) contacts.get("contacts")).size());
        f.e.engine.transition("crm", CrmW1.CONTACT_LINK, l1.number(), "end", Map.of(), f.e.power);
        assertEquals(0, ((List<?>) f.e.crmW1.accountContacts(other, f.e.power).get("contacts")).size());
        f.e.create("crm", CrmW1.CONTACT_LINK, m("contact", c2.number(), "customer", other, "primary", true), null);
    }

    @Test void ownerRestrictionCoversContactsActivitiesAndTicketsOnlyWhenBothSwitchesAreOn() {
        Fix f = new Fix();
        Principal ann = f.e.other("ann", "crm.contact.read", "crm.contact.create", "crm.contact.update", "crm.ticket.read", "crm.ticket.create", "crm.ticket.update");
        Doc contact = f.e.engine.create("crm", CrmDocTypes.CONTACT, m("name", "R. Das", "customer", f.cust), null, f.e.power);
        assertEquals(f.e.power.username(), contact.data().get("owner"), "owner defaults to the creator");
        f.e.engine.update("crm", CrmDocTypes.CONTACT, contact.number(), m("name", "R. Das Jr", "customer", f.cust), null, contact.version(), ann);   // nothing restricts yet
        f.cfg("crm.owner.restrict_to_owner", true);
        Doc c2 = f.e.engine.get("crm", CrmDocTypes.CONTACT, contact.number(), f.e.power);
        f.e.engine.update("crm", CrmDocTypes.CONTACT, contact.number(), m("name", "R. Das III", "customer", f.cust), null, c2.version(), ann);   // the old switch alone does not reach contacts
        f.cfg(CrmW1.CFG_OWNER_ALL, true);
        Doc c3 = f.e.engine.get("crm", CrmDocTypes.CONTACT, contact.number(), f.e.power);
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.update("crm", CrmDocTypes.CONTACT, contact.number(), m("name", "X", "customer", f.cust), null, c3.version(), ann));
        f.e.engine.update("crm", CrmDocTypes.CONTACT, contact.number(), m("name", "Owner edit", "customer", f.cust), null, c3.version(), f.e.power);
        Doc t = f.ticket(Map.of());
        assertThrows(PlatformException.Forbidden.class, () -> f.e.engine.update("crm", CrmDocTypes.TICKET, t.number(), m("subject", "other", "priority", "HIGH", "customer", f.cust), null, t.version(), ann));
    }

    @Test void ticketAssetMustMatchTheCustomerWhenSwitchedOn() {
        Fix f = new Fix();
        String other = f.e.partner("CUSTOMER");
        Doc asset = f.e.create("crm", CrmW1.ASSET, m("customer", other, "product", "S/4HANA PRD", "serialNo", "PRD-01"), null);
        Doc t = f.ticket(Map.of("asset", asset.number()));
        assertEquals("S/4HANA PRD", t.data().get("product"), "the asset names the product");
        f.cfg(CrmW1.CFG_ASSET_REQUIRED, true);
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.ticket(Map.of("asset", asset.number()))).getMessage().contains("belongs to customer"));
        assertThrows(PlatformException.Invalid.class, () -> f.ticket(Map.of("asset", "IA-NOPE")));
    }

    @Test void knowledgeBaseSuggestsPublishedArticlesForATicketAndCountsUse() {
        Fix f = new Fix();
        Doc a1 = f.e.create("crm", CrmW1.KB_ARTICLE, m("title", "Reset a locked SAP user", "body", "Use SU01 to unlock the user and set an initial password.", "tags", "sap,login,password"), null);
        Doc a2 = f.e.create("crm", CrmW1.KB_ARTICLE, m("title", "Printer spooler restart", "body", "Restart the spool service."), null);
        f.e.engine.transition("crm", CrmW1.KB_ARTICLE, a1.number(), "publish", Map.of(), f.e.power);
        f.ref(CrmW1.CANNED_REPLY, "ACK", Map.of("name", "Acknowledge", "subject", "We are on it", "body", "We have received your request."));
        Doc t = f.ticket(Map.of());
        Map<String, Object> s = f.e.crmW1.suggestions(t.number(), f.e.power);
        List<?> arts = (List<?>) s.get("articles");
        assertEquals(1, arts.size(), "the draft article is not suggested");
        assertEquals(a1.number(), ((Map<?, ?>) arts.get(0)).get("article"));
        assertEquals(1, ((List<?>) s.get("cannedReplies")).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW1.search("a of", 5, f.e.power));
        Doc used = f.e.engine.transition("crm", CrmW1.KB_ARTICLE, a1.number(), "use", Map.of("ticket", t.number()), f.e.power);
        assertEquals(1L, ((Number) used.data().get("usedCount")).longValue());
        assertTrue(f.e.crmW1.search("password unlock", 5, f.e.power).size() == 1);
        assertFalse(a2.number().isEmpty());
    }

    @Test void npsIsComputedFromTheSurveyAnswersThatCarryIt() {
        Fix f = new Fix();
        f.cfg(CrmB2.CFG_CSAT, true);
        for (long score : new long[] {10, 9, 8, 3}) {
            Doc t = f.ticket(Map.of());
            f.e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "resolve", m("resolution", "done"), f.e.power);
            f.e.create("crm", CrmB2.CSAT, m("ticket", t.number(), "customer", f.cust, "score", 4L, "npsScore", score), null);
        }
        Doc t = f.ticket(Map.of());
        f.e.engine.transition("crm", CrmDocTypes.TICKET, t.number(), "resolve", m("resolution", "done"), f.e.power);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmB2.CSAT, m("ticket", t.number(), "customer", f.cust, "score", 4L, "npsScore", 11L), null));
        Map<String, Object> n = f.e.crmW1.nps(LocalDate.of(2000, 1, 1), LocalDate.of(2100, 1, 1), f.e.power);
        assertEquals(4L, n.get("answers"));
        assertEquals(2L, n.get("promoters"));
        assertEquals(1L, n.get("detractors"));
        assertEquals(2500L, n.get("npsBp"));
    }

    @Test void automationRulesSetFieldsBlockCreateTasksAndRouteApprovalOnlyWhileSwitchedOn() {
        Fix f = new Fix();
        f.ref(CrmW1.AUTOMATION_RULE, "HI-PRIO", Map.of("name", "Critical goes to L2", "sequence", 1L, "object", "TICKET", "event", "SAVE", "field", "priority", "op", "EQ", "value", "CRITICAL", "action", "SET_FIELD", "targetField", "assignee", "targetValue", "l2.lead"));
        f.ref(CrmW1.AUTOMATION_RULE, "BIG-DEAL", Map.of("name", "Big deal needs review", "sequence", 2L, "object", "OPPORTUNITY", "event", "TRANSITION", "transition", "win", "field", "estimatedValue", "op", "GE", "value", "5000000", "action", "CREATE_TASK", "targetValue", "Send welcome pack"));
        f.ref(CrmW1.AUTOMATION_RULE, "NO-DESC", Map.of("name", "Describe it", "sequence", 3L, "object", "TICKET", "event", "SAVE", "field", "description", "op", "BLANK", "action", "BLOCK", "targetValue", "A ticket needs a description."));
        Doc off = f.ticket(Map.of("priority", "CRITICAL"));
        assertNull(off.data().get("assignee"), "switch off");
        f.cfg(CrmW1.CFG_AUTOMATION, true);
        Doc t = f.ticket(Map.of("priority", "CRITICAL"));
        assertEquals("l2.lead", t.data().get("assignee"));
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmDocTypes.TICKET, m("subject", "x", "priority", "LOW", "customer", f.cust), null)).getMessage().contains("needs a description"));
        f.e.engine.create("crm", CrmDocTypes.TICKET, m("subject", "x", "priority", "LOW", "customer", f.cust), null, f.e.power);   // power holds crm.automation.override
        Doc o = f.e.create("crm", CrmDocTypes.OPPORTUNITY, m("name", "Big", "stage", "PROSPECTING", "currency", "INR", "estimatedValue", 6_000_000L, "customer", f.cust), null);
        f.e.engine.transition("crm", CrmDocTypes.OPPORTUNITY, o.number(), "win", Map.of(), f.e.power);
        long tasks = f.e.engine.list("crm", CrmDocTypes.ACTIVITY, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.ACTIVITY).data("relatedNumber", o.number()), f.e.power).size();
        assertEquals(1L, tasks);
    }

    @Test void quotePdfShowsAttentionPaymentTermsAcceptanceAndIsMailedOnlyOncePastDraft() {
        Fix f = new Fix();
        f.cfg(com.alphaxine.alphavyne.crm.api.CrmB1.CFG_QUOTE_PDF, true);
        Doc opp = f.e.create("crm", CrmDocTypes.OPPORTUNITY, m("name", "Managed service", "stage", "PROSPECTING", "currency", "INR", "customer", f.cust, "owner", "asha"), null);
        Doc q = f.e.create("crm", CrmA1Types.QUOTE, m("opportunity", opp.number(), "attention", "R. Das", "paymentTerms", "Net 45"), List.of(m("description", "Managed service", "qty", 1L, "uom", "EA", "unitPrice", 100_000L)));
        var pdf = new com.alphaxine.alphavyne.crm.internal.service.CrmQuotePdfService(() -> f.e.engine, f.e.p.config(), f.e.p.md(), f.e.p.clock(), f.e.p.records());
        String plain = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf.pdf(q.number(), "1000", f.e.power));
        assertTrue(plain.contains("Attention: R. Das") && plain.contains("Net 45"), plain);
        assertFalse(plain.contains("Acceptance") || plain.contains("Prepared by"), "both extras are off by default");
        f.cfg(CrmW1.CFG_QUOTE_ACCEPTANCE, true);
        f.cfg(CrmW1.CFG_QUOTE_PREPARED, true);
        String full = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf.pdf(q.number(), "1000", f.e.power));
        assertTrue(full.contains("Acceptance") && full.contains("Prepared by: asha"), full);
        java.util.List<com.alphaxine.alphavyne.platform.mail.api.DocumentMailChannel.DocumentMail> sent = new java.util.ArrayList<>();
        var mailer = new com.alphaxine.alphavyne.crm.internal.service.CrmQuoteMailService(pdf, (mm, by) -> { sent.add(mm); return new com.alphaxine.alphavyne.platform.mail.api.MailResult(1, com.alphaxine.alphavyne.platform.mail.api.MailResult.SENT, "m-1", "sent", false); },
                () -> f.e.engine, f.e.p.records(), f.e.p.md(), f.e.p.audit(), f.e.p.config(), f.e.p.clock());
        assertTrue(assertThrows(PlatformException.Invalid.class, () -> mailer.send(q.number(), "1000", "c@x.example", f.e.power)).getMessage().contains("DRAFT"));
        f.e.engine.transition("crm", CrmA1Types.QUOTE, q.number(), "send", Map.of(), f.e.power);
        var r = mailer.send(q.number(), "1000", "c@x.example", f.e.power);
        assertTrue(r.sent());
        assertEquals(1, sent.size());
        assertEquals("application/pdf", sent.get(0).contentType());
        assertEquals(1, ((List<?>) f.e.engine.get("crm", CrmA1Types.QUOTE, q.number(), f.e.power).data().get("outputs")).size());
    }
}
