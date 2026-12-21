package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.crm.api.CrmDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.sd.api.SdDocTypes;
import com.alphaxine.alphavyne.sd.api.SdExt;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** SD-009 and CRM-007: the customer portal with its limited-role logins and strict row-level isolation; orders, delivery tracking, account status and service tickets. */
class CustomerPortalTest {
    static final String PW = "Cust-Portal-Pw-12345";
    static final Set<String> PORTAL = Set.of(SdExt.PORTAL_ACCESS, SdExt.PORTAL_ORDERS, SdExt.PORTAL_ACCOUNT, SdExt.PORTAL_TICKETS);

    /** Turns the portal on and puts the customer on the allow-list (both are off / empty by default). */
    @SuppressWarnings("unchecked")
    static void allow(SalesExtFixture f, String customer) {
        f.e.p.config().values.put("sd.portal.enabled", true);
        List<String> now = new java.util.ArrayList<>((List<String>) f.e.p.config().values.getOrDefault("sd.portal.allowed_customers", List.of()));
        if (!now.contains(customer)) now.add(customer);
        f.e.p.config().values.put("sd.portal.allowed_customers", now);
    }

    static Principal login(SalesExtFixture f, String customer, String username) {
        allow(f, customer);
        Doc a = f.e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", username, "displayName", "Portal " + username, "email", username + "@example.test", "customer", customer), null);
        f.e.engine.transition("sd", SdExt.CUSTACCT, a.number(), "provision", Map.of("initialPassword", PW), f.e.user);
        f.e.logins.replaced.add(username);   // the customer replaced the one-time password
        return new Principal("u-" + username, username, username, PORTAL, Map.of());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aCustomerSeesOnlyItsOwnOrdersDeliveriesInvoicesAndAccount() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = login(f, f.customer, "cust1"), c2 = login(f, f.other, "cust2");
        assertEquals("CUSTOMER_PORTAL", f.e.logins.roles.get("cust1"), "created through the IAM api with the external role only");
        Doc draft = f.order(f.customer, null, 10L, null);
        assertEquals(0, f.e.portal.orders(c1).size(), "a draft order is the seller's work in progress");
        Doc o1 = f.e.act("sd", SdDocTypes.ORDER, draft.number(), "confirm", f.e.user);
        Doc o2 = f.e.act("sd", SdDocTypes.ORDER, f.order(f.other, null, 5L, null).number(), "confirm", f.e.user);
        assertEquals(List.of(o1.number()), f.e.portal.orders(c1).stream().map(m -> (String) m.get("number")).toList());
        assertEquals(List.of(o2.number()), f.e.portal.orders(c2).stream().map(m -> (String) m.get("number")).toList());
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.orderDetail(c1, o2.number()), "not forbidden: existence is not revealed");
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.orderDetail(c1, draft.number().replace("0", "9")));
        // delivery tracking: nothing before the delivery exists, then picking, then shipped with carrier and tracking
        assertEquals(0, ((List<Object>) f.e.portal.orderDetail(c1, o1.number()).get("deliveries")).size());
        Doc dl = f.e.sdFlows.deliveryFromOrder(o1.number(), null, null, f.e.user);
        assertEquals(0, ((List<Object>) f.e.portal.orderDetail(c1, o1.number()).get("deliveries")).size(), "a draft delivery is internal");
        f.e.act("sd", SdDocTypes.DELIVERY, dl.number(), "post_gi", f.e.user);
        f.e.engine.transition("sd", SdDocTypes.DELIVERY, dl.number(), "ship_info", Map.of("carrier", "Demo Freight", "trackingRef", "TRK-1", "expectedArrival", "2026-11-25"), f.e.user);
        Map<String, Object> d = f.e.portal.orderDetail(c1, o1.number());
        Map<String, Object> del = ((List<Map<String, Object>>) d.get("deliveries")).get(0);
        assertEquals("SHIPPED", del.get("status"));
        assertEquals("TRK-1", del.get("trackingRef"));
        assertEquals("Demo Freight", del.get("carrier"));
        assertEquals(10_000L, ((Number) ((List<Map<String, Object>>) d.get("lines")).get(0).get("deliveredMilli")).longValue());
        // nothing internal leaks: the response carries no cost, credit, availability source or pricing steps
        String all = d.toString();
        for (String secret : new String[] {"costValue", "creditExposure", "creditLimit", "atpSource", "pricing", "listUnitPrice", "valuationClass"}) assertFalse(all.contains(secret), secret + " must not be in the portal response");
        // invoices and account status
        assertEquals(0, ((List<Object>) f.e.portal.account(c1).get("invoices")).size());
        Doc bl = f.e.sdFlows.billingFromDelivery(dl.number(), null, f.e.user);
        f.e.act("sd", SdDocTypes.BILLING, bl.number(), "post", f.e.user);
        Map<String, Object> acct = f.e.portal.account(c1);
        Map<String, Object> inv = ((List<Map<String, Object>>) acct.get("invoices")).get(0);
        assertEquals(bl.number(), inv.get("number"));
        assertEquals("OPEN", inv.get("paymentStatus"));
        assertEquals(100_000L, ((Number) ((List<Map<String, Object>>) acct.get("balances")).get(0).get("openBalance")).longValue());
        assertEquals(0, ((List<Object>) f.e.portal.account(c2).get("invoices")).size(), "the other customer sees no invoice");
        assertEquals(1, ((List<Object>) f.e.portal.orderDetail(c1, o1.number()).get("invoices")).size());
        assertEquals(f.customer, f.e.portal.me(c1).get("customer"));
    }

    @Test
    void loginsWithoutAnActiveAccountAreRefusedAndASwitchedOffAccountStopsWorking() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = login(f, f.customer, "cust1");
        Principal stranger = new Principal("u-x", "nobody", "nobody", PORTAL, Map.of());
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.orders(stranger));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.me(f.e.user), "an internal user is not a portal customer");
        assertEquals(0, f.e.portal.orders(c1).size());
        Doc acct = f.e.engine.list("sd", SdExt.CUSTACCT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(SdExt.CUSTACCT), f.e.user).get(0);
        f.e.engine.transition("sd", SdExt.CUSTACCT, acct.number(), "disable", Map.of(), f.e.user);
        assertFalse(f.e.logins.active.get("cust1"));
        assertThrows(PlatformException.Forbidden.class, () -> f.e.portal.orders(c1));
        f.e.engine.transition("sd", SdExt.CUSTACCT, acct.number(), "enable", Map.of(), f.e.user);
        assertEquals(0, f.e.portal.orders(c1).size());
        // a login name can belong to one account only
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", "cust1", "displayName", "Dup", "email", "d@example.test", "customer", f.other), null));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("sd", SdExt.CUSTACCT, ErpEnv.m("username", "Bad Name", "displayName", "Dup", "email", "d@example.test", "customer", f.other), null));
    }

    @Test
    @SuppressWarnings("unchecked")
    void serviceTicketsAreRaisedAndFollowedThroughThePortalAndAreIsolatedPerCustomer() {
        SalesExtFixture f = new SalesExtFixture();
        Principal c1 = login(f, f.customer, "cust1"), c2 = login(f, f.other, "cust2");
        Map<String, Object> t = f.e.portal.raiseTicket(c1, "Delivery damaged", "Two units arrived broken", "HIGH");
        String number = (String) t.get("number");
        assertEquals("OPEN", t.get("status"));
        Doc doc = f.e.engine.get("crm", CrmDocTypes.TICKET, number, f.e.user);
        assertEquals(f.customer, doc.partnerId(), "the customer comes from the login, never from the request");
        assertEquals("PORTAL", doc.data().get("channel"));
        assertEquals("cust1", doc.data().get("raisedBy"));
        assertEquals(1, f.e.portal.tickets(c1).size());
        assertEquals(0, f.e.portal.tickets(c2).size());
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.ticket(c2, number));
        assertThrows(PlatformException.NotFound.class, () -> f.e.portal.replyTicket(c2, number, "hello"));
        // an agent answers through the document API; the customer sees it in the thread and replies
        f.e.create("crm", CrmDocTypes.TICKETMSG, ErpEnv.m("ticket", number, "text", "Sorry about that - a replacement is on its way."), null);
        Map<String, Object> view = f.e.portal.replyTicket(c1, number, "Thank you");
        List<Map<String, Object>> thread = (List<Map<String, Object>>) view.get("thread");
        assertEquals(2, thread.size());
        assertEquals("AGENT", thread.get(0).get("from"));
        assertEquals("CUSTOMER", thread.get(1).get("from"));
        // an internal note is kept on the ticket for staff and never reaches the customer
        Doc note = f.e.create("crm", CrmDocTypes.TICKETMSG, ErpEnv.m("ticket", number, "text", "Check the carrier's claim form before promising a refund.", "internal", true), null);
        assertTrue(Data.bool(note.data(), "internal"));
        assertEquals(2, ((List<Map<String, Object>>) f.e.portal.ticket(c1, number).get("thread")).size(), "the note is not in the customer's thread");
        assertEquals(3, f.e.engine.list("crm", CrmDocTypes.TICKETMSG, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(CrmDocTypes.TICKETMSG).data("ticket", number), f.e.user).size(), "staff still see all three messages");
        // resolved tickets reopen on a customer reply; closed ones refuse
        f.e.engine.transition("crm", CrmDocTypes.TICKET, number, "resolve", Map.of("resolution", "Replaced"), f.e.user);
        assertEquals("RESOLVED", f.e.portal.ticket(c1, number).get("status"));
        assertEquals("OPEN", f.e.portal.replyTicket(c1, number, "Still broken").get("status"));
        f.e.engine.transition("crm", CrmDocTypes.TICKET, number, "resolve", Map.of("resolution", "Replaced again"), f.e.user);
        f.e.engine.transition("crm", CrmDocTypes.TICKET, number, "close", Map.of(), f.e.user);
        assertThrows(PlatformException.Conflict.class, () -> f.e.portal.replyTicket(c1, number, "more"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.portal.raiseTicket(c1, " ", "x", null));
        assertNull(f.e.portal.ticket(c1, number).get("internal"));
    }
}
