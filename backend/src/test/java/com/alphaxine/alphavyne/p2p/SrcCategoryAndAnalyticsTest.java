package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.internal.service.PortalService;
import com.alphaxine.alphavyne.src.internal.service.SourcingService;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Category rules, sustainability and performance in the bid scoring, shortlist, should-cost, savings, ESG and the supplier's own scorecard (SRC-001, 005, 006, 008, 011, 012, 014). */
class SrcCategoryAndAnalyticsTest {
    @Test void categoryDefaultsSetTheEventTypeAndQuestionnaireAndMinBidsGuardTheAward() {
        P2pEnv e = new P2pEnv();
        SrcSourcingDepthTest h = new SrcSourcingDepthTest();
        Doc t = h.template(e);
        e.refs.create("src", SrcDocTypes.CATEGORY, new ReferenceService.Change("STEEL", true, Map.of("name", "Steel", "materials", e.steel, "defaultRfxType", "RFP", "defaultQuestionnaire", t.number(), "minBids", 2L)), e.finance);
        Map<String, Object> hdr = new LinkedHashMap<>();
        hdr.put("companyCode", "1000"); hdr.put("plant", "1010"); hdr.put("title", "By category"); hdr.put("currency", "INR"); hdr.put("docDate", "2026-11-19"); hdr.put("deadline", "2026-12-01"); hdr.put("category", "STEEL");
        Doc rfq = e.engine.create("src", SrcDocTypes.RFQ, hdr, List.of(Data.mapOf("material", e.steel, "qty", 10, "uom", "KG")), e.buyer);
        assertEquals("RFP", Data.str(rfq.data(), "rfxType"), "the category's default event type applies");
        assertEquals(t.number(), Data.str(rfq.data(), "questionnaire"), "and its default questionnaire");
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        String b = h.bid(e, rfq.number(), e.vendor, 5_000);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.buyer);
        PlatformException.Invalid ex = assertThrows(PlatformException.Invalid.class, () -> e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", b, "contractValidTo", "2027-12-31"), e.buyer));
        assertTrue(ex.getMessage().contains("at least 2 bids"), ex.getMessage());
        assertEquals("AWARDED", e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "award", Map.of("bid", b, "contractValidTo", "2027-12-31", "justification", "only one qualified source"), e.buyer).status());
    }

    @Test void sustainabilityAndPastPerformanceWeightsEnterTheComparison() {
        P2pEnv e = new P2pEnv();
        e.config.values.put("src.score.weight_price_bp", 4000L); e.config.values.put("src.score.weight_technical_bp", 2000L); e.config.values.put("src.score.weight_delivery_bp", 1000L);
        e.config.values.put("src.score.weight_sustainability_bp", 2000L); e.config.values.put("src.score.weight_performance_bp", 1000L);
        e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor, "country", "IN", "esgScore", 90), null, e.buyer);
        e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor2, "country", "IN", "esgScore", 10), null, e.buyer);
        SrcSourcingDepthTest h = new SrcSourcingDepthTest();
        Doc rfq = h.event(e, "RFQ", null, e.vendor, e.vendor2);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "publish", Map.of(), e.buyer);
        h.bid(e, rfq.number(), e.vendor, 5_000);
        h.bid(e, rfq.number(), e.vendor2, 5_000);
        e.engine.transition("src", SrcDocTypes.RFQ, rfq.number(), "close", Map.of(), e.buyer);
        SourcingService.Comparison c = e.sourcing.compare(rfq.number());
        SourcingService.BidRow first = c.bids().stream().filter(x -> x.rank() != null && x.rank() == 1).findFirst().orElseThrow();
        assertEquals(e.vendor, first.vendor(), "same price and lead time: the better ESG score wins");
        assertEquals(9_000L, first.sustainabilityScoreBp());
        assertEquals(c.bids().stream().filter(x -> x.vendor().equals(e.vendor2)).findFirst().orElseThrow().sustainabilityScoreBp(), 1_000L);
        // weights that do not add up to 100% are refused
        e.config.values.put("src.score.weight_performance_bp", 500L);
        assertThrows(PlatformException.Invalid.class, () -> e.sourcing.compare(rfq.number()));
    }

    @Test void shortlistRanksQualifiedSuppliersWithReasonsAndShouldCostAddsUpInIntegers() {
        P2pEnv e = new P2pEnv();
        e.refs.create("src", SrcDocTypes.CATEGORY, new ReferenceService.Change("STEEL", true, Map.of("name", "Steel", "materials", e.steel)), e.finance);
        Doc good = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor, "country", "IN", "category", "STEEL"), null, e.buyer);
        Doc flagged = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor2, "country", "IN", "category", "STEEL", "complianceFlag", true), null, e.buyer);
        e.engine.transition("src", SrcDocTypes.SUPPROFILE, good.number(), "qualify", Map.of(), e.approver);
        List<Map<String, Object>> list = e.srcKit.insight().shortlist(e.steel, null, 5);
        assertEquals(e.vendor, list.get(0).get("vendor"));
        assertEquals(e.vendor2, list.get(1).get("vendor"));
        assertTrue(String.valueOf(list.get(1).get("reasons")).contains("open compliance concern"), "every point has a reason: " + list);
        // a supplier for another category is not suggested
        assertEquals(2, e.srcKit.insight().shortlist(null, "STEEL", 10).size());
        Map<String, Object> sc = e.srcKit.insight().shouldCost(4_000, 500, 1_000, 1_500, 500);
        // base 4500; overhead 10% = 450; margin 15% of 4950 = 742.5 -> 743; logistics 5% of 5693 = 284.65 -> 285
        assertEquals(450L, sc.get("overhead")); assertEquals(743L, sc.get("margin")); assertEquals(285L, sc.get("logistics")); assertEquals(5_978L, sc.get("shouldCost"));
        assertThrows(PlatformException.Invalid.class, () -> e.srcKit.insight().shouldCost(-1, 0, 0, 0, 0));
    }

    @Test void savingsAreRealisedFromActualOrdersAndEsgFiguresAreSpendWeightedAndStateTheirCoverage() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        Doc prof = e.engine.create("src", SrcDocTypes.SUPPROFILE, Data.mapOf("vendor", e.vendor, "country", "IN", "smallEnterprise", true, "esgScore", 80, "carbonIntensity", 200), null, e.buyer);
        Map<String, Object> sh = Data.mapOf("title", "Steel deal", "companyCode", "1000", "currency", "INR", "material", e.steel, "vendor", e.vendor, "baselineUnitPrice", 6_000L, "negotiatedUnitPrice", 5_000L, "annualQty", 1000, "startDate", "2026-11-01");
        Doc sav = e.engine.create("src", SrcDocTypes.SAVING, sh, null, e.buyer);
        assertEquals(0L, e.srcKit.insight().savings().get("negotiatedTotal"), "a draft initiative does not count");
        e.engine.transition("src", SrcDocTypes.SAVING, sav.number(), "confirm", Map.of(), e.approver);
        Map<String, Object> s = e.srcKit.insight().savings();
        assertEquals(1_000_000L, s.get("negotiatedTotal"), "(6000 - 5000) x 1000 units");
        assertEquals(0L, s.get("realisedTotal"));
        Map<String, Object> l = new LinkedHashMap<>();
        Map<String, Object> hdr = new LinkedHashMap<>();
        hdr.put("companyCode", "1000"); hdr.put("plant", "1010"); hdr.put("vendor", e.vendor); hdr.put("docDate", "2026-11-19"); hdr.put("currency", "INR");
        l.put("material", e.steel); l.put("qty", 100); l.put("uom", "KG"); l.put("unitPrice", 5_000L);
        Doc po = e.engine.create("mm", MmDocTypes.PO, hdr, List.of(l), e.buyer);
        e.act(MmDocTypes.PO, po.number(), "release", e.buyer);
        assertEquals(100_000L, e.srcKit.insight().savings().get("realisedTotal"), "100 units ordered 1000 below the baseline");
        // another vendor without a profile makes up half the spend: the figures say so
        Map<String, Object> hdr2 = new LinkedHashMap<>(hdr); hdr2.put("vendor", e.vendor2);
        Doc po2 = e.engine.create("mm", MmDocTypes.PO, hdr2, List.of(l), e.buyer);
        e.act(MmDocTypes.PO, po2.number(), "release", e.buyer);
        @SuppressWarnings("unchecked") List<Map<String, Object>> groups = (List<Map<String, Object>>) e.srcKit.insight().esg(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-12-31")).get("groups");
        Map<String, Object> ent = groups.get(0);
        assertEquals("(enterprise)", ent.get("group"));
        assertEquals(5_000L, ent.get("profileCoverageBp"), "half of the spend is with a supplier that has a profile");
        assertEquals(5_000L, ent.get("smallEnterpriseBp"));
        assertEquals(80L, ((Number) ent.get("esgScoreAvg")).longValue());
    }

    @Test void theSupplierSeesItsOwnScorecardAndNobodyElses() {
        P2pEnv e = new P2pEnv();
        e.setup(e.steel, "RM", null, null);
        SrcInsightAndPortalTest h = new SrcInsightAndPortalTest();
        Principal s1 = h.supplier(e, "sup1", e.vendor), s2 = h.supplier(e, "sup2", e.vendor2);
        Doc late = h.po(e, e.vendor, 10, 5_000, "2026-11-10", null);
        h.receive(e, late, 10);
        e.srcKit.performance().runScorecards(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-19"), null, "t");
        PortalService portal = h.portal(e);
        Map<String, Object> mine = portal.scorecard(s1);
        assertEquals(0L, ((Number) mine.get("otifBp")).longValue(), "the one due line was late");
        assertTrue(portal.scorecard(s2).get("overall") == null, "the other supplier has no scorecard and sees nothing of the first one");
        assertTrue(!mine.containsKey("flags") && !mine.containsKey("risk"), "internal flags and risk are not shown to the supplier");
        assertEquals(1, new ProcurementFactsService(e.records).orderLines(null, null).size());
    }
}
