package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Flows;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Reports;
import com.alphaxine.alphavyne.src.internal.service.SrcB2Service;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave B2 sourcing (SRC-002, 003, 007, 008, 010, 011, 012, 014, 018, 025, 035, 037, 040, 043, 053) over the real services. */
class SrcB2Test {
    static final String TODAY = "2026-11-19";

    Doc event(P2pEnv e, Map<String, Object> extra, List<Map<String, Object>> lines) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "B2 event"); h.put("currency", "INR"); h.put("docDate", TODAY); h.put("deadline", TODAY);
        h.putAll(extra);
        return e.engine.create("src", SrcDocTypes.RFQ, h, lines, e.buyer);
    }

    Doc steelEvent(P2pEnv e, Map<String, Object> extra) { return event(e, extra, List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG"))); }

    Doc act(P2pEnv e, String kind, String no, String action, Map<String, Object> p, Principal by) { return e.engine.transition("src", kind, no, action, p, by); }

    Doc bid(P2pEnv e, String rfq, String vendor, long price, long lead, Map<String, Object> extra) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("rfq", rfq); h.put("companyCode", "1000"); h.put("vendor", vendor); h.put("docDate", TODAY); h.put("currency", "INR"); h.put("validUntil", "2027-01-31"); h.put("leadTimeDays", lead);
        h.putAll(extra);
        Doc b = e.engine.create("src", SrcDocTypes.BID, h, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", price)), e.buyer);
        return act(e, SrcDocTypes.BID, b.number(), "submit", Map.of(), e.buyer);
    }

    Doc published(P2pEnv e, Map<String, Object> extra) {
        Doc r = steelEvent(e, extra);
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor2), e.buyer);
        return act(e, SrcDocTypes.RFQ, r.number(), "publish", Map.of(), e.buyer);
    }

    @Test void serviceLinesNeedADescriptionAndCarryOnIntoTheContract() {
        P2pEnv e = new P2pEnv();
        assertThrows(PlatformException.Invalid.class, () -> event(e, Map.of(), List.of(Data.mapOf("qty", 10, "uom", "HR"))), "no material and no description");
        Doc r = event(e, Map.of(), List.of(Data.mapOf("lineType", "SERVICE", "description", "Senior consultant", "qty", 100, "uom", "HR", "targetPrice", 9_000L)));
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        act(e, SrcDocTypes.RFQ, r.number(), "publish", Map.of(), e.buyer);
        bid(e, r.number(), e.vendor, 8_500, 5, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        Doc awarded = act(e, SrcDocTypes.RFQ, r.number(), "award", Map.of("bid", e.engine.get("src", SrcDocTypes.RFQ, r.number(), e.buyer).data().get("invitees") == null ? "x" : bidNo(e, r.number()), "contractValidTo", "2027-12-31"), e.buyer);
        Doc c = e.engine.get("src", SrcDocTypes.CONTRACT, Data.str(awarded.data(), "contract"), e.buyer);
        Map<String, Object> line = Data.lines(c.data()).get(0);
        assertEquals("Senior consultant", Data.str(line, "description"));
        assertNull(Data.str(line, "material"));
        assertEquals(8_500L, Data.lng(line, "price"));
    }

    String bidNo(P2pEnv e, String rfq) { return e.srcKit.core().byField(SrcDocTypes.BID, "rfq", rfq).get(0).number(); }

    @Test void copyingAnEventKeepsTheTermsAndLinesButNotTheSuppliers() {
        P2pEnv e = new P2pEnv();
        Doc t = steelEvent(e, Map.of("template", true, "description", "Standard terms"));
        Doc copy = new SrcB2Flows(e.engine).copyEvent(t.number(), "Q2 steel", "2026-11-20", "2026-12-20", e.buyer);
        assertEquals("DRAFT", copy.status());
        assertEquals("Q2 steel", Data.str(copy.data(), "title"));
        assertEquals("Standard terms", Data.str(copy.data(), "description"));
        assertEquals(1, Data.lines(copy.data()).size());
        assertFalse(Data.bool(copy.data(), "template"));
        assertNull(copy.data().get("invitees"));
    }

    @Test void sealedBidsStayHiddenUntilTwoDifferentPeopleRecordTheOpening() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(SrcB2.CFG_SEALED, true);
        Doc r = published(e, Map.of("sealed", true));
        Doc b = bid(e, r.number(), e.vendor, 5_000, 10, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        assertThrows(PlatformException.NotFound.class, () -> e.engine.get("src", SrcDocTypes.BID, b.number(), e.approver), "a buyer who did not create the bid cannot see it yet");
        assertThrows(PlatformException.Conflict.class, () -> e.sourcing.compare(r.number()));
        act(e, SrcDocTypes.RFQ, r.number(), "open_bids", Map.of("envelope", "COMMERCIAL"), e.buyer);
        PlatformException.Invalid twice = assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.RFQ, r.number(), "open_bids", Map.of("envelope", "COMMERCIAL"), e.buyer));
        assertTrue(twice.getMessage().contains("another person"), twice.getMessage());
        assertThrows(PlatformException.Conflict.class, () -> e.sourcing.compare(r.number()), "one opener is not enough");
        act(e, SrcDocTypes.RFQ, r.number(), "open_bids", Map.of("envelope", "COMMERCIAL"), e.approver);
        assertEquals(1, e.sourcing.compare(r.number()).bids().size());
        assertNotNull(e.engine.get("src", SrcDocTypes.BID, b.number(), e.approver));
    }

    @Test void withTheSwitchOffASealedEventBehavesAsBefore() {
        P2pEnv e = new P2pEnv();
        Doc r = published(e, Map.of("sealed", true));
        bid(e, r.number(), e.vendor, 5_000, 10, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        assertEquals(1, e.sourcing.compare(r.number()).bids().size());
    }

    @Test void totalCostOfOwnershipChangesTheRankingAndABestAndFinalOfferStartsAnotherRound() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(SrcB2.CFG_TCO, true);
        e.config.values.put(SrcB2.CFG_BAFO, true);
        e.config.values.put(SrcB2.CFG_COST_OF_CAPITAL, 1_000L);
        Doc r = published(e, Map.of());
        Doc a = bid(e, r.number(), e.vendor, 5_000, 10, Map.of());                                   // 500000
        Doc b = bid(e, r.number(), e.vendor2, 4_800, 10, Map.of("freight", 60_000L, "paymentDays", 365L));   // 480000 + 60000 + 10% of 480000 = 588000
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        SourcingService.Comparison c = e.sourcing.compare(r.number());
        assertEquals(a.number(), c.recommendedBid(), "cheaper on paper, dearer to own");
        assertEquals(588_000L, c.bids().stream().filter(x -> x.bid().equals(b.number())).findFirst().orElseThrow().total());
        // best and final offers: the second supplier improves
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.RFQ, r.number(), "request_bafo", Map.of("newDeadline", TODAY), e.buyer), "the deadline must lie after today");
        Doc again = act(e, SrcDocTypes.RFQ, r.number(), "request_bafo", Map.of("newDeadline", "2026-11-25", "note", "Please sharpen"), e.buyer);
        assertEquals("PUBLISHED", again.status());
        assertEquals(2L, Data.lng(again.data(), "round"));
        Doc b2 = bid(e, r.number(), e.vendor2, 4_500, 10, Map.of());   // a second bid of the same vendor is allowed in the new round
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        SourcingService.Comparison c2 = e.sourcing.compare(r.number());
        assertEquals(2, c2.bids().size(), "one bid per vendor: the latest round counts");
        assertEquals(b2.number(), c2.recommendedBid());
    }

    @Test void evaluatorsScoreAsATeamWithoutDeclaredConflictsAndAttestationsAreChecked() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(SrcB2.CFG_TEAM, true);
        e.config.values.put(SrcB2.CFG_ATTEST, true);
        Doc r = steelEvent(e, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor2), e.buyer);
        act(e, SrcDocTypes.RFQ, r.number(), "add_evaluator", Map.of("user", "approver", "weightBp", 6_000L), e.buyer);
        act(e, SrcDocTypes.RFQ, r.number(), "add_evaluator", Map.of("user", "fin.user", "weightBp", 4_000L), e.buyer);
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.RFQ, r.number(), "add_evaluator", Map.of("user", "fin.user"), e.buyer), "twice");
        act(e, SrcDocTypes.RFQ, r.number(), "publish", Map.of(), e.buyer);
        // the supplier needs to have accepted the NDA first
        Map<String, Object> bh = Map.of("rfq", r.number(), "companyCode", "1000", "vendor", e.vendor, "docDate", TODAY, "currency", "INR", "validUntil", "2027-01-31", "leadTimeDays", 10L);
        Doc raw = e.engine.create("src", SrcDocTypes.BID, bh, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", 5_000L)), e.buyer);
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.BID, raw.number(), "submit", Map.of(), e.buyer));
        e.engine.create("src", SrcB2.ATTEST, Map.of("attestType", "NDA", "vendor", e.vendor, "rfq", r.number()), null, e.buyer);
        Doc b1 = act(e, SrcDocTypes.BID, raw.number(), "submit", Map.of(), e.buyer);
        e.engine.create("src", SrcB2.ATTEST, Map.of("attestType", "NDA", "vendor", e.vendor2, "rfq", r.number()), null, e.buyer);
        Doc b2 = bid(e, r.number(), e.vendor2, 5_100, 10, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        Doc s1 = e.engine.create("src", SrcB2.EVAL, Map.of("rfq", r.number(), "coi", "NONE"), List.of(Data.mapOf("bid", b1.number(), "score", 90L), Data.mapOf("bid", b2.number(), "score", 50L)), e.approver);
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcB2.EVAL, s1.number(), "submit", Map.of(), e.approver), "needs the conflict-of-interest attestation");
        e.engine.create("src", SrcB2.ATTEST, Map.of("attestType", "COI", "rfq", r.number()), null, e.approver);
        act(e, SrcB2.EVAL, s1.number(), "submit", Map.of(), e.approver);
        Doc s2 = e.engine.create("src", SrcB2.EVAL, Map.of("rfq", r.number(), "coi", "CONFLICT", "coiNote", "Brother-in-law owns the supplier"), List.of(Data.mapOf("bid", b1.number(), "score", 0L)), e.finance);
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcB2.EVAL, s2.number(), "submit", Map.of(), e.finance), "a declared conflict excludes the evaluator");
        SourcingService.BidRow row = e.sourcing.compare(r.number()).bids().stream().filter(x -> x.bid().equals(b1.number())).findFirst().orElseThrow();
        assertEquals(90L, row.technical());
        assertEquals("TEAM", row.technicalSource());
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcB2.EVAL, Map.of("rfq", r.number(), "coi", "NONE"), List.of(Data.mapOf("bid", b1.number(), "score", 10L)), e.approver), "one scoring per evaluator");
    }

    @Test void questionsAreAnsweredToEverybodyOrOnlyToTheAsker() {
        P2pEnv e = new P2pEnv();
        Doc r = published(e, Map.of());
        SrcB2Service b2 = e.srcB2;
        Doc q = b2.askQuestion(r.number(), e.vendor, "Is delivery to site included?", "vendor.user");
        assertEquals(1, b2.questionsFor(r.number(), e.vendor).size());
        assertEquals(0, b2.questionsFor(r.number(), e.vendor2).size(), "an open question is private");
        act(e, SrcB2.QA, q.number(), "answer", Map.of("answer", "Yes, DAP site.", "broadcast", true), e.buyer);
        List<Map<String, Object>> seen = b2.questionsFor(r.number(), e.vendor2);
        assertEquals(1, seen.size());
        assertEquals("Yes, DAP site.", seen.get(0).get("answer"));
        Doc q2 = b2.askQuestion(r.number(), e.vendor, "Our own matter", "vendor.user");
        act(e, SrcB2.QA, q2.number(), "answer", Map.of("answer", "Noted."), e.buyer);
        assertEquals(1, b2.questionsFor(r.number(), e.vendor2).size(), "an answer that is not broadcast stays with the asker");
        assertEquals(2, b2.questionsFor(r.number(), e.vendor).size());
    }

    @Test void aSplitAwardCreatesOneContractPerSupplierWithTheirShareOfTheQuantity() {
        P2pEnv e = new P2pEnv();
        Doc r = published(e, Map.of());
        Doc b1 = bid(e, r.number(), e.vendor, 5_000, 10, Map.of());
        Doc b2 = bid(e, r.number(), e.vendor2, 5_200, 10, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        Map<String, Object> h = Map.of("rfq", r.number(), "contractValidTo", "2027-12-31");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcB2.SPLIT, h, List.of(Data.mapOf("rfqLine", 1L, "bid", b1.number(), "shareBp", 6_000L), Data.mapOf("rfqLine", 1L, "bid", b2.number(), "shareBp", 3_000L)), e.buyer), "shares must add up");
        Doc s = e.engine.create("src", SrcB2.SPLIT, h, List.of(Data.mapOf("rfqLine", 1L, "bid", b1.number(), "shareBp", 7_000L), Data.mapOf("rfqLine", 1L, "bid", b2.number(), "shareBp", 3_000L)), e.buyer);
        Doc done = act(e, SrcB2.SPLIT, s.number(), "execute", Map.of(), e.approver);
        assertEquals("EXECUTED", done.status());
        @SuppressWarnings("unchecked") List<String> cs = (List<String>) done.data().get("contracts");
        assertEquals(2, cs.size());
        Doc c1 = e.engine.get("src", SrcDocTypes.CONTRACT, cs.get(0), e.buyer);
        assertEquals(0, new java.math.BigDecimal("70").compareTo(Data.dec(Data.lines(c1.data()).get(0), "maxQty")));
        assertEquals("ACTIVE", c1.status());
        assertEquals("AWARDED", e.engine.get("src", SrcDocTypes.RFQ, r.number(), e.buyer).status());
        assertEquals("AWARDED", e.engine.get("src", SrcDocTypes.BID, b2.number(), e.buyer).status());
    }

    @Test void contractsSitUnderAMasterAreAmendedWithHistoryAndCarryAValueCap() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(SrcB2.CFG_CONTRACT, true);
        Doc r = published(e, Map.of());
        Doc b = bid(e, r.number(), e.vendor, 5_000, 10, Map.of());
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        String master = Data.str(act(e, SrcDocTypes.RFQ, r.number(), "award", Map.of("bid", b.number(), "contractValidTo", "2027-12-31"), e.buyer).data(), "contract");
        Map<String, Object> ch = new LinkedHashMap<>(Map.of("companyCode", "1000", "vendor", e.vendor, "currency", "INR", "docDate", TODAY, "validFrom", TODAY, "validTo", "2028-12-31", "parentContract", master, "agreementType", "SOW"));
        List<Map<String, Object>> lines = List.of(Data.mapOf("description", "Senior consultant", "uom", "HR", "price", 9_000L));
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcDocTypes.CONTRACT, ch, lines, e.buyer), "runs beyond the master");
        ch.put("validTo", "2027-06-30");
        Doc child = e.engine.create("src", SrcDocTypes.CONTRACT, ch, lines, e.buyer);
        assertEquals(master, Data.str(child.data(), "parentContract"));
        Doc am = act(e, SrcDocTypes.CONTRACT, master, "amend", Map.of("reason", "Extension agreed", "newValidTo", "2028-12-31", "newValueCap", 7_000_000L), e.buyer);
        assertEquals(2L, Data.lng(am.data(), "version"));
        assertEquals("2028-12-31", Data.str(am.data(), "validTo"));
        assertEquals(1, ((List<?>) am.data().get("amendments")).size());
        assertEquals(7_000_000L, e.sourcing.valueCap(master));
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.CONTRACT, master, "amend", Map.of("reason", "x"), e.buyer), "nothing to change");
        assertEquals(0L, e.sourcing.valueCap(child.number()));
    }

    @Test void registrationRequirementsBlockApprovalUntilTheDocumentsAreVerified() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(SrcB2.CFG_REG_REQ, true);
        e.refs.create("src", SrcDocTypes.R_SUP_DOCTYPE, new ReferenceService.Change("GST", true, Map.of("name", "GST certificate")), e.finance);
        e.refs.create("src", SrcB2.R_REG_REQ, new ReferenceService.Change("IN-ALL", true, Map.of("name", "Indian suppliers", "country", "IN", "requiredDocTypes", "GST")), e.finance);
        Doc reg = e.engine.create("src", SrcDocTypes.SUPPLIER_REG, Map.of("legalName", "Test Co", "country", "IN", "contactName", "A", "contactEmail", "a@example.test"), null, e.buyer);
        act(e, SrcDocTypes.SUPPLIER_REG, reg.number(), "review", Map.of(), e.buyer);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> act(e, SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.approver));
        assertTrue(ex.getMessage().contains("GST"), ex.getMessage());
        Doc d = e.engine.create("src", SrcDocTypes.SUPDOC, Map.of("registration", reg.number(), "docType", "GST", "reference", "DMS-1"), null, e.buyer);
        act(e, SrcDocTypes.SUPDOC, d.number(), "verify", Map.of(), e.approver);
        assertEquals("APPROVED", act(e, SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.approver).status());
        assertTrue(((List<?>) e.srcB2.registrationRequirements(reg.number(), e.srcKit.onboarding()).get("blockers")).isEmpty());
    }

    @Test void supplierCorrectiveActionsAreVerifiedBySomeoneElse() {
        P2pEnv e = new P2pEnv();
        Doc ca = e.engine.create("src", SrcB2.CAR, Map.of("vendor", e.vendor, "issue", "Late deliveries", "severity", "HIGH"), null, e.buyer);
        act(e, SrcB2.CAR, ca.number(), "plan", Map.of("rootCause", "Capacity", "correctiveAction", "Second shift", "dueDate", "2026-12-31"), e.buyer);
        assertThrows(PlatformException.Invalid.class, () -> act(e, SrcB2.CAR, ca.number(), "verify", Map.of("verification", "OTIF 97%"), e.buyer));
        assertEquals("VERIFIED", act(e, SrcB2.CAR, ca.number(), "verify", Map.of("verification", "OTIF 97%"), e.approver).status());
        assertEquals("CLOSED", act(e, SrcB2.CAR, ca.number(), "close", Map.of(), e.buyer).status());
    }

    @Test void dashboardAndSpendReports() {
        P2pEnv e = new P2pEnv();
        Doc r = published(e, Map.of());
        bid(e, r.number(), e.vendor, 5_000, 10, Map.of());
        Map<String, Object> d = e.srcB2.dashboard(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31"));
        assertEquals(1L, ((Map<?, ?>) d.get("eventsByStatus")).get("PUBLISHED"));
        assertEquals(5_000L, d.get("participationBp"), "one of two invited suppliers answered");
        Map<String, Object> sp = new SrcB2Reports(e.srcKit.core(), new com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService(e.records)).spend(null, null, "VENDOR");
        assertEquals(0L, sp.get("nonPoSpend"));
        assertThrows(PlatformException.Invalid.class, () -> new SrcB2Reports(e.srcKit.core(), new com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService(e.records)).spend(null, null, "COLOUR"));
    }
}
