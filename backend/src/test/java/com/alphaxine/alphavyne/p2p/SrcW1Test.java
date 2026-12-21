package com.alphaxine.alphavyne.p2p;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.api.MmW1;
import com.alphaxine.alphavyne.mm.internal.service.ProcurementFactsService;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.security.Principal;
import com.alphaxine.alphavyne.src.api.SrcB2;
import com.alphaxine.alphavyne.src.api.SrcDocTypes;
import com.alphaxine.alphavyne.src.api.SrcW1;
import com.alphaxine.alphavyne.src.internal.service.SrcW1Service;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave W1 sourcing over the real services: alternates (SRC-003), technical-only bid view (SRC-007), award optimiser (SRC-011), supplier surveys (SRC-025), rate-card consumption (SRC-037), spend by cost object (SRC-040), task plan (SRC-002). */
class SrcW1Test {
    static final String TODAY = "2026-11-19";

    Doc event(P2pEnv e, Map<String, Object> extra, List<Map<String, Object>> lines) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("title", "W1 event"); h.put("currency", "INR"); h.put("docDate", TODAY); h.put("deadline", TODAY);
        h.putAll(extra);
        return e.engine.create("src", SrcDocTypes.RFQ, h, lines, e.buyer);
    }

    Doc act(P2pEnv e, String kind, String no, String action, Map<String, Object> p, Principal by) { return e.engine.transition("src", kind, no, action, p, by); }

    Doc bid(P2pEnv e, String rfq, String vendor, long... prices) {
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("rfq", rfq); h.put("companyCode", "1000"); h.put("vendor", vendor); h.put("docDate", TODAY); h.put("currency", "INR"); h.put("validUntil", "2027-01-31"); h.put("leadTimeDays", 7);
        List<Map<String, Object>> lines = new java.util.ArrayList<>();
        for (int i = 0; i < prices.length; i++) lines.add(Data.mapOf("rfqLine", (long) (i + 1), "unitPrice", prices[i]));
        Doc b = e.engine.create("src", SrcDocTypes.BID, h, lines, e.buyer);
        return act(e, SrcDocTypes.BID, b.number(), "submit", Map.of(), e.buyer);
    }

    Doc published(P2pEnv e, Map<String, Object> extra, List<Map<String, Object>> lines) {
        Doc r = event(e, extra, lines);
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor), e.buyer);
        act(e, SrcDocTypes.RFQ, r.number(), "invite", Map.of("vendor", e.vendor2), e.buyer);
        return act(e, SrcDocTypes.RFQ, r.number(), "publish", Map.of(), e.buyer);
    }

    SrcW1Service svc(P2pEnv e) { return new SrcW1Service(e.srcKit.core(), e.srcB2, new ProcurementFactsService(e.records)); }

    @Test void alternatesMustPointAtAnotherPlainLineOfTheSameEvent() {
        P2pEnv e = new P2pEnv();
        assertThrows(PlatformException.Invalid.class, () -> event(e, Map.of(), List.of(Data.mapOf("material", e.steel, "qty", 10, "uom", "KG", "alternateOf", 7L))), "no such line");
        assertThrows(PlatformException.Invalid.class, () -> event(e, Map.of(), List.of(Data.mapOf("material", e.steel, "qty", 10, "uom", "KG"), Data.mapOf("material", e.steel, "qty", 10, "uom", "KG", "alternateOf", 2L))), "itself");
        Doc ok = event(e, Map.of(), List.of(Data.mapOf("material", e.steel, "qty", 10, "uom", "KG", "attributes", "Grade A"), Data.mapOf("material", e.steel, "qty", 10, "uom", "KG", "alternateOf", 1L)));
        assertEquals(1L, Data.lng(Data.lines(ok.data()).get(1), "alternateOf"));
    }

    @Test void theTechnicalViewShowsNoPricesAndOnlyAfterTheTechnicalOpening() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(SrcB2.CFG_SEALED, true);
        Doc r = published(e, Map.of("sealed", true, "twoEnvelope", true), List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG")));
        bid(e, r.number(), e.vendor, 5_000);
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        assertThrows(PlatformException.Conflict.class, () -> svc(e).technicalView(r.number()), "not opened yet");
        act(e, SrcDocTypes.RFQ, r.number(), "open_bids", Map.of("envelope", "TECHNICAL"), e.buyer);
        assertThrows(PlatformException.Conflict.class, () -> svc(e).technicalView(r.number()), "one opener is not enough");
        act(e, SrcDocTypes.RFQ, r.number(), "open_bids", Map.of("envelope", "TECHNICAL"), e.approver);
        Map<String, Object> v = svc(e).technicalView(r.number());
        assertEquals(false, v.get("commercialOpened"));
        String text = v.get("bids").toString();
        assertTrue(!text.contains("unitPrice") && !text.contains("total") && !text.contains("5000"), text);
        assertEquals(1, ((List<?>) v.get("bids")).size());
    }

    @Test void theOptimiserSpreadsLinesWithinTheShareAndSupplierLimits() {
        P2pEnv e = new P2pEnv();
        Doc r = published(e, Map.of(), List.of(Data.mapOf("material", e.steel, "qty", 100, "uom", "KG"), Data.mapOf("material", e.steel, "qty", 50, "uom", "KG")));
        Doc a = bid(e, r.number(), e.vendor, 5_000, 4_000), b = bid(e, r.number(), e.vendor2, 5_500, 4_500);
        act(e, SrcDocTypes.RFQ, r.number(), "close", Map.of(), e.buyer);
        Map<String, Object> all = svc(e).optimise(r.number(), 10_000, 0);
        assertEquals(100L * 5_000 + 50L * 4_000, Data.lng(all, "totalValue"));
        assertEquals(0L, Data.lng(all, "costOfLimits"));
        Map<String, Object> capped = svc(e).optimise(r.number(), 6_000, 0);
        assertEquals(60L * 5_000 + 40L * 5_500 + 30L * 4_000 + 20L * 4_500, Data.lng(capped, "totalValue"), "60 % to the cheapest and 40 % to the next, per line");
        assertEquals(4, ((List<?>) capped.get("splitAwardLines")).size());
        Map<String, Object> one = svc(e).optimise(r.number(), 6_000, 1);
        assertEquals(2, ((List<?>) one.get("unallocated")).size(), "one supplier at 60 % leaves 40 % of each line unallocated");
        assertThrows(PlatformException.Invalid.class, () -> svc(e).optimise(r.number(), 0, 0));
        assertEquals(List.of(a.number(), b.number()).size(), ((List<?>) capped.get("suppliers")).size());
    }

    @Test void surveysAverageByCriterion() {
        P2pEnv e = new P2pEnv();
        for (long s : new long[] {80, 90}) {
            Doc d = e.engine.create("src", SrcW1.SURVEY, Map.of("vendor", e.vendor, "period", "2026-H2", "surveyDate", TODAY), List.of(Data.mapOf("criterion", "quality", "score", s), Data.mapOf("criterion", "delivery", "score", 70L)), e.buyer);
            act(e, SrcW1.SURVEY, d.number(), "submit", Map.of(), e.buyer);
        }
        Map<String, Object> r = svc(e).surveyScores(e.vendor);
        assertEquals(2L, Data.lng(r, "surveys"));
        assertEquals(850L, Data.lng(((List<Map<String, Object>>) r.get("rows")).get(0), "average"), "quality 85.0 in tenths");
        assertEquals(775L, Data.lng(r, "overallAverage"));
    }

    @Test void costObjectSpendAndTheTaskPlan() {
        P2pEnv e = new P2pEnv();
        e.config.values.put(MmW1.CFG_LINE_COST_OBJECTS, true);
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("companyCode", "1000"); h.put("plant", "1010"); h.put("vendor", e.vendor); h.put("docDate", TODAY); h.put("currency", "INR");
        Doc po = e.engine.create("mm", MmDocTypes.PO, h, List.of(Data.mapOf("material", e.steel, "qty", 10, "uom", "KG", "unitPrice", 1_000L, "costObjectType", "COST_CENTER", "costObject", "CC-1"), Data.mapOf("material", e.steel, "qty", 5, "uom", "KG", "unitPrice", 1_000L, "internalOrder", "IO-9")), e.buyer);
        e.act(MmDocTypes.PO, po.number(), "release", e.buyer);
        Map<String, Object> r = svc(e).costObjectSpend(null, null, null, null);
        assertEquals(2, ((List<?>) r.get("rows")).size());
        Map<String, Object> drill = svc(e).costObjectSpend(null, null, "COST_CENTER", "CC-1");
        assertEquals(10_000L, Data.lng(((List<Map<String, Object>>) drill.get("rows")).get(0), "open"));
        assertEquals(1, ((List<?>) drill.get("lines")).size());
        Doc rfq = event(e, Map.of(), List.of(Data.mapOf("material", e.steel, "qty", 10, "uom", "KG")));
        Doc t = e.engine.create("src", SrcW1.TASK, Map.of("rfq", rfq.number(), "title", "Collect NDAs", "owner", "buyer", "dueDate", "2026-12-01"), List.of(), e.buyer);
        assertEquals("DONE", act(e, SrcW1.TASK, t.number(), "done", Map.of(), e.buyer).status());
    }
}
