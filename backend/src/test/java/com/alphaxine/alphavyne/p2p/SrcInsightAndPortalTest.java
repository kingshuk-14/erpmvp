package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.mm.internal.service.PurchasingFlows;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Scorecards, risk, spend and compliance analytics, the supplier portal with its row isolation, and the order raised from an award (SRC-006, 007, 009..011, 013..015). */
class SrcInsightAndPortalTest {
    static final String PW = "Sup-Portal-Pw-12345";

    Doc po(P2pEnv e, String vendor, long qty, long price, String delivery, String contract) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", vendor); h.put("docDate", "2026-11-19"); h.put("currency", "INR");
        Map<String, Object> l = new LinkedHashMap<>();
        l.put("material", e.steel); l.put("qty", qty); l.put("uom", "KG"); l.put("unitPrice", price); l.put("deliveryDate", delivery);
        if (contract != null) l.put("contract", contract);
        Doc p = e.engine.create("mm", MmDocTypes.PO, h, List.of(l), e.buyer);
        return e.act(MmDocTypes.PO, p.number(), "release", e.buyer);
    }

    void receive(P2pEnv e, Doc po, long qty) { e.act(MmDocTypes.GR, e.gr(po.number(), "0001", qty).number(), "post", e.buyer); }

    @Test void scorecardCountsOnTimeInFullDeliveriesSupersedesTheOldOneAndRiskAlertsOnATierChange() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc onTime = po(e, e.vendor, 10, 5_000, "2026-11-19", null);
        Doc late = po(e, e.vendor, 10, 5_000, "2026-11-10", null);
        po(e, e.vendor2, 30, 5_000, "2026-12-30", null);   // a second source: no single-source dependency
        Doc notDue = po(e, e.vendor, 10, 5_000, "2026-12-30", null);
        receive(e, onTime, 10);
        receive(e, late, 10);
        List<Doc> cards = e.srcKit.performance().runScorecards(java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-19"), null, "tester");
        Doc card = cards.stream().filter(c -> e.vendor.equals(Data.str(c.data(), "vendor"))).findFirst().orElseThrow();
        assertEquals(5_000L, Data.lng(card.data(), "otifBp"), "one of two due lines was on time and in full; the line due in December is not due yet");
        assertEquals("C", Data.str(card.data(), "tier"));
        e.srcKit.performance().runScorecards(java.time.LocalDate.parse("2026-11-01"), java.time.LocalDate.parse("2026-11-19"), null, "tester");
        assertEquals(1, e.srcKit.core().byField(SrcDocTypes.SCORECARD, "vendor", e.vendor).stream().filter(d -> "CURRENT".equals(d.status())).count());
        assertEquals(2, e.srcKit.core().byField(SrcDocTypes.SCORECARD, "vendor", e.vendor).size());
        // risk: a profile with good data is low risk; worse data raises the tier and raises one alert
        e.refs.create("src", SrcDocTypes.R_COUNTRY_RISK, new ReferenceService.Change("IN", true, Map.of("name", "India", "riskScore", 10L)), e.finance);
        e.refs.create("src", SrcDocTypes.R_COUNTRY_RISK, new ReferenceService.Change("XX", true, Map.of("name", "Riskland", "riskScore", 100L)), e.finance);
        Doc prof = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor, "country", "IN", "financialScore", 95, "esgScore", 95), null, e.buyer);
        Doc r1 = e.srcKit.performance().refreshRisk("tester").stream().filter(d -> e.vendor.equals(Data.str(d.data(), "vendor"))).findFirst().orElseThrow();
        assertEquals("LOW", Data.str(r1.data(), "tier"));
        e.engine.update("src", SrcDocTypes.SUPPROFILE, prof.number(), Data.mapOf("vendor", e.vendor, "country", "XX", "financialScore", 0, "esgScore", 0, "complianceFlag", true), null, null, e.buyer);
        Doc r2 = e.srcKit.performance().refreshRisk("tester").stream().filter(d -> e.vendor.equals(Data.str(d.data(), "vendor"))).findFirst().orElseThrow();
        assertEquals("HIGH", Data.str(r2.data(), "tier"), String.valueOf(r2.data()));
        assertEquals(1, e.srcKit.core().all(SrcDocTypes.SRCALERT).stream().filter(a -> "RISK_TIER_CHANGE".equals(Data.str(a.data(), "type"))).count());
        assertEquals("HIGH", Data.str(e.srcKit.core().profile(e.vendor).orElseThrow().data(), "riskTier"));
    }

    @Test void spendAnalyticsAndContractComplianceFindMaverickSpendAndPriceDeviations() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        SrcSourcingDepthTest helper = new SrcSourcingDepthTest();
        Doc c = helper.contract(e, "2027-11-18");
        e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "activate", Map.of(), e.buyer);
        po(e, e.vendor, 10, 5_000, "2026-12-01", c.number());            // on contract at the contract price (an order above the contract price is refused by purchasing)
        po(e, e.vendor2, 10, 4_800, "2026-12-01", null);                 // another vendor although the contract covers the material
        java.time.LocalDate from = java.time.LocalDate.parse("2026-01-01"), to = java.time.LocalDate.parse("2026-12-31");
        Map<String, Object> spend = e.srcKit.insight().spend(from, to, null);
        assertEquals(50_000L + 48_000L, spend.get("totalOrdered"));
        Map<String, Object> comp = e.srcKit.insight().compliance(from, to, null);
        @SuppressWarnings("unchecked") List<Map<String, Object>> fs = (List<Map<String, Object>>) comp.get("findings");
        assertEquals(1, fs.stream().filter(f -> "OFF_CONTRACT_VENDOR".equals(f.get("type"))).count());
        assertEquals(48_000L, comp.get("maverickSpend"));
        assertEquals(1, e.srcKit.insight().scan(from, to, "tester").get("alertsRaised"));
        assertEquals(0, e.srcKit.insight().scan(from, to, "tester").get("alertsRaised"), "a finding is alerted once");
        // benchmark: what was paid before
        Map<String, Object> b = e.srcKit.insight().benchmark(e.steel, 6_000L);
        assertEquals(2, ((Number) b.get("samples")).intValue(), String.valueOf(b));
    }

    // ---- portal ----------------------------------------------------------------------------------------------------------------------------

    static final Set<String> PORTAL = Set.of("src.portal.access", "src.portal.rfx", "src.portal.auction", "src.portal.orders", "src.portal.invoice", "src.portal.scorecard", "src.portal.query", "src.portal.register");

    Principal supplier(P2pEnv e, String login, String vendor) {
        Doc a = e.engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", login, "displayName", "Contact " + login, "email", login + "@example.test", "vendor", vendor), null, e.buyer);
        e.engine.transition("src", SrcDocTypes.PORTALACCT, a.number(), "provision", Map.of("initialPassword", PW), e.buyer);
        return new Principal("u-" + login, login, "Contact " + login, PORTAL, Map.of());
    }

    PortalService portal(P2pEnv e) { return new PortalService(e.srcKit, e.engine, new ProcurementFactsService(e.records)); }

    @Test void aPortalLoginSeesOnlyItsOwnVendorsEventsOrdersAndInvoicesAndCannotTouchAnotherVendorsDocuments() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        PortalService portal = portal(e);
        Principal s1 = supplier(e, "sup1", e.vendor), s2 = supplier(e, "sup2", e.vendor2);
        assertEquals("SUPPLIER_PORTAL", e.logins.roles.get("sup1"));
        assertThrows(PlatformException.Invalid.class, () -> supplier(e, "sup1", e.vendor), "a login name is used once");
        // events: both are invited; the third supplier has an account but no invitation
        String third = e.fi.partner("VENDOR");
        Principal s3 = supplier(e, "sup3", third);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "Portal RFQ"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-12-01");
        Doc rfq = e.engine.create("src", SrcDocTypes.RFQ, h, List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG")), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor2), e.buyer);
        assertEquals(0, portal.events(s1).size(), "a draft event is not visible");
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        assertEquals(1, portal.events(s1).size());
        assertEquals(0, portal.events(s3).size());
        assertThrows(PlatformException.NotFound.class, () -> portal.eventDetail(s3, rfq.number()), "not forbidden: existence is not revealed");
        // the supplier bids; a smuggled technical score or another vendor is ignored/forced
        Map<String, Object> hdr = Data.mapOf("validUntil", "2027-01-31", "leadTimeDays", 12, "paymentTerms", "Net 30", "technicalScore", 100, "vendor", e.vendor2);
        Doc bid = portal.saveBid(s1, rfq.number(), hdr, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 5_000L)), true);
        assertEquals("SUBMITTED", bid.status());
        assertEquals(e.vendor, Data.str(bid.data(), "vendor"));
        assertTrue(bid.data().get("technicalScore") == null || Data.lng(bid.data(), "technicalScore") == 0, "the supplier cannot set its own technical score");
        portal.saveBid(s2, rfq.number(), Data.mapOf("validUntil", "2027-01-31", "leadTimeDays", 20), List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 4_500L)), false);
        Map<String, Object> detail = portal.eventDetail(s1, rfq.number());
        assertEquals(bid.number(), ((Doc) detail.get("bid")).number(), "only the own bid is returned");
        assertFalse(String.valueOf(detail).contains("4500"), "a competitor's price is never shown");
        assertThrows(PlatformException.Conflict.class, () -> portal.saveBid(s1, rfq.number(), hdr, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 4_000L)), true), "a submitted bid is changed only after withdrawing it");
        // orders: each vendor sees only its own
        Doc p1 = po(e, e.vendor, 10, 5_000, "2026-12-05", null), p2 = po(e, e.vendor2, 10, 4_000, "2026-12-05", null);
        assertEquals(List.of(p1.number()), portal.orders(s1).stream().map(o -> (String) o.get("po")).toList());
        assertThrows(PlatformException.NotFound.class, () -> portal.orderDetail(s1, p2.number()));
        assertThrows(PlatformException.NotFound.class, () -> portal.acknowledge(s1, p2.number(), "ACKNOWLEDGED", null, null));
        assertThrows(PlatformException.NotFound.class, () -> portal.invoice(s1, p2.number(), "INV-1", "2026-11-19", 40_000, null));
        Doc ack = portal.acknowledge(s1, p1.number(), "CHANGE_PROPOSED", "2026-12-12", "Mill slot");
        assertEquals("RECEIVED", ack.status());
        assertThrows(PlatformException.Invalid.class, () -> portal.acknowledge(s1, p1.number(), "CHANGE_PROPOSED", null, null), "a change needs a date");
        // the buyer reviews through the engine
        assertEquals("ACCEPTED", e.engine.transition("src", SrcDocTypes.POACK, ack.number(), "accept", Map.of(), e.buyer).status());
        Doc asn = portal.ship(s1, p1.number(), "2026-12-01", "2026-12-04", "TransCo", "TRK1", List.of(Data.mapOf("poLine", 1L, "qty", 10)));
        assertEquals("SENT", asn.status());
        assertThrows(PlatformException.Invalid.class, () -> portal.ship(s1, p1.number(), "2026-12-01", "2026-12-04", null, null, List.of(Data.mapOf("poLine", 9L, "qty", 1))));
        Doc inv = portal.invoice(s1, p1.number(), "INV-77", "2026-11-19", 50_000, null);
        assertEquals("SUBMITTED", inv.status());
        assertThrows(PlatformException.Invalid.class, () -> portal.invoice(s1, p1.number(), "INV-77", "2026-11-19", 50_000, null), "the same invoice number twice");
        assertEquals(1, ((List<?>) portal.orderDetail(s1, p1.number()).get("invoices")).size());
        assertEquals(0, ((List<?>) portal.orderDetail(s2, p2.number()).get("invoices")).size());
        // the buyer side cannot be forged through the document API
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcDocTypes.PORTALINV, Data.mapOf("po", p1.number(), "vendor", e.vendor, "invoiceNumber", "X", "invoiceDate", "2026-11-19", "amount", 1, "currency", "INR"), null, e.buyer));
        // queries are private to the vendor
        Doc q = portal.raiseQuery(s1, "Payment status", "QUERY", p1.number(), "When will INV-77 be paid?");
        assertEquals(1, portal.queries(s1).size());
        assertEquals(0, portal.queries(s2).size());
        assertThrows(PlatformException.NotFound.class, () -> portal.replyQuery(s2, q.number(), "peek"));
        e.engine.transition("src", SrcDocTypes.SUPQUERY, q.number(), "reply", Map.of("text", "Next payment run."), e.buyer);
        assertEquals(2, ((List<?>) portal.queries(s1).get(0).data().get("messages")).size());
        // a switched-off account loses access at once
        Doc acct = e.srcKit.core().byField(SrcDocTypes.PORTALACCT, "username", "sup1").get(0);
        e.engine.transition("src", SrcDocTypes.PORTALACCT, acct.number(), "disable", Map.of(), e.buyer);
        assertEquals(false, e.logins.active.get("sup1"));
        assertThrows(PlatformException.Forbidden.class, () -> portal.orders(s1));
        // a login without any portal account has nothing
        assertThrows(PlatformException.Forbidden.class, () -> portal.orders(new Principal("u-x", "stranger", "X", PORTAL, Map.of())));
    }

    @Test void anApplicantSeesOnlyItsRegistrationChecklistAndCanAddDocumentReferencesUntilApproved() {
        P2pEnv e = new P2pEnv();
        PortalService portal = portal(e);
        e.refs.create("src", SrcDocTypes.R_SUP_DOCTYPE, new ReferenceService.Change("BANK", true, Map.of("name", "Bank proof", "required", true, "validityRequired", false)), e.finance);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("legalName", "Applicant Ltd (test)"); h.put("country", "IN"); h.put("taxId", "T-1"); h.put("contactName", "A"); h.put("contactEmail", "a@example.test");
        Doc reg = e.engine.create("src", SrcDocTypes.SUPPLIER_REG, h, null, e.buyer);
        Doc acct = e.engine.create("src", SrcDocTypes.PORTALACCT, Data.mapOf("username", "applicant1", "displayName", "A", "email", "a@example.test", "registration", reg.number()), null, e.buyer);
        e.engine.transition("src", SrcDocTypes.PORTALACCT, acct.number(), "provision", Map.of("initialPassword", PW), e.buyer);
        Principal ap = new Principal("u-ap", "applicant1", "A", PORTAL, Map.of());
        assertNotNull(portal.me(ap).get("registration"));
        assertThrows(PlatformException.Forbidden.class, () -> portal.orders(ap), "orders open when the registration is approved");
        assertFalse(portal.registration(ap).containsKey("complianceCheck"), "the screening result is not shown to the applicant");
        Doc d = portal.addDocument(ap, "BANK", "DMS-55", null, null);
        assertEquals(reg.number(), Data.str(d.data(), "registration"));
        assertEquals("RECEIVED", String.valueOf(((Map<?, ?>) ((List<?>) portal.registration(ap).get("documents")).get(0)).get("status")));
    }

    @Test void anOrderIsRaisedFromAnAwardWithTheAwardedPricePaymentTermsAndDeliveryDate() {
        P2pEnv e = new P2pEnv();
        SrcSourcingDepthTest helper = new SrcSourcingDepthTest();
        Doc rfq = helper.event(e, "RFQ", null, e.vendor);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        Map<String, Object> bh = new LinkedHashMap<>();
        bh.put("rfq", rfq.number()); bh.put("companyCode", "1000"); bh.put("vendor", e.vendor); bh.put("docDate", "2026-11-19"); bh.put("currency", "INR"); bh.put("validUntil", "2027-01-31"); bh.put("leadTimeDays", 14); bh.put("paymentTerms", "Net 45");
        Doc bid = e.engine.create("src", SrcDocTypes.BID, bh, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 4_700L)), e.buyer);
        e.engine.transition("src", SrcDocTypes.BID, bid.number(), "submit", Map.of(), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.buyer);
        assertThrows(PlatformException.Conflict.class, () -> e.flows.createOrderFromAward(rfq.number(), null, e.buyer), "no award yet");
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", bid.number(), "contractValidTo", "2027-12-31", "justification", "single bid"), e.buyer);
        Doc order = e.flows.createOrderFromAward(rfq.number(), null, e.buyer);
        assertEquals(e.vendor, Data.str(order.data(), "vendor"));
        assertEquals(470_000L, order.amount());
        assertEquals("Net 45", Data.str(order.data(), "paymentTerms"));
        assertEquals("2026-12-03", Data.str(Data.lines(order.data()).get(0), "deliveryDate"), "today + 14 days lead time");
        assertTrue(Data.str(Data.lines(order.data()).get(0), "contract") != null, "the line points at the contract made by the award");
    }
}
