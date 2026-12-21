package com.alphaxine.alphavyne.erp;

import static com.alphaxine.alphavyne.erp.ErpEnv.m;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmA1Types;
import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.crm.api.CrmW1;
import com.alphaxine.alphavyne.crm.api.CrmW2;
import com.alphaxine.alphavyne.crm.internal.service.CrmW2Service;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService.Change;
import com.alphaxine.alphavyne.sd.api.SdRevenue;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W2 CRM over the real hooks (in-memory stores): consent and data-subject rights (CRM-008), lead intake (CRM-011), replies from templates (CRM-036), time and cost on tickets billed through Sales (CRM-039), target groups and mailings (CRM-030). */
class CrmW2Test {
    static final class Fix {
        final CommercialW2Env e = CommercialW2Env.inMemory();
        final String cust = e.partner("CUSTOMER");

        void cfg(String k, Object v) { e.p.config().values.put(k, v); }

        void ref(String kind, String code, Map<String, Object> data) { e.refs.create("crm", kind, new Change(code, true, data), e.user); }

        Doc lead(Map<String, Object> extra) {
            Map<String, Object> h = m("name", "A. Sharma", "organisation", "Acme Health Ltd", "source", "WEB", "email", "a@acme.example");
            h.putAll(extra);
            return e.create("crm", CrmDocTypes.LEAD, h, null);
        }

        Doc ticket() { return e.create("crm", CrmDocTypes.TICKET, m("subject", "SAP login fails", "priority", "HIGH", "customer", cust), null); }

        Doc act(String kind, Doc d, String action, Map<String, Object> p) { return e.engine.transition("crm", kind, d.number(), action, p, e.power2); }

        Doc get(String kind, String n) { return e.engine.get("crm", kind, n, e.power2); }
    }

    @Test void consentIsRecordedAndCheckedOnlyWhileSwitchedOn() {
        Fix f = new Fix();
        Doc off = f.lead(m("consent", "OPT_IN"));
        assertNotNull(off, "switch off: stored without any check");
        assertEquals(null, off.data().get("consentAt"));
        f.cfg(CrmW2.CFG_CONSENT, true);
        f.cfg(CrmW2.CFG_CONSENT_SOURCE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.lead(m("email", "b@acme.example", "consent", "OPT_IN")), "OPT_IN needs a source");
        Doc l = f.lead(m("email", "c@acme.example", "consent", "OPT_IN", "consentSource", "event badge scan"));
        assertEquals("2026-12-11".length(), String.valueOf(l.data().get("consentAt")).length());
        Doc unknown = f.lead(m("email", "d@acme.example"));
        assertEquals(null, unknown.data().get("consentAt"), "no consent given, no date");
        Map<String, Object> r = f.e.crmW2.optOut("C@acme.example", "unsubscribed", f.e.power2);
        assertEquals(List.of("LEAD " + l.number()), r.get("updated"));
        assertEquals("OPT_OUT", f.get(CrmDocTypes.LEAD, l.number()).data().get("consent"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.optOut("not-an-address", null, f.e.power2));
    }

    @Test void subjectExportAndErasure() {
        Fix f = new Fix();
        Doc l = f.lead(m("phone", "9830000000", "note", "wants a quote"));
        f.e.create("crm", CrmDocTypes.ACTIVITY, m("type", "CALL", "subject", "Intro call", "relatedKind", "LEAD", "relatedNumber", l.number()), null);
        Map<String, Object> x = f.e.crmW2.subjectExport("a@acme.example", null, f.e.power2);
        assertEquals(1, ((List<?>) x.get("records")).size());
        assertEquals(1, ((List<?>) x.get("activities")).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.subjectExport(null, null, f.e.power2));
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW2.subjectErase("a@acme.example", null, "DSR-1", f.e.power2), "switched off");
        f.cfg(CrmW2.CFG_ERASE, true);
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.subjectErase("a@acme.example", null, " ", f.e.power2), "a reason is required");
        f.e.crmW2.subjectErase("a@acme.example", null, "DSR-1", f.e.power2);
        Doc after = f.get(CrmDocTypes.LEAD, l.number());
        assertEquals("Erased person", after.data().get("name"));
        assertEquals(null, after.data().get("email"));
        assertEquals(null, after.data().get("phone"));
        assertEquals(null, after.data().get("note"));
        assertTrue(((List<?>) f.e.crmW2.subjectExport(null, l.number(), f.e.power2).get("records")).size() == 1);
        assertEquals(List.of(), f.e.crmW2.subjectErase("a@acme.example", null, "again", f.e.power2).get("erased"), "nothing left to erase");
    }

    @Test void intakeCreatesLeadsAndCountsRepeats() {
        Fix f = new Fix();
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW2.intake(new CrmW2Service.Intake(null, "X", null, "x@y.example", null, null, null, null, null, null), f.e.power2));
        f.cfg(CrmW2.CFG_INTAKE, true);
        f.ref(CrmW2.WEB_FORM, "CONTACT-US", m("name", "Contact us", "source", "WEB", "owner", "asha", "consentRequired", true, "consentSource", "contact form v1"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.intake(new CrmW2Service.Intake("CONTACT-US", "X", null, "x@y.example", null, null, null, null, false, null), f.e.power2), "the form needs consent");
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.intake(new CrmW2Service.Intake(null, "X", null, null, null, null, null, null, null, null), f.e.power2), "an address or a phone");
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.intake(new CrmW2Service.Intake("NOPE", "X", null, "x@y.example", null, null, null, null, null, null), f.e.power2));
        Map<String, Object> r = f.e.crmW2.intake(new CrmW2Service.Intake("CONTACT-US", "Rita Rao", "Rao Edu", "Rita@Rao.example", "98300", "Need SAP support", null, null, true, null), f.e.power2);
        assertEquals(false, r.get("duplicate"));
        Doc lead = f.get(CrmDocTypes.LEAD, (String) r.get("lead"));
        assertEquals("rita@rao.example", lead.data().get("email"));
        assertEquals("asha", lead.data().get("owner"));
        assertEquals("CONTACT-US", lead.data().get("intakeForm"));
        assertEquals("OPT_IN", lead.data().get("consent"));
        Map<String, Object> again = f.e.crmW2.intake(new CrmW2Service.Intake("CONTACT-US", "Rita", null, "RITA@rao.example", null, null, null, null, true, null), f.e.power2);
        assertEquals(true, again.get("duplicate"));
        assertEquals(lead.number(), again.get("lead"));
        assertEquals(1L, Data.lng(f.get(CrmDocTypes.LEAD, lead.number()).data(), "intakeCount"));
        Map<String, Object> mail = f.e.crmW2.fromEmail("\"Dev Nair\" <dev@nair.example>", "Quote for AMS", "Please quote for 20 users.", null, f.e.power2);
        Doc fromMail = f.get(CrmDocTypes.LEAD, (String) mail.get("lead"));
        assertEquals("Dev Nair", fromMail.data().get("name"));
        assertEquals("dev@nair.example", fromMail.data().get("email"));
        assertTrue(String.valueOf(fromMail.data().get("note")).startsWith("Quote for AMS"));
    }

    @Test void repliesFromCannedResponses() {
        Fix f = new Fix();
        f.ref(CrmW1.CANNED_REPLY, "RESET", m("name", "Password reset", "subject", "Reset", "body", "Hello {customer}, we are on {ticket} ({subject}). Regards {agent}"));
        Doc t = f.ticket();
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW2.replyFromTemplate(t.number(), "RESET", false, f.e.power2));
        f.cfg(CrmW2.CFG_TEMPLATE_REPLY, true);
        Doc msg = f.e.crmW2.replyFromTemplate(t.number(), "RESET", false, f.e.power2);
        String text = String.valueOf(msg.data().get("text"));
        assertTrue(text.contains(t.number()) && text.contains("SAP login fails") && text.contains("CUSTOMER Co"), text);
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.replyFromTemplate(t.number(), "MISSING", false, f.e.power2));
    }

    @Test void ticketTimeIsApprovedCoveredByTheEntitlementAndBilledOnce() {
        Fix f = new Fix();
        Doc t = f.ticket();
        Map<String, Object> entry = m("ticket", t.number(), "workDate", "2026-12-01", "minutes", 90L, "rate", "SENIOR", "description", "Fix authorisation", "billable", true);
        f.ref(CrmW2.SERVICE_RATE, "SENIOR", m("name", "Senior consultant", "currency", "INR", "ratePerHour", 250_000L));
        assertThrows(PlatformException.Conflict.class, () -> f.e.create("crm", CrmW2.TICKET_TIME, entry, null), "switched off");
        f.cfg(CrmW2.CFG_TIME, true);
        f.ref(CrmW2.SERVICE_RATE, "OTHER", m("name", "Other customer", "currency", "INR", "ratePerHour", 100_000L, "customer", f.e.partner("CUSTOMER")));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-01", "minutes", 10L, "rate", "OTHER"), null), "a rate of another customer");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-01", "minutes", 0L, "rate", "SENIOR"), null));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-01", "minutes", 10L), null), "billable time needs a rate");
        Doc e1 = f.e.create("crm", CrmW2.TICKET_TIME, entry, null);
        assertEquals(f.cust, e1.partnerId());
        assertEquals("INR", e1.currency());
        Doc a1 = f.act(CrmW2.TICKET_TIME, e1, "approve", Map.of());
        assertEquals(375_000L, a1.amount(), "90 minutes at 2,500.00 an hour");
        assertEquals(90L, Data.lng(a1.data(), "billableMinutes"));
        Doc e2 = f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-02", "minutes", 20L, "rate", "SENIOR", "billable", false), null);
        assertEquals(0L, f.act(CrmW2.TICKET_TIME, e2, "approve", Map.of()).amount(), "non-billable time bills nothing");
        Doc e3 = f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-03", "minutes", 7L, "rate", "SENIOR"), null);
        assertEquals(29_167L, f.act(CrmW2.TICKET_TIME, e3, "approve", Map.of()).amount(), "7 minutes at 2,500.00 an hour rounds half up to the paisa");
        assertThrows(PlatformException.Conflict.class, () -> f.e.crmW2.bill("1000", t.number(), null, f.e.power2), "service billing switched off in Sales");
        f.cfg(SdRevenue.CFG_SERVICE_BILLING, true);
        List<CrmW2Service.BillResult> res = f.e.crmW2.bill("1000", t.number(), null, f.e.power2);
        assertEquals(1, res.size());
        assertEquals(2, res.get(0).entries());
        assertEquals(375_000L + 29_167L, res.get(0).amount());
        assertEquals("BILLED", f.get(CrmW2.TICKET_TIME, e1.number()).status());
        assertEquals(res.get(0).invoice(), f.get(CrmW2.TICKET_TIME, e1.number()).data().get("invoice"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.crmW2.bill("1000", t.number(), null, f.e.power2), "nothing is billed twice");
        Map<String, Object> rep = f.e.crmW2.timeReport(t.number(), null, null, null);
        assertEquals(117L, rep.get("totalMinutes"));
        assertFalse(((List<?>) rep.get("rows")).isEmpty());
    }

    @Test void entitlementMinutesAreCoveredWhenTheSwitchIsOn() {
        Fix f = new Fix();
        f.cfg(CrmW2.CFG_TIME, true);
        f.cfg(CrmW2.CFG_TIME_ENTITLEMENT, true);
        f.ref(CrmW2.SERVICE_RATE, "SENIOR", m("name", "Senior consultant", "currency", "INR", "ratePerHour", 120_000L));
        f.e.create("crm", CrmA1Types.ENTITLEMENT, m("customer", f.cust, "validFrom", "2026-01-01", "validTo", "2026-12-31", "hoursBucketMinutes", 100L), null);
        Doc t = f.ticket();
        Doc fresh = f.get(CrmDocTypes.TICKET, t.number());
        assertNotNull(fresh.data().get("entitlement"), "the ticket picked up the entitlement");
        Doc a = f.act(CrmW2.TICKET_TIME, f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-01", "minutes", 60L, "rate", "SENIOR"), null), "approve", Map.of());
        assertEquals(60L, Data.lng(a.data(), "coveredMinutes"));
        assertEquals(0L, a.amount());
        Doc b = f.act(CrmW2.TICKET_TIME, f.e.create("crm", CrmW2.TICKET_TIME, m("ticket", t.number(), "workDate", "2026-12-02", "minutes", 60L, "rate", "SENIOR"), null), "approve", Map.of());
        assertEquals(40L, Data.lng(b.data(), "coveredMinutes"), "only 40 minutes of the bucket were left");
        assertEquals(20L, Data.lng(b.data(), "billableMinutes"));
        assertEquals(40_000L, b.amount());
    }

    @Test void targetGroupsExcludeThoseWithoutConsentAndMailingsHonourOptOut() {
        Fix f = new Fix();
        f.cfg(CrmW2.CFG_CONSENT, true);
        Doc c = f.e.create("crm", CrmDocTypes.CAMPAIGN, m("name", "Webinar", "channel", "EMAIL"), null);
        Doc yes = f.lead(m("email", "yes@x.example", "consent", "OPT_IN", "consentSource", "form"));
        Doc yes2 = f.lead(m("email", "yes2@x.example", "name", "B", "consent", "OPT_IN", "consentSource", "form", "country", "IN"));
        f.lead(m("email", "no@x.example", "consent", "OPT_OUT"));
        f.lead(m("email", "unknown@x.example"));
        Doc g = f.e.create("crm", CrmW2.TARGET_GROUP, m("name", "All leads", "audience", "LEADS", "channel", "EMAIL", "campaign", c.number()), null);
        Doc active = f.act(CrmW2.TARGET_GROUP, g, "activate", Map.of());
        assertEquals(2L, Data.lng(active.data(), "memberCount"));
        assertEquals(2L, Data.lng(active.data(), "excludedCount"));
        Doc india = f.e.create("crm", CrmW2.TARGET_GROUP, m("name", "India", "audience", "LEADS", "channel", "EMAIL", "country", "in"), null);
        assertEquals(1L, Data.lng(f.act(CrmW2.TARGET_GROUP, india, "refresh", Map.of()).data(), "memberCount"));
        Doc m = f.e.create("crm", CrmW2.MAILING, m("targetGroup", g.number(), "subject", "Join our webinar", "body", "Hello {name}"), null);
        assertThrows(PlatformException.Conflict.class, () -> f.act(CrmW2.MAILING, m, "send", Map.of()), "mailings switched off");
        f.cfg(CrmW2.CFG_MAILING, true);
        assertThrows(PlatformException.Conflict.class, () -> f.act(CrmW2.MAILING, m, "send", Map.of()), "no opt-out wording configured");
        f.cfg(CrmW2.CFG_MAILING_FOOTER, "To stop receiving these, reply STOP.");
        f.e.crmW2.optOut("yes2@x.example", "asked by phone", f.e.power2);   // opts out after the group was resolved
        Doc sent = f.act(CrmW2.MAILING, m, "send", Map.of());
        assertEquals("SENT", sent.status());
        assertEquals(2L, Data.lng(sent.data(), "recipients"));
        assertEquals(1L, Data.lng(sent.data(), "delivered"));
        assertEquals(1L, Data.lng(sent.data(), "suppressed"), "the person who opted out after the group was resolved is not mailed");
        assertEquals(1, f.e.sentMail.size());
        assertTrue(f.e.sentMail.get(0).body().contains("To stop receiving these, reply STOP."));
        assertEquals(List.of("yes@x.example"), f.e.sentMail.get(0).to());
        assertEquals(1, f.e.engine.list("crm", CrmDocTypes.TOUCH, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.TOUCH), f.e.power2).size(), "one touch on the campaign for the person reached");
        assertEquals(yes.number(), f.e.engine.list("crm", CrmDocTypes.TOUCH, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.TOUCH), f.e.power2).get(0).data().get("lead"));
        assertNotNull(yes2);
    }
}
