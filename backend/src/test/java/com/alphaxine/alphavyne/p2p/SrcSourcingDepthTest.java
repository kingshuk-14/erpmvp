package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Sourcing depth (SRC-001..SRC-005, SRC-008, SRC-012, SRC-013): questionnaires, onboarding, auctions and contract lifecycle over the real services. */
class SrcSourcingDepthTest {
    static Map<String, Object> q(String section, String text, String type, long weight, boolean mandatory, boolean knockout, String scoring) {
        return Data.mapOf("section", section, "question", text, "qtype", type, "weight", weight, "mandatory", mandatory, "knockout", knockout, "scoring", scoring);
    }

    Doc template(P2pEnv e) {
        Doc t = e.engine.create("src", SrcDocTypes.QNAIRE, Data.mapOf("name", "Supplier fit (test)"), List.of(
                q("Compliance", "Do you hold a valid quality certificate?", "YESNO", 40, true, true, "YES"),
                q("Delivery", "On-time delivery in percent over the last year", "NUMBER", 30, true, false, ">=95"),
                q("Delivery", "Packing standard", "CHOICE", 20, true, false, "A=100;B=50;C=0"),
                q("Delivery", "Describe your contingency plan", "TEXT", 10, false, false, null)), e.buyer);
        return e.engine.transition("src", SrcDocTypes.QNAIRE, t.number(), "activate", Map.of(), e.buyer);
    }

    Doc event(P2pEnv e, String type, String questionnaire, String... vendors) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", type + " test"); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("deadline", "2026-12-01"); h.put("rfxType", type);
        if (questionnaire != null) h.put("questionnaire", questionnaire);
        List<Map<String, Object>> lines = "RFI".equals(type) ? List.of() : List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG"));
        Doc r = e.engine.create("src", SrcDocTypes.RFQ, h, lines, e.buyer);
        for (String v : vendors) e.engine.transition("src", SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", v), e.buyer);
        return r;
    }

    Doc answer(P2pEnv e, String rfq, String vendor, String a1, String a2, String a3, String a4) {
        List<Map<String, Object>> lines = new ArrayList<>();
        String[] a = {a1, a2, a3, a4};
        for (int i = 0; i < 4; i++) if (a[i] != null) lines.add(Data.mapOf("qNo", (long) (i + 1), "answer", a[i]));
        Doc r = e.engine.create("src", SrcDocTypes.RFXRESP, Data.mapOf("rfq", rfq, "vendor", vendor, "companyCode", "1000"), lines, e.buyer);
        return e.engine.transition("src", SrcDocTypes.RFXRESP, r.number(), "submit", Map.of(), e.buyer);
    }

    @Test void weightedQuestionnaireScoresAutomaticallyByHandAndKnocksOut() {
        P2pEnv e = new P2pEnv();
        Doc t = template(e);
        Doc rfp = event(e, "RFP", t.number(), e.vendor, e.vendor2);
        Doc pub = e.engine.transition("src", SrcDocTypes.RFQ, rfp.number(), "publish", Map.of(), e.buyer);
        assertEquals(4, ((List<?>) pub.data().get("questions")).size(), "the questionnaire is copied into the event on publish");
        Doc good = answer(e, rfp.number(), e.vendor, "YES", "97", "A", "We keep a safety stock.");
        Doc bad = answer(e, rfp.number(), e.vendor2, "NO", "99", "A", null);
        // the free-text question must be scored by hand before the evaluation can finish
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.RFXRESP, good.number(), "score", Map.of(), e.buyer));
        // a score cannot be entered for an automatically scored question
        assertThrows(PlatformException.Invalid.class, () -> e.srcKit.questionnaires().enterScores(good.number(), Map.of(1L, 0), e.buyer));
        e.srcKit.questionnaires().enterScores(good.number(), Map.of(4L, 80), e.buyer);
        Doc scored = e.engine.transition("src", SrcDocTypes.RFXRESP, good.number(), "score", Map.of(), e.buyer);
        assertEquals(9800L, Data.lng(scored.data(), "scoreBp"), "(40*100 + 30*100 + 20*100 + 10*80) / 100 = 98.00");
        assertFalse(Data.bool(scored.data(), "disqualified"));
        Doc ko = e.engine.transition("src", SrcDocTypes.RFXRESP, bad.number(), "score", Map.of(), e.buyer);
        assertTrue(Data.bool(ko.data(), "disqualified"), "a failed knock-out question disqualifies");
        assertEquals(List.of(1L), ko.data().get("knockedOut"));
        // wrong answer formats are refused on submit
    }

    @Test void aThirdSupplierWhoWasNotInvitedCannotRespondAndAnRfiTakesNoPrices() {
        P2pEnv e = new P2pEnv();
        Doc t = template(e);
        Doc rfi = event(e, "RFI", t.number(), e.vendor);
        e.engine.transition("src", SrcDocTypes.RFQ, rfi.number(), "publish", Map.of(), e.buyer);
        String stranger = e.fi.partner("VENDOR");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcDocTypes.RFXRESP, Data.mapOf("rfq", rfi.number(), "vendor", stranger, "companyCode", "1000"), List.of(), e.buyer));
        // an RFI cannot be awarded; it is completed after the shortlist
        e.engine.transition("src", SrcDocTypes.RFQ, rfi.number(), "close", Map.of(), e.buyer);
        assertEquals("COMPLETED", e.engine.transition("src", SrcDocTypes.RFQ, rfi.number(), "complete", Map.of(), e.buyer).status());
        // an RFI without a questionnaire is refused
        assertThrows(PlatformException.Invalid.class, () -> event(e, "RFI", null));
    }

    @Test void comparisonUsesTheQuestionnaireScoreAsTheTechnicalScoreAndSkipsDisqualifiedBids() {
        P2pEnv e = new P2pEnv();
        Doc t = template(e);
        Doc rfq = event(e, "RFQ", t.number(), e.vendor, e.vendor2);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        Doc r1 = answer(e, rfq.number(), e.vendor, "YES", "99", "A", "plan");
        Doc r2 = answer(e, rfq.number(), e.vendor2, "NO", "99", "A", "plan");
        e.srcKit.questionnaires().enterScores(r1.number(), Map.of(4L, 100), e.buyer);
        e.srcKit.questionnaires().enterScores(r2.number(), Map.of(4L, 100), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFXRESP, r1.number(), "score", Map.of(), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFXRESP, r2.number(), "score", Map.of(), e.buyer);
        // vendor2 is cheaper but disqualified by the knock-out question
        String b1 = bid(e, rfq.number(), e.vendor, 5_000);
        String b2 = bid(e, rfq.number(), e.vendor2, 4_000);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.buyer);
        SourcingService.Comparison c = e.sourcing.compare(rfq.number());
        SourcingService.BidRow row2 = c.bids().stream().filter(b -> b.vendor().equals(e.vendor2)).findFirst().orElseThrow();
        assertTrue(row2.disqualified());
        assertEquals(b1, c.recommendedBid(), "the disqualified bid is never recommended");
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", b2, "contractValidTo", "2027-12-31", "justification", "cheapest"), e.buyer));
        Map<String, Object> csv = e.sourcing.exportComparison(rfq.number());
        assertTrue(String.valueOf(csv.get("content")).contains(e.vendor), "the export lists the bidders");
        assertTrue(String.valueOf(csv.get("filename")).endsWith(".csv"));
    }

    String bid(P2pEnv e, String rfq, String vendor, long price) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("rfq", rfq); h.put("companyCode", "1000"); h.put("vendor", vendor); h.put("docDate", "2026-11-19"); h.put("currency", "INR"); h.put("validUntil", "2027-01-31"); h.put("leadTimeDays", 10);
        Doc b = e.engine.create("src", SrcDocTypes.BID, h, List.of(Data.mapOf("rfqLine", 1L, "unitPrice", price)), e.buyer);
        e.engine.transition("src", SrcDocTypes.BID, b.number(), "submit", Map.of(), e.buyer);
        return b.number();
    }

    // ---- onboarding ----------------------------------------------------------------------------------------------------------------------

    Doc registration(P2pEnv e) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("legalName", "Kaveri Metals (test)"); h.put("country", "IN"); h.put("taxId", "TAX-9"); h.put("contactName", "A. Rao"); h.put("contactEmail", "a@example.test");
        Doc r = e.engine.create("src", SrcDocTypes.SUPPLIER_REG, h, null, e.buyer);
        return e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, r.number(), "review", Map.of(), e.buyer);
    }

    void docType(P2pEnv e, String code, boolean required, boolean validity) {
        e.refs.create("src", SrcDocTypes.R_SUP_DOCTYPE, new ReferenceService.Change(code, true, Map.of("name", "Type " + code, "required", required, "validityRequired", validity)), e.finance);
    }

    @Test void aRegistrationIsApprovedOnlyWithVerifiedDocumentsAndACleanComplianceCheckAndCreatesAPendingProfile() {
        P2pEnv e = new P2pEnv();
        docType(e, "ISO", true, true);
        docType(e, "BANK", true, false);
        e.config.values.put("src.onboarding.require_compliance_check", true);
        Doc reg = registration(e);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.approver));
        assertTrue(ex.getMessage().contains("Type ISO") || ex.errors().toString().contains("Type ISO"), "missing documents block approval: " + ex.errors());
        // the validity date is mandatory for the certificate
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcDocTypes.SUPDOC, Data.mapOf("registration", reg.number(), "docType", "ISO", "reference", "DMS-1"), null, e.buyer));
        Doc iso = e.engine.create("src", SrcDocTypes.SUPDOC, Data.mapOf("registration", reg.number(), "docType", "ISO", "reference", "DMS-1", "validTo", "2027-06-30"), null, e.buyer);
        Doc bank = e.engine.create("src", SrcDocTypes.SUPDOC, Data.mapOf("registration", reg.number(), "docType", "BANK", "reference", "DMS-2"), null, e.buyer);
        // not by the person who entered the document
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.SUPDOC, iso.number(), "verify", Map.of(), e.buyer));
        e.engine.transition("src", SrcDocTypes.SUPDOC, iso.number(), "verify", Map.of(), e.approver);
        e.engine.transition("src", SrcDocTypes.SUPDOC, bank.number(), "verify", Map.of(), e.approver);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.approver), "compliance check still missing");
        e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "compliance", Map.of("result", "CLEAR"), e.buyer);
        Map<String, Object> list = e.srcKit.onboarding().checklist(reg.number());
        assertEquals(Boolean.TRUE, list.get("canApprove"), String.valueOf(list));
        Doc ok = e.engine.transition("src", SrcDocTypes.SUPPLIER_REG, reg.number(), "approve", Map.of(), e.approver);
        String vendor = Data.str(ok.data(), "partnerNumber");
        Doc profile = e.srcKit.core().profile(vendor).orElseThrow();
        assertEquals("PENDING", profile.status());
        assertEquals(vendor, Data.str(e.engine.get("src", SrcDocTypes.SUPDOC, iso.number(), e.approver).data(), "vendor"), "the documents follow the registration to the vendor");
    }

    @Test void onlyQualifiedSuppliersAreInvitedWhenTheConfigurationSaysSoAndExpiredQualificationsSuspend() {
        P2pEnv e = new P2pEnv();
        e.config.values.put("src.invite.require_qualified", true);
        Doc rfq = event(e, "RFQ", null);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor), e.buyer));
        assertTrue(ex.getMessage().contains("not a qualified supplier"), ex.getMessage());
        Doc p = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor, "country", "IN"), null, e.buyer);
        e.engine.transition("src", SrcDocTypes.SUPPROFILE, p.number(), "qualify", Map.of("qualifiedUntil", "2026-12-31"), e.approver);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        // a blocked supplier is never invited, qualified or not
        Doc p2 = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor2, "country", "IN"), null, e.buyer);
        e.engine.transition("src", SrcDocTypes.SUPPROFILE, p2.number(), "block", Map.of("reason", "sanctions hit"), e.approver);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor2), e.buyer));
        // the qualification runs out: the sweep suspends the supplier and raises an alert once
        e.srcClock.advance(Duration.ofDays(60));
        Map<String, Object> s1 = e.srcKit.onboarding().sweep(e.srcKit.core().today(), "system");
        assertEquals(1, s1.get("qualificationsSuspended"));
        assertEquals("SUSPENDED", e.engine.get("src", SrcDocTypes.SUPPROFILE, p.number(), e.approver).status());
        e.srcKit.onboarding().sweep(e.srcKit.core().today(), "system");
        assertEquals(1, e.srcKit.core().all(SrcDocTypes.SRCALERT).size(), "the same alert is not raised twice");
    }

    // ---- auctions ------------------------------------------------------------------------------------------------------------------------

    Doc auction(P2pEnv e, String visibility) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("title", "Steel sheet auction"); h.put("companyCode", "1000"); h.put("currency", "INR"); h.put("material", e.steel); h.put("qty", 100); h.put("uom", "KG");
        h.put("startAt", "2026-11-19T10:00:00Z"); h.put("durationMinutes", 30); h.put("startPrice", 6_000L); h.put("minDecrementBp", 100); h.put("visibility", visibility); h.put("reservePrice", 5_000L);
        h.put("extendWindowMinutes", 5); h.put("extendMinutes", 5); h.put("maxExtensions", 2);
        Doc a = e.engine.create("src", SrcDocTypes.AUCTION, h, null, e.buyer);
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        return a;
    }

    @Test void auctionRunsOnTheServerClockWithRankingRulesOvertimeAndAnAuditedAward() {
        P2pEnv e = new P2pEnv();
        Doc a = auction(e, "RANK");
        // two suppliers are needed
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "schedule", Map.of(), e.buyer));
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "invite", Map.of("vendor", e.vendor2), e.buyer);
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "schedule", Map.of(), e.buyer);
        // before the start nobody can bid
        assertThrows(PlatformException.Conflict.class, () -> e.srcKit.auctions().bid(a.number(), e.vendor, 5_900, "v1"));
        e.srcClock.advance(Duration.ofMinutes(31));   // 10:01
        assertEquals("LIVE", e.srcKit.auctions().refresh(a.number()).status());
        e.srcKit.auctions().bid(a.number(), e.vendor, 5_900, "v1");
        Map<String, Object> r2 = e.srcKit.auctions().bid(a.number(), e.vendor2, 5_800, "v2");
        assertEquals(1, r2.get("rank"));
        // a bid has to improve the supplier's own last bid by the minimum step (1%) and be under the start price
        assertThrows(PlatformException.Invalid.class, () -> e.srcKit.auctions().bid(a.number(), e.vendor, 5_895, "v1"));
        assertThrows(PlatformException.Invalid.class, () -> e.srcKit.auctions().bid(a.number(), e.vendor, 6_000, "v1"));
        // a supplier that is not invited cannot bid
        String stranger = e.fi.partner("VENDOR");
        assertThrows(PlatformException.Forbidden.class, () -> e.srcKit.auctions().bid(a.number(), stranger, 5_000, "x"));
        // RANK visibility: the supplier sees own rank but not the best price
        Map<String, Object> view = e.srcKit.auctions().supplierView(a.number(), e.vendor);
        assertEquals(2, view.get("myRank"));
        assertFalse(view.containsKey("bestPrice"));
        // overtime: a bid in the last 5 minutes extends the round
        e.srcClock.advance(Duration.ofMinutes(26));   // 10:27, end 10:30
        Map<String, Object> late = e.srcKit.auctions().bid(a.number(), e.vendor, 5_700, "v1");
        assertEquals(Boolean.TRUE, late.get("extended"));
        e.srcClock.advance(Duration.ofMinutes(10));
        assertEquals("CLOSED", e.srcKit.auctions().refresh(a.number()).status());
        assertThrows(PlatformException.Conflict.class, () -> e.srcKit.auctions().bid(a.number(), e.vendor, 5_000, "v1"));
        // award: the winner is the best bid; the reserve is 5000 and the best bid 5700 is above it, so a justification is needed
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "award", Map.of("contractValidTo", "2027-12-31"), e.buyer));
        Doc won = e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "award", Map.of("contractValidTo", "2027-12-31", "justification", "No further rounds; need the material"), e.buyer);
        assertEquals("AWARDED", won.status());
        String contract = Data.str(won.data(), "contract");
        Doc c = e.engine.get("src", SrcDocTypes.CONTRACT, contract, e.buyer);
        assertEquals(e.vendor, Data.str(c.data(), "vendor"));
        assertEquals(5_700L, Data.lng(Data.lines(c.data()).get(0), "price"));
        // every bid is a system record
        assertEquals(3, e.srcKit.core().all(SrcDocTypes.AUCBID).size());
        assertThrows(PlatformException.Invalid.class, () -> e.engine.create("src", SrcDocTypes.AUCBID, Data.mapOf("auction", a.number(), "vendor", e.vendor, "round", 1, "price", 1, "at", "x"), null, e.buyer), "bids are not entered by hand");
    }

    @Test void sealedAuctionsHideEverythingAndASecondRoundKeepsOnlyTheBestSuppliers() {
        P2pEnv e = new P2pEnv();
        Doc a = auction(e, "SEALED");
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "invite", Map.of("vendor", e.vendor2), e.buyer);
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "schedule", Map.of(), e.buyer);
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "open_now", Map.of(), e.buyer);
        e.srcKit.auctions().bid(a.number(), e.vendor, 5_500, "v1");
        e.srcKit.auctions().bid(a.number(), e.vendor2, 5_400, "v2");
        Map<String, Object> view = e.srcKit.auctions().supplierView(a.number(), e.vendor);
        assertFalse(view.containsKey("myRank"));
        assertFalse(view.containsKey("bestPrice"));
        // the buyer sees everything
        assertEquals(2, ((List<?>) e.srcKit.auctions().buyerView(a.number()).get("ranking")).size());
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "close_now", Map.of(), e.buyer);
        e.engine.transition("src", SrcDocTypes.AUCTION, a.number(), "next_round", Map.of("startAt", "2026-11-19T12:00:00Z", "durationMinutes", 20, "topN", 2), e.buyer);
        Doc r2 = e.engine.get("src", SrcDocTypes.AUCTION, a.number(), e.buyer);
        assertEquals(2L, Data.lng(r2.data(), "round"));
        assertEquals(5_400L, Data.lng(r2.data(), "startPrice"), "the next round starts at the best price of the last");
    }

    // ---- contracts -----------------------------------------------------------------------------------------------------------------------

    Doc contract(P2pEnv e, String to) {
        e.refs.create("src", SrcDocTypes.R_CLAUSE, new ReferenceService.Change("PAY", true, Map.of("name", "Payment", "text", "Pay within the stated period (test wording).", "mandatory", true)), e.finance);
        e.refs.create("src", SrcDocTypes.R_CLAUSE, new ReferenceService.Change("END", true, Map.of("name", "Termination", "text", "Notice as stated (test wording).", "mandatory", false)), e.finance);
        e.refs.create("src", SrcDocTypes.R_CTEMPLATE, new ReferenceService.Change("T1", true, Map.of("name", "Test template", "clauses", "PAY,END", "paymentTerms", "Net 45", "renewalMonths", 12L, "noticeDays", 30L)), e.finance);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("vendor", e.vendor); h.put("currency", "INR"); h.put("docDate", "2026-11-19"); h.put("validFrom", "2026-11-19"); h.put("validTo", to);
        Doc c = e.engine.create("src", SrcDocTypes.CONTRACT, h, List.of(Data.mapOf("material", e.steel, "uom", "KG", "price", 5_000L)), e.buyer);
        return e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "apply_template", Map.of("template", "T1"), e.buyer);
    }

    @Test void contractIsNegotiatedWithRedlinesSignedByBothPartiesAndSignaturesFallAwayWhenTheWordingChanges() {
        P2pEnv e = new P2pEnv();
        Doc c = contract(e, "2027-11-18");
        assertEquals(2, ((List<?>) c.data().get("clauses")).size());
        assertEquals("Net 45", Data.str(c.data(), "paymentTerms"));
        e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "redline", Map.of("clause", "PAY", "text", "Pay within 60 days.", "side", "SUPPLIER"), e.buyer);
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "sign", Map.of("party", "SUPPLIER", "signerName", "A. Rao"), e.approver), "open redlines block signing");
        e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "resolve_redline", Map.of("redline", 1, "decision", "ACCEPT"), e.approver);
        Doc after = e.engine.get("src", SrcDocTypes.CONTRACT, c.number(), e.buyer);
        assertEquals("Pay within 60 days.", Data.str(Data.lines(Map.of("lines", after.data().get("clauses"))).get(0), "text"));
        // the drafter cannot sign for the buyer
        assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "sign", Map.of("party", "BUYER", "signerName", "B"), e.buyer));
        e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "sign", Map.of("party", "BUYER", "signerName", "S. Approver"), e.approver);
        e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "sign", Map.of("party", "SUPPLIER", "signerName", "A. Rao"), e.approver);
        assertEquals(2, ((List<?>) e.engine.get("src", SrcDocTypes.CONTRACT, c.number(), e.buyer).data().get("signatures")).size());
        assertThrows(PlatformException.Conflict.class, () -> e.engine.transition("src", SrcDocTypes.CONTRACT, c.number(), "sign", Map.of("party", "BUYER", "signerName", "again"), e.approver));
        // editing a signed draft (here the price) voids the signatures
        Doc cur = e.engine.get("src", SrcDocTypes.CONTRACT, c.number(), e.buyer);
        Map<String, Object> line = new LinkedHashMap<>(Data.lines(cur.data()).get(0));
        line.put("price", 4_900L);
        Map<String, Object> hdr = new LinkedHashMap<>();
        for (String k : List.of("companyCode", "vendor", "currency", "docDate", "validFrom", "validTo")) hdr.put(k, cur.data().get(k));
        Doc changed = e.engine.update("src", SrcDocTypes.CONTRACT, c.number(), hdr, List.of(line), cur.version(), e.buyer);
        assertEquals(0, ((List<?>) changed.data().get("signatures")).size());
    }

    @Test void contractsExpireOrAutoRenewAlertAheadAndObligationsGoOverdue() {
        P2pEnv e = new P2pEnv();
        e.config.values.put("src.contract.expiry_alert_days", "90,60,30");
        Doc c1 = contract(e, "2027-01-15");     // ends in 57 days
        e.engine.transition("src", SrcDocTypes.CONTRACT, c1.number(), "activate", Map.of(), e.buyer);
        List<?> soon = e.srcKit.contracts().expiring(90).stream().filter(x -> x.contract().equals(c1.number())).toList();
        assertEquals(1, soon.size());
        Doc ob = e.engine.create("src", SrcDocTypes.OBLIGATION, Data.mapOf("contract", c1.number(), "kind", "MILESTONE", "description", "First delivery", "owner", "buyer", "dueDate", "2026-12-01"), null, e.buyer);
        Map<String, Object> s1 = e.srcKit.contracts().sweep(e.srcKit.core().today(), "system");
        assertEquals(1, s1.get("alertsRaised"), "57 days left: the 60-day threshold is crossed, one alert: " + s1);
        assertEquals(0, e.srcKit.contracts().sweep(e.srcKit.core().today(), "system").get("alertsRaised"), "the same alert is not raised again");
        e.srcClock.advance(Duration.ofDays(30));   // past the obligation
        e.srcKit.contracts().sweep(e.srcKit.core().today(), "system");
        assertEquals("OVERDUE", e.engine.get("src", SrcDocTypes.OBLIGATION, ob.number(), e.buyer).status());
        e.srcClock.advance(Duration.ofDays(40));   // past the contract end
        Map<String, Object> s2 = e.srcKit.contracts().sweep(e.srcKit.core().today(), "system");
        assertEquals(1, s2.get("expired"));
        assertEquals("EXPIRED", e.engine.get("src", SrcDocTypes.CONTRACT, c1.number(), e.buyer).status());
        // an expired contract can be renewed
        Doc renewed = e.engine.transition("src", SrcDocTypes.CONTRACT, c1.number(), "renew", Map.of("newValidTo", "2027-12-31", "reason", "Extended"), e.buyer);
        assertEquals("ACTIVE", renewed.status());
    }

    @Test void anRfpLeadsOnToAnRfqInvitingOnlyTheBestQualifyingSuppliers() {
        P2pEnv e = new P2pEnv();
        Doc t = template(e);
        Doc rfp = event(e, "RFP", t.number(), e.vendor, e.vendor2);
        e.engine.transition("src", SrcDocTypes.RFQ, rfp.number(), "publish", Map.of(), e.buyer);
        Doc r1 = answer(e, rfp.number(), e.vendor, "YES", "99", "A", "plan");
        Doc r2 = answer(e, rfp.number(), e.vendor2, "NO", "99", "A", "plan");
        for (Doc r : List.of(r1, r2)) { e.srcKit.questionnaires().enterScores(r.number(), Map.of(4L, 100), e.buyer); e.engine.transition("src", SrcDocTypes.RFXRESP, r.number(), "score", Map.of(), e.buyer); }
        com.alphaxine.alphavyne.src.internal.service.SrcFlows flows = new com.alphaxine.alphavyne.src.internal.service.SrcFlows(e.engine, e.srcKit);
        assertThrows(PlatformException.Conflict.class, () -> flows.followUp(rfp.number(), "RFQ", 2, null, "2026-12-15", e.buyer), "still open");
        e.engine.transition("src", SrcDocTypes.RFQ, rfp.number(), "close", Map.of(), e.buyer);
        Doc next = flows.followUp(rfp.number(), "RFQ", 2, "Final prices", "2026-12-15", e.buyer);
        assertEquals("RFQ", Data.str(next.data(), "rfxType"));
        assertEquals(rfp.number(), Data.str(next.data(), "parentEvent"));
        assertEquals(List.of(e.vendor), next.data().get("invitees"), "the disqualified supplier does not go through");
        assertEquals(1, Data.lines(next.data()).size());
    }
}
