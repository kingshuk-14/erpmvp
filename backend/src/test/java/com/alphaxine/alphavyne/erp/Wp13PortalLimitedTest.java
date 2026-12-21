package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.platform.testsupport.RecordingAudit;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import com.alphaxine.alphavyne.sd.internal.web.CustomerPortalController;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WP-13 customer portal, limited mode: flag, allow-list, one-time password, deny-by-default fields, tickets as text, 404 across customers, rate limits, audit, no attachment endpoint. */
class Wp13PortalLimitedTest {
    static final String[] SECRETS = {"costValue", "margin", "creditLimit", "internalNote", "secretNewField"};

    private static Map<String, Object> leaky(Map<String, Object> m) {
        for (String s : SECRETS) m.put(s, "LEAK-" + s);
        return m;
    }

    @Test void withTheFlagOffEverythingAnswersNotFoundAndNothingIsProvisioned() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1");
        String head = f.e.ledgerHead.get();
        f.e.p.config().values.put("sd.portal.enabled", false);
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.orders(c1));
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.me(c1));
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.raiseTicket(c1, "x", "y", null));
        assertThrows(PlatformException.NotFound.class, () -> f.e.portalAccess.requireEnabled());
        Doc acct = f.e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", "cust2", "displayName", "C2", "email", "c2@example.test", "customer", f.customer), null);
        PlatformException e = assertThrows(PlatformException.class, () -> f.e.engine.transition("sd", SdExt.CUSTACCT, acct.number(), "provision", Map.of("initialPassword", CustomerPortalTest.PW), f.e.user));
        assertEquals(404, e.status());
        assertFalse(f.e.logins.roles.containsKey("cust2"), "no login was created");
        assertEquals(head, f.e.ledgerHead.get(), "the portal never touches the ledger");
    }

    @Test void theDefaultsAreOffAndEmpty() {
        var keys = new com.alphaxine.alphavyne.sd.internal.config.SdExtConfigKeys().keys();
        var enabled = keys.stream().filter(k -> k.key().equals("sd.portal.enabled")).findFirst().orElseThrow();
        assertEquals(Boolean.FALSE, enabled.defaultValue());
        assertEquals(List.of(), keys.stream().filter(k -> k.key().equals("sd.portal.allowed_customers")).findFirst().orElseThrow().defaultValue());
        assertEquals(Boolean.FALSE, keys.stream().filter(k -> k.key().equals("sd.portal.trust_proxy")).findFirst().orElseThrow().defaultValue());
    }

    @Test void onlyCustomersOnTheAllowListGetAccountsAndData() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.p.config().values.put("sd.portal.enabled", true);
        // empty list: nobody
        PlatformException e = assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", "cust1", "displayName", "C", "email", "c@example.test", "customer", f.customer), null));
        assertTrue(e.getMessage().contains("allow-list"), e.getMessage());
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1");
        assertEquals(0, f.e.portal.orders(c1).size());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", "cust2", "displayName", "C", "email", "c@example.test", "customer", f.other), null), "the other customer is not listed");
        // taken off the list: the existing login stops working at once
        f.e.p.config().values.put("sd.portal.allowed_customers", List.of());
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.orders(c1));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.tickets(c1));
    }

    @Test void noDataIsServedUntilTheOneTimePasswordIsReplaced() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1");
        f.e.logins.replaced.remove("cust1");
        assertEquals(true, f.e.portal.me(c1).get("passwordChangeRequired"), "me still answers so the screen can say what to do");
        PlatformException e = assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.orders(c1));
        assertTrue(e.getMessage().contains("one-time password"));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.account(c1));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.raiseTicket(c1, "s", "d", null));
        f.e.logins.replaced.add("cust1");
        assertEquals(false, f.e.portal.me(c1).get("passwordChangeRequired"));
        assertEquals(0, f.e.portal.orders(c1).size());
    }

    /** Adds fields the portal never lists to a stored document (header and lines), as a later release might. */
    @SuppressWarnings("unchecked")
    private static void taint(SalesExtFixture f, String module, String kind, String number) {
        var store = f.e.p.records().of(module);
        Doc d = store.find(kind, number).orElseThrow();
        Map<String, Object> data = leaky(new java.util.LinkedHashMap<>(d.data()));
        Object lines = data.get("lines");
        if (lines instanceof List<?> l) {
            List<Object> out = new java.util.ArrayList<>();
            for (Object o : l) out.add(leaky(new java.util.LinkedHashMap<>((Map<String, Object>) o)));
            data.put("lines", out);
        }
        assertTrue(store.update(d.withData(data)));
    }

    @Test void aFieldAddedToTheDocumentsLaterDoesNotReachTheCustomer() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1");
        Doc o = f.e.act("sd", SdDocTypes.ORDER, f.order(f.customer, null, 10L, null).number(), "confirm", f.e.user);
        Doc dl = f.e.sdFlows.deliveryFromOrder(o.number(), null, null, f.e.user);
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        Doc bl = f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user);
        f.e.act("sd", SdDocTypes.BILLING, bl.number(), "post", f.e.user);
        taint(f, "sd", SdDocTypes.ORDER, o.number());
        taint(f, "sd", SdDocTypes.DELIVERY, dl.number());
        taint(f, "sd", SdDocTypes.BILLING, bl.number());
        assertTrue(f.e.p.records().of("sd").find(SdDocTypes.ORDER, o.number()).orElseThrow().data().toString().contains("LEAK-secretNewField"), "the secret really is on the document");
        String all = f.e.portal.orders(c1).toString() + f.e.portal.orderDetail(c1, o.number()) + f.e.portal.account(c1) + f.e.portal.me(c1);
        for (String s : SECRETS) assertFalse(all.contains(s), s + " leaked");
        assertTrue(all.contains(o.number()) && all.contains(bl.number()), "the allowed fields are there");
    }

    @Test @SuppressWarnings("unchecked")
    void ticketsAreTextOnlyAndInternalNotesNeverReachThePayload() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1");
        String number = (String) f.e.portal.raiseTicket(c1, "Broken", "Two units broken", "HIGH").get("number");
        Doc t = f.e.engine.get("crm", CrmDocTypes.TICKET, number, f.e.user);
        assertFalse(t.data().containsKey("attachments"));
        Doc note = f.e.create("crm", CrmDocTypes.TICKETMSG, ErpEnv.m("ticket", number, "text", "SECRET-NOTE do not refund", "internal", true), null);
        assertEquals("INTERNAL", note.data().get("from"));
        // a message written without a sender (straight into the store, as an import might) is not shown either: deny by default
        Instant at = Instant.parse("2026-11-19T10:00:00Z");
        f.e.p.records().of("crm").insert(new Doc(0, CrmDocTypes.TICKETMSG, "TM-RAW-1", null, "POSTED", f.customer, null, null, 0,
                leaky(ErpEnv.m("ticket", number, "text", "SECRET-RAW")), "x", at, "x", at, 0));
        f.e.create("crm", CrmDocTypes.TICKETMSG, ErpEnv.m("ticket", number, "text", "We are sending a replacement."), null);
        Map<String, Object> view = f.e.portal.ticket(c1, number);
        String all = view.toString() + f.e.portal.tickets(c1) + f.e.portal.replyTicket(c1, number, "Thanks");
        assertFalse(all.contains("SECRET"), all);
        for (String s : SECRETS) assertFalse(all.contains(s), s + " leaked");
        assertTrue(all.contains("replacement"));
        assertEquals(2, ((List<Object>) f.e.portal.ticket(c1, number).get("thread")).size(), "the agent reply and the customer's own reply");
    }

    @Test void anotherCustomersDocumentsAreNotFoundNeverForbidden() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1"), c2 = CustomerPortalTest.login(f, f.other, "cust2");
        Doc o2 = f.e.act("sd", SdDocTypes.ORDER, f.order(f.other, null, 5L, null).number(), "confirm", f.e.user);
        PlatformException e = assertThrows(PlatformException.NotFound.class, () -> f.e.portal.orderDetail(c1, o2.number()));
        PlatformException none = assertThrows(PlatformException.NotFound.class, () -> f.e.portal.orderDetail(c1, "SO-NOSUCH"));
        assertEquals(404, e.status());
        assertEquals(e.getMessage().replace(o2.number(), "X"), none.getMessage().replace("SO-NOSUCH", "X"), "an existing foreign order and a missing one answer alike");
        String number = (String) f.e.portal.raiseTicket(c2, "Mine", "d", null).get("number");
        assertEquals(404, assertThrows(PlatformException.NotFound.class, () -> f.e.portal.ticket(c1, number)).status());
        assertEquals(404, assertThrows(PlatformException.NotFound.class, () -> f.e.portal.replyTicket(c1, number, "hi")).status());
    }

    @Test void everyPortalReadIsAuditedWithAccountAndDocumentId() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = CustomerPortalTest.login(f, f.customer, "cust1");
        Doc o = f.e.act("sd", SdDocTypes.ORDER, f.order(f.customer, null, 10L, null).number(), "confirm", f.e.user);
        RecordingAudit audit = (RecordingAudit) f.e.p.audit();
        long before = audit.count("PORTAL_READ");
        f.e.portal.orders(c1);
        f.e.portal.orderDetail(c1, o.number());
        f.e.portal.account(c1);
        String t = (String) f.e.portal.raiseTicket(c1, "S", "D", null).get("number");
        f.e.portal.ticket(c1, t);
        f.e.portal.tickets(c1);
        assertEquals(before + 5, audit.count("PORTAL_READ"), "orders list, order detail, account, ticket detail, ticket list");
        var detail = audit.events.stream().filter(x -> x.action().equals("PORTAL_READ") && o.number().equals(x.objectId())).findFirst().orElseThrow();
        assertEquals("cust1", detail.actor());
        assertTrue(detail.detail().contains("account "), detail.detail());
        assertTrue(audit.events.stream().anyMatch(x -> x.action().equals("PORTAL_READ") && t.equals(x.objectId())));
        assertTrue(audit.events.stream().anyMatch(x -> x.action().equals("PORTAL_READ") && x.detail() != null && x.detail().contains(o.number())), "the list read names the ids");
        long refused = audit.count("PORTAL_READ");
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.orderDetail(c1, "SO-NOSUCH"));
        assertEquals(refused, audit.count("PORTAL_READ"), "a refused read is not a read");
    }

    @Test void requestsOverTheLimitGet429PerAccountAndPerAddress() {
        SalesExtFixture f = new SalesExtFixture();
        f.e.p.config().values.put("sd.portal.rate_account_per_min", 3L);
        f.e.p.config().values.put("sd.portal.rate_ip_per_min", 5L);
        var a = f.e.portalAccess;
        for (int i = 0; i < 3; i++) a.throttle("cust1", null);
        assertEquals(429, assertThrows(PlatformException.class, () -> a.throttle("cust1", null)).status());
        a.throttle("cust2", null);                                   // another account is unaffected
        f.e.p.config().values.put("sd.portal.rate_account_per_min", 100L);
        for (int i = 0; i < 5; i++) a.throttle("acct" + i, "10.0.0.1");
        assertEquals(429, assertThrows(PlatformException.class, () -> a.throttle("fresh", "10.0.0.1")).status(), "the address is over its limit though the account is not");
        a.throttle("fresh", "10.0.0.2");
        f.e.p.config().values.put("sd.portal.rate_account_per_min", 0L);
        assertEquals(429, assertThrows(PlatformException.class, () -> a.throttle("x", null)).status(), "a limit of zero refuses: fail closed");
    }

    @Test void theClientAddressIsTakenFromForwardedForOnlyBehindATrustedProxy() {
        SalesExtFixture f = new SalesExtFixture();
        var a = f.e.portalAccess;
        assertEquals(null, a.clientOf("1.2.3.4"));
        f.e.p.config().values.put("sd.portal.trust_proxy", true);
        assertEquals("1.2.3.4", a.clientOf("1.2.3.4, 10.0.0.1"));
        assertEquals(null, a.clientOf("not an address; drop table"));
        assertEquals(null, a.clientOf(null));
    }

    @Test void thePortalHasNoAttachmentOrUploadEndpoint() {
        for (Method m : CustomerPortalController.class.getDeclaredMethods()) {
            for (Class<?> p : m.getParameterTypes()) {
                String n = p.getSimpleName().toLowerCase();
                assertFalse(n.contains("multipart") || n.equals("part") || n.contains("inputstream") || n.contains("file") || n.equals("byte[]"), m.getName() + " takes " + p);
            }
            for (var an : m.getAnnotations()) {
                String s = an.toString().toLowerCase();
                assertFalse(s.contains("attach") || s.contains("upload") || s.contains("multipart") || s.contains("/file") || s.contains("/document"), m.getName() + " " + s);
            }
            assertFalse(m.getName().toLowerCase().matches(".*(attach|upload|file).*"), m.getName());
        }
        var body = CustomerPortalController.TicketBody.class.getRecordComponents();
        assertEquals(List.of("subject", "description", "priority"), java.util.Arrays.stream(body).map(c -> c.getName()).toList());
    }
}
