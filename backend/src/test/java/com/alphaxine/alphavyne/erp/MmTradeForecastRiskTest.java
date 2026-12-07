package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmMaterialsDocTypes;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Shipment files, configurable compliance checks, landed cost (MM-011); demand forecasting and supplier-risk scoring (MM-008). Clock fixed at 2026-11-19. */
class MmTradeForecastRiskTest {
    @Test void complianceChecksAndLandedCostAllocation() {
        MmWave2Env e = MmWave2Env.inMemory();
        String v = e.partner("VENDOR"), m1 = e.material("Bolt", "EA"), m2 = e.material("Nut", "EA");
        e.refs.create("mm", MmMaterialsDocTypes.TRADE_DOC, new ReferenceService.Change("BOL", true, Map.of("name", "Bill of lading")), e.user);
        e.refs.create("mm", MmMaterialsDocTypes.TRADE_CHECK, new ReferenceService.Change("C1", true, Map.of("name", "Bill of lading present", "kind", "REQUIRED_DOCUMENT", "parameter", "BOL", "severity", "BLOCK")), e.user);
        e.refs.create("mm", MmMaterialsDocTypes.TRADE_CHECK, new ReferenceService.Change("C2", true, Map.of("name", "Local content", "kind", "MIN_LOCAL_CONTENT_BP", "parameter", "3000", "severity", "WARN")), e.user);
        e.refs.create("mm", MmMaterialsDocTypes.TRADE_CHECK, new ReferenceService.Change("C3", true, Map.of("name", "Blocked origin", "kind", "BLOCKED_ORIGINS", "parameter", "XX, YY", "severity", "BLOCK")), e.user);
        Doc s = e.create("mm", MmMaterialsDocTypes.IMPSHIP, ErpEnv.m("companyCode", "1000", "direction", "IMPORT", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "countryOfOrigin", "ZZ"),
                List.of(ErpEnv.m("material", m1, "qty", 10L, "uom", "EA", "goodsValue", 60_000L, "localContentBp", 1000L), ErpEnv.m("material", m2, "qty", 30L, "uom", "EA", "goodsValue", 40_000L, "localContentBp", 6000L)));
        assertEquals(100_000L, s.amount()); assertEquals(3000L, ((Number) s.data().get("localContentBp")).longValue());
        assertThrows(PlatformException.Invalid.class, () -> e.act("mm", MmMaterialsDocTypes.IMPSHIP, s.number(), "clear", e.user), "bill of lading missing blocks clearing");
        e.engine.transition("mm", MmMaterialsDocTypes.IMPSHIP, s.number(), "document", ErpEnv.m("type", "BOL", "reference", "B-77"), e.user);
        List<Map<String, Object>> r = e.trade.checks(s.number());
        assertEquals(3, r.size()); assertTrue(r.stream().allMatch(x -> "PASS".equals(x.get("result"))));
        assertEquals("CLEARED", e.act("mm", MmMaterialsDocTypes.IMPSHIP, s.number(), "clear", e.user).status());
        // landed cost: 10001 by value 60/40, by quantity 10/30; parts add up exactly
        Doc a = e.create("mm", MmMaterialsDocTypes.LANDEDCOST, ErpEnv.m("shipment", s.number(), "docDate", "2026-11-19", "currency", "INR", "basis", "VALUE"), List.of(ErpEnv.m("costType", "freight", "amount", 10_001L)));
        e.act("mm", MmMaterialsDocTypes.LANDEDCOST, a.number(), "post", e.user);
        Doc b = e.create("mm", MmMaterialsDocTypes.LANDEDCOST, ErpEnv.m("shipment", s.number(), "docDate", "2026-11-19", "currency", "INR", "basis", "QUANTITY"), List.of(ErpEnv.m("costType", "insurance", "amount", 400L)));
        e.act("mm", MmMaterialsDocTypes.LANDEDCOST, b.number(), "post", e.user);
        Map<String, Object> lc = e.trade.landedCost(s.number());
        assertEquals(10_401L, ((Number) lc.get("costTotal")).longValue()); assertEquals(110_401L, ((Number) lc.get("landedValue")).longValue());
        @SuppressWarnings("unchecked") List<Map<String, Object>> lines = (List<Map<String, Object>>) lc.get("lines");
        assertEquals(6_001L + 100L, ((Number) lines.get(0).get("costTotal")).longValue()); assertEquals(4_000L + 300L, ((Number) lines.get(1).get("costTotal")).longValue());
        // currency mismatch refused
        assertThrows(PlatformException.Invalid.class, () -> e.create("mm", MmMaterialsDocTypes.LANDEDCOST, ErpEnv.m("shipment", s.number(), "docDate", "2026-11-19", "currency", "USD", "basis", "VALUE"), List.of(ErpEnv.m("costType", "x", "amount", 1L))));
        // blocked origin
        Doc bad = e.create("mm", MmMaterialsDocTypes.IMPSHIP, ErpEnv.m("companyCode", "1000", "direction", "IMPORT", "vendor", v, "docDate", "2026-11-19", "currency", "INR", "countryOfOrigin", "yy"), List.of(ErpEnv.m("material", m1, "qty", 1L, "uom", "EA", "goodsValue", 10L)));
        e.engine.transition("mm", MmMaterialsDocTypes.IMPSHIP, bad.number(), "document", ErpEnv.m("type", "BOL", "reference", "B-78"), e.user);
        assertThrows(PlatformException.Invalid.class, () -> e.act("mm", MmMaterialsDocTypes.IMPSHIP, bad.number(), "clear", e.user));
        e.p.config().values.put("mm.trade.block_clearance_on_failed_check", false);
        assertEquals("CLEARED", e.act("mm", MmMaterialsDocTypes.IMPSHIP, bad.number(), "clear", e.user).status());
    }

    @Test void forecastMethodsBacktestAndStubProvider() {
        MmWave2Env e = MmWave2Env.inMemory();
        List<Long> flat = List.of(10_000L, 10_000L, 10_000L, 10_000L);
        List<String> mo = List.of("2026-08", "2026-09", "2026-10", "2026-11");
        Map<String, Object> f = e.forecast.forecastSeries("M", "1010", flat, mo, "MOVING_AVERAGE", 2);
        assertEquals(10_000L, ((Number) ((Map<?, ?>) ((List<?>) f.get("forecast")).get(0)).get("qtyMilli")).longValue());
        assertEquals("2026-12", ((Map<?, ?>) ((List<?>) f.get("forecast")).get(0)).get("month")); assertEquals(0L, ((Number) f.get("backtestMaeMilli")).longValue());
        Map<String, Object> t = e.forecast.forecastSeries("M", "1010", List.of(10_000L, 20_000L, 30_000L, 40_000L), mo, "ML", 1);
        assertEquals(50_000L, ((Number) ((Map<?, ?>) ((List<?>) t.get("forecast")).get(0)).get("qtyMilli")).longValue()); assertTrue(String.valueOf(t.get("note")).contains("Stub"));
        // seasonal needs a full season (12 months by default)
        assertThrows(PlatformException.Invalid.class, () -> e.forecast.forecastSeries("M", "1010", flat, mo, "SEASONAL", 1));
        List<Long> two = new java.util.ArrayList<>();
        List<String> months = new java.util.ArrayList<>();
        for (int i = 0; i < 24; i++) { two.add(i % 12 == 5 ? 30_000L : 10_000L); months.add(java.time.YearMonth.of(2025, 1).plusMonths(i).toString()); }
        Map<String, Object> sea = e.forecast.forecastSeries("M", "1010", two, months, "SEASONAL", 12);
        assertEquals(30_000L, ((Number) ((Map<?, ?>) ((List<?>) sea.get("forecast")).get(5)).get("qtyMilli")).longValue());
        assertThrows(PlatformException.Invalid.class, () -> e.forecast.forecastSeries("M", "1010", List.of(0L, 0L), List.of("2026-10", "2026-11"), "EXPONENTIAL", 1), "no history");
    }

    @Test void supplierRiskCombinesSignalsAndRenormalises() {
        MmWave2Env e = MmWave2Env.inMemory();
        String v = e.partner("VENDOR");
        Map<String, Object> none = e.supplierRisk.score(v);
        assertEquals("UNKNOWN", none.get("tier"));
        e.refs.create("mm", MmMaterialsDocTypes.EXTRISK, new ReferenceService.Change(v, true, Map.of("name", "Feed", "score", 80L, "source", "risk team")), e.user);
        Map<String, Object> hi = e.supplierRisk.score(v);
        assertEquals(80L, ((Number) hi.get("score")).longValue()); assertEquals("HIGH", hi.get("tier"));
        e.p.config().values.put("mm.supplierrisk.weight_performance_bp", 5000L);
        assertThrows(PlatformException.Invalid.class, () -> e.supplierRisk.score(v), "weights must total 10000");
    }
}
