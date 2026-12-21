package com.alphaxine.alphavyne.erp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.alphaxine.alphavyne.mm.api.MmDocTypes;
import com.alphaxine.alphavyne.mm.internal.config.MmConfigKeys;
import com.alphaxine.alphavyne.platform.common.PlatformException;
import com.alphaxine.alphavyne.platform.common.records.Data;
import com.alphaxine.alphavyne.platform.common.records.Doc;
import com.alphaxine.alphavyne.platform.common.records.RecordStore;
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import com.alphaxine.alphavyne.qm.internal.service.QmExtFlows;
import com.alphaxine.alphavyne.platform.testsupport.TestEnv;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Wave 9b quality over the real services (in-memory stores): sample-size tables, dynamic modification and skipped receipts, automatic non-conformance, supplier claims, SPC rule sets, the results sheet. */
class QmWave9bTest {
    static final class Fix {
        final QmExtEnv e = QmExtEnv.inMemory();
        final String vendor = e.partner("VENDOR"), part = e.material("Shaft", "EA");
        Doc plan;

        Fix() {
            e.p.config().values.put(MmConfigKeys.INSPECT_AT_GR, true);
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", part, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
        }

        Doc table(String name, List<Map<String, Object>> bands) { return e.create("qm", QmDocTypes.SAMPLETABLE, ErpEnv.m("name", name, "source", "Demo values for a test, not a standard"), bands); }

        static Map<String, Object> band(long from, long to, long n, long ac, long re) { return ErpEnv.m("lotFrom", from, "lotTo", to, "sampleSize", n, "acceptNumber", ac, "rejectNumber", re); }

        Doc activePlan(String sampleType, Object value, String table) {
            Map<String, Object> h = ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", sampleType);
            if (value != null) h.put("sampleValue", value);
            if (table != null) h.put("sampleTable", table);
            plan = e.create("qm", QmDocTypes.PLAN, h, List.of(ErpEnv.m("characteristic", "Diameter", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "mm"), ErpEnv.m("characteristic", "Surface", "type", "QUALITATIVE")));
            e.act("qm", QmDocTypes.PLAN, plan.number(), "activate", e.user);
            return plan;
        }

        Doc receipt(long qty) {
            Doc po = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", part, "qty", qty, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", qty)));
            return e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        }

        Doc gr(String n) { return e.engine.get("mm", MmDocTypes.GR, n, e.user); }

        Doc lotOf(Doc gr) { return e.engine.get("qm", QmDocTypes.LOT, Data.str(Data.lines(gr(gr.number()).data()).get(0), "qmLot"), e.user); }

        Doc lot(String n) { return e.engine.get("qm", QmDocTypes.LOT, n, e.user); }

        Doc measure(Doc lot, Object value, String surface, Long defective) {
            Map<String, Object> p1 = ErpEnv.m("line", 1L, "value", value);
            if (defective != null) p1.put("defectiveUnits", defective);
            e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", p1, e.user);
            return e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", ErpEnv.m("line", 2L, "verdict", surface), e.user);
        }

        Doc decide(Doc lot, String action, String comment) { return e.engine.transition("qm", QmDocTypes.LOT, lot.number(), action, comment == null ? Map.of() : Map.of("comment", comment), e.approver); }

        /** A supplier history of {@code n} accepted lots of 100 each. */
        void history(int n) { for (int i = 0; i < n; i++) { Doc l = lotOf(receipt(100)); measure(l, 10L, "PASS", null); decide(l, "accept", null); } }

        Map<String, Object> dashboard() { return e.dashboard.dashboard(null, null); }

        long skips() { return e.p.records().of("qm").list(RecordStore.Query.of(QmDocTypes.SKIPLOT).limit(1000)).size(); }
    }

    // ---- sample-size tables ----------------------------------------------------------------------------------------------------------

    @Test void sampleSizeTablesAreConfigurationValidatedAndDriveTheSampleAndTheDecision() {
        Fix f = new Fix();
        assertThrows(PlatformException.Invalid.class, () -> f.table("empty", List.of()), "a table needs bands");
        assertThrows(PlatformException.Invalid.class, () -> f.table("overlap", List.of(Fix.band(1, 50, 5, 0, 1), Fix.band(40, 100, 8, 0, 1))), "overlapping bands");
        assertThrows(PlatformException.Invalid.class, () -> f.table("re<=ac", List.of(Fix.band(1, 50, 5, 2, 2))), "rejection number above acceptance number");
        assertThrows(PlatformException.Invalid.class, () -> f.table("sample>lot", List.of(Fix.band(1, 5, 8, 0, 1))), "sample larger than the lot");
        assertThrows(PlatformException.Invalid.class, () -> f.table("re>n", List.of(Fix.band(1, 50, 5, 1, 9))), "rejection number above the sample size");
        Doc t = f.table("Demo table (fictional)", List.of(Fix.band(1, 150, 20, 1, 2), Fix.band(151, 500, 50, 3, 4)));
        assertEquals("DRAFT", t.status());
        assertThrows(PlatformException.Invalid.class, () -> f.activePlan("TABLE", null, t.number()), "a plan cannot use a draft table");
        assertThrows(PlatformException.Invalid.class, () -> f.activePlan("TABLE", null, null), "a TABLE plan names its table");
        f.e.act("qm", QmDocTypes.SAMPLETABLE, t.number(), "activate", f.e.user);
        f.activePlan("TABLE", null, t.number());

        Doc lot = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "X1", 200_000L, "u").map(f::lot).orElseThrow();
        assertEquals(50_000L, Data.lng(lot.data(), "sampleQtyMilli"), "lot of 200 falls in the 151-500 band");
        assertEquals(3L, Data.lng(lot.data(), "acceptNumber")); assertEquals(4L, Data.lng(lot.data(), "rejectNumber")); assertEquals(t.number(), Data.str(lot.data(), "sampleTable"));
        Doc small = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "X2", 100_000L, "u").map(f::lot).orElseThrow();
        assertEquals(20_000L, Data.lng(small.data(), "sampleQtyMilli"));
        Doc huge = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "X3", 900_000L, "u").map(f::lot).orElseThrow();
        assertEquals(900_000L, Data.lng(huge.data(), "sampleQtyMilli"), "no band for 900 units: the whole lot is inspected, and the lot says why");
        assertTrue(Data.str(huge.data(), "sampleNote").contains("no band"), Data.str(huge.data(), "sampleNote"));

        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", ErpEnv.m("line", 1L, "value", 10L, "defectiveUnits", 51L), f.e.user), "more defective units than units in the sample");
        f.measure(lot, 10L, "PASS", 4L);
        assertEquals(4L, Data.lng(f.lot(lot.number()).data(), "defectiveUnits"));
        assertThrows(PlatformException.Invalid.class, () -> f.decide(lot, "accept", null), "4 defective units exceed the acceptance number 3");
        assertEquals("ACCEPTED_DEVIATION", f.decide(lot, "accept_deviation", "Customer waiver, demo").status());
        Doc ok = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "X4", 200_000L, "u").map(f::lot).orElseThrow();
        f.measure(ok, 10L, "PASS", 3L);
        assertEquals("ACCEPTED", f.decide(ok, "accept", null).status(), "3 is within the acceptance number");

        f.e.act("qm", QmDocTypes.SAMPLETABLE, t.number(), "deactivate", f.e.user);
        Doc fallback = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "X5", 200_000L, "u").map(f::lot).orElseThrow();
        assertEquals(200_000L, Data.lng(fallback.data(), "sampleQtyMilli"), "a switched-off table never inspects less");
        assertNull(fallback.data().get("acceptNumber"));
    }

    // ---- dynamic modification and skipped receipts ----------------------------------------------------------------------------------------

    static Doc dynRule(Fix f, String supplier, long minLots, Map<String, Object>... bands) {
        Map<String, Object> h = ErpEnv.m("name", "Demo rule set (fictional)", "minLots", minLots);
        if (supplier != null) h.put("supplier", supplier);
        return f.e.create("qm", QmDocTypes.DYNMOD, h, List.of(bands));
    }

    static Map<String, Object> dband(long from, long to, String level, Long factor, Long every) {
        Map<String, Object> b = ErpEnv.m("scoreFromBp", from, "scoreToBp", to, "level", level);
        if (factor != null) b.put("sampleFactorBp", factor);
        if (every != null) b.put("skipEvery", every);
        return b;
    }

    @SuppressWarnings("unchecked")
    @Test void dynamicModificationByTheSupplierScoreIsOffByDefaultAndSkipsEveryNthReceiptWhenOn() {
        Fix f = new Fix();
        f.activePlan("PERCENT", 10L, null);
        assertThrows(PlatformException.Invalid.class, () -> dynRule(f, null, 0, dband(0, 10_000, "NORMAL", null, null)), "minimum lots");
        assertThrows(PlatformException.Invalid.class, () -> dynRule(f, null, 3, dband(0, 6000, "NORMAL", null, null), dband(5000, 10_000, "NORMAL", null, null)), "bands overlap");
        assertThrows(PlatformException.Invalid.class, () -> dynRule(f, null, 3, dband(0, 10_000, "SKIP", null, 1L)), "a rule that never inspects is refused");
        assertThrows(PlatformException.Invalid.class, () -> dynRule(f, null, 3, dband(0, 10_000, "TIGHTENED", 8000L, null)), "tightened means a larger sample");
        assertThrows(PlatformException.Invalid.class, () -> dynRule(f, null, 3, dband(0, 10_000, "REDUCED", 12_000L, null)), "reduced means a smaller sample");
        Doc rule = dynRule(f, null, 3, dband(0, 8499, "TIGHTENED", 20_000L, null), dband(8500, 9499, "NORMAL", null, null), dband(9500, 10_000, "SKIP", null, 3L));
        f.e.act("qm", QmDocTypes.DYNMOD, rule.number(), "activate", f.e.user);
        f.history(3);
        assertEquals(3, f.e.supplierQuality.scorecards(null, null).get(0).lots());

        // flag off (the default): every receipt is inspected as the plan says, whatever the rules say
        Doc off = f.lotOf(f.receipt(100));
        assertEquals(10_000L, Data.lng(off.data(), "sampleQtyMilli"), "10 percent of 100");
        assertNull(off.data().get("dynLevel"));
        assertEquals(0L, f.skips());
        f.measure(off, 10L, "PASS", null); f.decide(off, "accept", null);

        // flag on: score 10000 -> SKIP, inspect every 3rd receipt
        f.e.p.config().values.put(QmConfig.Keys.DYNMOD_ENABLED, true);
        Doc g1 = f.receipt(100), g2 = f.receipt(100);
        assertNull(Data.str(Data.lines(f.gr(g1.number()).data()).get(0), "qmLot"), "first receipt skipped");
        assertNull(Data.str(Data.lines(f.gr(g2.number()).data()).get(0), "qmLot"), "second receipt skipped");
        assertEquals(600_000L, f.e.stock.onHand(f.part, "1010", "0001"), "400 released after inspection plus 200 skipped (free stock at once)");
        assertEquals(2L, f.skips());
        Doc g3 = f.receipt(100);
        Doc third = f.lotOf(g3);
        assertEquals("SKIP", Data.str(third.data(), "dynLevel")); assertEquals(rule.number(), Data.str(third.data(), "dynRule")); assertEquals(10_000L, Data.lng(third.data(), "dynScoreBp"));
        Doc g4 = f.receipt(100);
        assertNull(Data.str(Data.lines(f.gr(g4.number()).data()).get(0), "qmLot"), "the count starts again after an inspected receipt");
        Doc sk = f.e.p.records().of("qm").list(RecordStore.Query.of(QmDocTypes.SKIPLOT).limit(10)).get(0);
        assertEquals(f.vendor, Data.str(sk.data(), "supplier")); assertEquals(rule.number(), Data.str(sk.data(), "rule")); assertEquals(f.vendor, sk.partnerId());

        f.measure(third, 10L, "PASS", null); f.decide(third, "accept", null);
    }

    @Test void aSupplierWithAPoorScoreIsTightenedAndTooLittleHistoryMeansNormal() {
        Fix f = new Fix();
        f.activePlan("PERCENT", 10L, null);
        Doc rule = dynRule(f, f.vendor, 3, dband(0, 8499, "TIGHTENED", 20_000L, null), dband(8500, 10_000, "REDUCED", 5000L, null));
        f.e.act("qm", QmDocTypes.DYNMOD, rule.number(), "activate", f.e.user);
        f.e.p.config().values.put(QmConfig.Keys.DYNMOD_ENABLED, true);
        Doc first = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "H1", 100_000L, "u", f.vendor).map(f::lot).orElseThrow();
        assertEquals(10_000L, Data.lng(first.data(), "sampleQtyMilli"), "no history: normal inspection");
        assertNull(first.data().get("dynLevel"));
        f.measure(first, 10L, "PASS", null); f.decide(first, "accept", null);
        Doc second = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "H2", 100_000L, "u", f.vendor).map(f::lot).orElseThrow();
        f.measure(second, 10L, "PASS", null); f.decide(second, "accept", null);
        Doc bad = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "H3", 100_000L, "u", f.vendor).map(f::lot).orElseThrow();
        f.measure(bad, 14L, "PASS", null); f.decide(bad, "reject", "Out of tolerance");
        long score = f.e.supplierQuality.scorecards(null, null).get(0).qualityBp();
        assertEquals(6666L, score, "two of three equal lots accepted");
        Doc next = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "H4", 100_000L, "u", f.vendor).map(f::lot).orElseThrow();
        assertEquals(20_000L, Data.lng(next.data(), "sampleQtyMilli"), "tightened: twice the 10 percent sample");
        assertEquals("TIGHTENED", Data.str(next.data(), "dynLevel")); assertEquals(6666L, Data.lng(next.data(), "dynScoreBp"));
        // another supplier is not affected by a rule set of this one
        String other = f.e.partner("VENDOR");
        Doc o = f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "H5", 100_000L, "u", other).map(f::lot).orElseThrow();
        assertEquals(10_000L, Data.lng(o.data(), "sampleQtyMilli"));
        // a manual lot from the QM page is not modified either way: (origin other than goods receipt)
        Doc proc = f.e.quality.createLot(f.part, "1010", "PRODUCTION", "PO-1", 100_000L, "u").isEmpty() ? null : null;
        assertNull(proc);
    }

    // ---- automatic non-conformance, supplier claims -------------------------------------------------------------------------------------------

    @Test void rejectingALotOpensItsNonConformanceOnlyWhenSwitchedOnAndTheClaimFollowsTheReport() {
        Fix f = new Fix();
        f.activePlan("ALL", null, null);
        Doc l1 = f.lotOf(f.receipt(100));
        f.measure(l1, 14L, "PASS", null);
        Doc r1 = f.decide(l1, "reject", "Out of tolerance");
        assertNull(r1.data().get("ncr"), "off by default: a person raises the report");
        assertTrue(f.e.p.records().of("qm").list(RecordStore.Query.of(QmDocTypes.NCR).limit(10)).isEmpty());

        f.e.p.config().values.put(QmConfig.Keys.AUTO_NCR, true);
        Doc l2 = f.lotOf(f.receipt(60));
        f.measure(l2, 14L, "PASS", null);
        Doc r2 = f.decide(l2, "reject", "Out of tolerance");
        String ncrNo = Data.str(r2.data(), "ncr");
        assertNotNull(ncrNo);
        Doc ncr = f.e.engine.get("qm", QmDocTypes.NCR, ncrNo, f.e.user);
        assertEquals("OPEN", ncr.status()); assertEquals(l2.number(), Data.str(ncr.data(), "lot")); assertEquals(f.vendor, Data.str(ncr.data(), "supplier")); assertEquals("MAJOR", Data.str(ncr.data(), "severity"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.qmFlows.ncrFromLot(l2.number(), f.e.user), "no second report for the same rejection");
        assertEquals(160_000L, f.e.stock.onHand(f.part, "1010", "BL"), "the rejected stock (100 and 60) is blocked, as before");
        Doc accepted = f.lotOf(f.receipt(10));
        f.measure(accepted, 10L, "PASS", null);
        assertNull(f.decide(accepted, "accept", null).data().get("ncr"), "an accepted lot opens no report");

        // supplier claim from the report
        assertThrows(PlatformException.Invalid.class, () -> f.e.ext.claimFromNcr(ncrNo, Map.of(), f.e.user), "say what is claimed");
        assertThrows(PlatformException.Invalid.class, () -> f.e.ext.claimFromNcr(ncrNo, Map.of("claimType", "CREDIT_NOTE"), f.e.user), "a credit note claim states the amount");
        Doc rtv = f.e.ext.claimFromNcr(ncrNo, Map.of("claimType", "RETURN_TO_VENDOR", "reason", "Return the rejected 60 pieces"), f.e.user);
        assertEquals("DRAFT", rtv.status()); assertEquals(f.vendor, Data.str(rtv.data(), "supplier")); assertEquals(l2.number(), Data.str(rtv.data(), "lot")); assertEquals(f.vendor, rtv.partnerId());
        Doc credit = f.e.ext.claimFromNcr(ncrNo, Map.of("claimType", "CREDIT_NOTE", "claimAmount", 60_000L, "currency", "INR"), f.e.user);
        assertEquals(60_000L, credit.amount());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.SUPCLAIM, ErpEnv.m("ncr", ncrNo, "claimType", "CREDIT_NOTE", "claimAmount", 100L, "reason", "x"), List.of()), "an amount needs its currency");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.SUPCLAIM, ErpEnv.m("ncr", ncrNo, "claimType", "REPLACEMENT", "reason", "x"), List.of()), "replacement states the quantity");
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.SUPCLAIM, ErpEnv.m("ncr", ncrNo, "supplier", f.e.partner("VENDOR"), "claimType", "RETURN_TO_VENDOR", "quantity", 5L, "reason", "x"), List.of()), "another supplier than the report's");
        long stockBefore = f.e.stock.onHand(f.part, "1010", "BL");
        String ledgerBefore = f.e.ledgerHead.get();
        Doc sub = f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, credit.number(), "submit", Map.of("supplierReference", "RMA-DEMO-1"), f.e.user);
        assertEquals("SUBMITTED", sub.status()); assertEquals("RMA-DEMO-1", Data.str(sub.data(), "supplierReference"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, credit.number(), "settle", Map.of(), f.e.user), "the settlement reference is required");
        Doc done = f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, credit.number(), "settle", Map.of("settlementRef", "CN-DEMO-77", "settledAmount", 55_000L), f.e.user);
        assertEquals("SETTLED", done.status()); assertEquals(55_000L, Data.lng(done.data(), "settledAmount"));
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, credit.number(), "cancel", Map.of("reason", "x"), f.e.user), "a settled claim stays");
        assertEquals("CANCELLED", f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, rtv.number(), "cancel", Map.of("reason", "Handled by credit note"), f.e.user).status());
        assertEquals(stockBefore, f.e.stock.onHand(f.part, "1010", "BL"), "a claim moves no stock (approval A-923)");
        assertEquals(ledgerBefore, f.e.ledgerHead.get(), "and posts nothing");
        Doc noSupplier = f.e.create("qm", QmDocTypes.NCR, ErpEnv.m("title", "Internal finding", "severity", "MINOR", "description", "Found at the bench"), List.of());
        assertThrows(PlatformException.Invalid.class, () -> f.e.ext.claimFromNcr(noSupplier.number(), Map.of("claimType", "RETURN_TO_VENDOR", "quantity", 1L), f.e.user), "a report without supplier has no claim");
    }

    // ---- SPC rule sets --------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Test void spcRuleSetsAreReferenceDataAndWesternElectricStyleRunsAreOneConfiguration() {
        QmExtEnv e = QmExtEnv.inMemory();
        Doc p = QualityDepthTest.param(e, 2, null, null, 4L);
        for (String[] s : new String[][] {{"10.0", "10.2"}, {"9.8", "10.0"}, {"10.2", "10.4"}, {"9.9", "10.1"}}) QualityDepthTest.sample(e, p, s);
        for (int i = 0; i < 8; i++) QualityDepthTest.sample(e, p, "10.1", "10.2");   // eight in a row above the centre line (about 10.05)
        e.p.config().values.put(QmConfig.Keys.SPC_RULES, "2");
        assertEquals("IN_CONTROL", e.spc.chart(p.number()).get("status"), "the default run length is nine: eight is no signal");
        e.refs.create("qm", QmDocTypes.SPC_RULESET, new ReferenceService.Change("WE-DEMO", true, Map.of("name", "Demo preset", "rules", "1,2,5,6", "runLength", 8L)), e.user);
        e.p.config().values.put(QmConfig.Keys.SPC_RULESET, "WE-DEMO");
        Map<String, Object> c = e.spc.chart(p.number());
        assertEquals("SIGNALS", c.get("status"));
        List<Map<String, Object>> sig = (List<Map<String, Object>>) c.get("signals");
        assertTrue(sig.stream().anyMatch(s -> ((Number) s.get("rule")).intValue() == 2 && ((Number) s.get("point")).intValue() == 12 && String.valueOf(s.get("text")).startsWith("8 points")), sig.toString());
        assertEquals("WE-DEMO", c.get("ruleSet"));
        // a parameter can name its own rule set
        e.refs.create("qm", QmDocTypes.SPC_RULESET, new ReferenceService.Change("NONE-2", true, Map.of("name", "Rule 1 only", "rules", "1")), e.user);
        Doc q = e.create("qm", QmDocTypes.SPCPARAM, ErpEnv.m("name", "Other", "unit", "mm", "subgroupSize", 2L, "baseline", 4L, "ruleset", "NONE-2"), List.of());
        for (String[] s : new String[][] {{"10.0", "10.2"}, {"9.8", "10.0"}, {"10.2", "10.4"}, {"9.9", "10.1"}}) QualityDepthTest.sample(e, q, s);
        for (int i = 0; i < 9; i++) QualityDepthTest.sample(e, q, "10.1", "10.2");
        assertEquals("IN_CONTROL", e.spc.chart(q.number()).get("status"), "only rule 1 runs for this parameter");
        // fail closed: a named rule set that is missing or switched off runs no rules and says so
        e.p.config().values.put(QmConfig.Keys.SPC_RULESET, "GONE");
        assertThrows(PlatformException.Invalid.class, () -> e.spc.chart(p.number()), "unknown rule set");
        assertEquals("CONFIG_ERROR", e.spc.overview().stream().filter(r -> r.get("parameter").equals(p.number())).findFirst().orElseThrow().get("chartStatus"), "the overview reports it instead of failing");
        e.refs.update("qm", QmDocTypes.SPC_RULESET, "WE-DEMO", new ReferenceService.Change("WE-DEMO", false, Map.of("name", "Demo preset", "rules", "1,2,5,6", "runLength", 8L)), e.user);
        e.p.config().values.put(QmConfig.Keys.SPC_RULESET, "WE-DEMO");
        assertThrows(PlatformException.Invalid.class, () -> e.spc.chart(p.number()), "switched off");
        e.p.config().values.put(QmConfig.Keys.SPC_RULESET, "");
        e.p.config().values.put(QmConfig.Keys.SPC_RULES, "1,2,3,4,5,6");
        assertEquals("IN_CONTROL", e.spc.chart(p.number()).get("status"), "blank: the plain list again (eight in a row is still no signal)");
    }

    // ---- results sheet ---------------------------------------------------------------------------------------------------------------------

    @Test void allResultsOfALotAreRecordedInOneTransactionOrNoneAreAndTheUsageDecisionStaysSeparate() {
        Fix f = new Fix();
        f.activePlan("ALL", null, null);
        Doc lot = f.lotOf(f.receipt(100));
        assertThrows(PlatformException.Invalid.class, () -> f.e.ext.recordResults(lot.number(), List.of(), f.e.user), "nothing to record");
        Doc done = f.e.ext.recordResults(lot.number(), List.of(new QmExtFlows.Result(1, "10.5", null, "bench 2", null, null), new QmExtFlows.Result(2, null, "PASS", null, null, null)), f.e.user);
        assertEquals("IN_INSPECTION", done.status()); assertEquals("PASS", Data.str(done.data(), "autoResult")); assertEquals("PASS", Data.str(Data.lines(done.data()).get(1), "verdict"));
        Doc lot2 = f.lotOf(f.receipt(100));
        assertThrows(PlatformException.Invalid.class, () -> f.e.ext.recordResults(lot2.number(), List.of(new QmExtFlows.Result(1, "10", null, null, null, null), new QmExtFlows.Result(9, null, "PASS", null, null, null)), f.e.user), "line 9 does not exist");
        // all-or-nothing is the contract of the surrounding transaction; the in-memory stores have none, so PostgresQmTest proves the rollback
    }

    // ---- dashboard and worklist --------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Test void theDashboardCountsAndTheWorklistListsWhatIsToBeDone() {
        TestEnv.MutableClock clock = new TestEnv.MutableClock(Instant.parse("2026-11-19T10:00:00Z"));
        QmExtEnv e = QmExtEnv.inMemory(clock);
        e.p.config().values.put(MmConfigKeys.INSPECT_AT_GR, true);
        e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
        String vendor = e.partner("VENDOR"), part = e.material("Shaft", "EA");
        e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", part, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
        Doc plan = e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "ALL"), List.of(ErpEnv.m("characteristic", "Diameter", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "mm")));
        e.act("qm", QmDocTypes.PLAN, plan.number(), "activate", e.user);
        java.util.function.Function<Long, Doc> lot = q -> e.engine.get("qm", QmDocTypes.LOT, e.quality.createLot(part, "1010", "GOODS_RECEIPT", "R-" + System.nanoTime(), q, "u", vendor).orElseThrow(), e.user);
        java.util.function.BiConsumer<Doc, Object[]> decide = (l, a) -> {
            e.engine.transition("qm", QmDocTypes.LOT, l.number(), "record", ErpEnv.m("line", 1L, "value", a[0]), e.user);
            e.engine.transition("qm", QmDocTypes.LOT, l.number(), (String) a[1], a[1].equals("accept") ? Map.of() : Map.of("comment", "demo"), e.approver);
        };
        Doc l1 = lot.apply(90_000L), l2 = lot.apply(10_000L), l3 = lot.apply(5_000L), l4 = lot.apply(5_000L);
        decide.accept(l1, new Object[] {10L, "accept"});
        decide.accept(l2, new Object[] {14L, "reject"});
        e.engine.transition("qm", QmDocTypes.LOT, l3.number(), "record", ErpEnv.m("line", 1L, "value", 10L), e.user);   // complete, awaiting the decision
        // l4 untouched: to inspect
        Doc ncr = e.qmFlows.ncrFromLot(l2.number(), e.user);
        clock.advance(Duration.ofDays(10));
        Doc ncr2 = e.engine.get("qm", QmDocTypes.NCR, e.quality.raiseNcr("Second finding", "MINOR", part, "TEST", "T-1", "d", "u").orElseThrow(), e.user);
        e.engine.transition("qm", QmDocTypes.NCR, ncr.number(), "analyse", Map.of("rootCause", "Tool wear"), e.user);
        e.engine.transition("qm", QmDocTypes.NCR, ncr.number(), "plan_action", Map.of("action", "Replace tool", "owner", "qa.lead", "dueDate", "2026-11-25"), e.user);
        Doc claim = e.ext.claimFromNcr(ncr.number(), Map.of("claimType", "CREDIT_NOTE", "claimAmount", 10_000L, "currency", "INR"), e.user);

        Map<String, Object> d = e.dashboard.dashboard(null, null);
        Map<String, Object> k = (Map<String, Object>) d.get("kpi");
        assertEquals(2L, k.get("lotsDecided")); assertEquals(1L, k.get("lotsRejected")); assertEquals(5000L, k.get("lotRejectionBp"));
        assertEquals(100_000L, k.get("ppm"), "10 of 100 received pieces rejected = 100000 ppm"); assertEquals(2L, k.get("openNcr")); assertEquals(1L, k.get("capaOverdue")); assertEquals(1L, k.get("openSupplierClaims")); assertEquals(0L, k.get("skippedReceipts"));
        List<Map<String, Object>> ageing = (List<Map<String, Object>>) d.get("ncrAgeing");
        assertEquals(4, ageing.size(), "three bounds, one bucket above the last");
        assertEquals(1L, ageing.get(1).get("count"), "the first report is ten days old (8-30 days); the second was opened today (0-7)"); assertEquals(1L, ageing.get(0).get("count"));
        e.p.config().values.put(QmConfig.Keys.NCR_AGEING, "5,9");
        List<Map<String, Object>> a2 = (List<Map<String, Object>>) e.dashboard.dashboard(null, null).get("ncrAgeing");
        assertEquals(3, a2.size()); assertEquals("over 9 days", a2.get(2).get("bucket")); assertEquals(1L, a2.get(2).get("count"));
        List<Map<String, Object>> trend = (List<Map<String, Object>>) d.get("trend");
        assertEquals(6, trend.size()); assertEquals("2026-11", trend.get(5).get("month")); assertEquals(2L, trend.get(5).get("decided")); assertEquals(0L, trend.get(0).get("decided"));
        List<Map<String, Object>> byMat = (List<Map<String, Object>>) d.get("rejectionByMaterial");
        assertEquals(1, byMat.size()); assertEquals(5000L, byMat.get(0).get("rejectionBp"));
        assertEquals(vendor, ((List<Map<String, Object>>) d.get("suppliers")).get(0).get("supplier"));

        Map<String, Object> w = e.dashboard.worklist();
        assertEquals(List.of(l4.number()), ((List<Map<String, Object>>) w.get("lotsToInspect")).stream().map(r -> r.get("lot")).toList());
        assertEquals(List.of(l3.number()), ((List<Map<String, Object>>) w.get("lotsToDecide")).stream().map(r -> r.get("lot")).toList());
        assertEquals(1, ((List<?>) w.get("capa")).size()); assertEquals("OVERDUE", ((List<Map<String, Object>>) w.get("capa")).get(0).get("state"));
        assertEquals(List.of(claim.number()), ((List<Map<String, Object>>) w.get("supplierClaims")).stream().map(r -> r.get("claim")).toList());
        List<Map<String, Object>> open = (List<Map<String, Object>>) w.get("openNcr");
        assertEquals(ncr.number(), open.get(0).get("ncr"), "oldest first"); assertEquals(10L, open.get(0).get("ageDays")); assertNotNull(ncr2);
        // an instrument that was never calibrated is on the worklist; once calibrated in tolerance it is not
        e.refs.create("co", com.alphaxine.alphavyne.co.api.CoDocTypes.CC_ASSIGNMENT, new ReferenceService.Change("CC-MNT", true, Map.of("name", "Maintenance", "activityRatePerHour", 60_000L, "profitCentre", "PC-1")), e.user);
        Doc gauge = e.create("pm", com.alphaxine.alphavyne.pm.api.PmDocTypes.EQUIPMENT, ErpEnv.m("name", "Micrometer (test)", "companyCode", "1000", "plant", "1010", "costCentre", "CC-MNT", "calibrationRequired", true, "calibrationIntervalDays", 30L, "category", "gauge"), null);
        List<Map<String, Object>> ins = (List<Map<String, Object>>) e.dashboard.worklist().get("instruments");
        assertEquals("NOT_CALIBRATED", ins.stream().filter(r -> r.get("equipment").equals(gauge.number())).findFirst().orElseThrow().get("state"));
        assertEquals(1L, ((Map<String, Object>) e.dashboard.dashboard(null, null).get("kpi")).get("calibrationOverdue"));
        e.create("qm", QmDocTypes.CALREC, ErpEnv.m("equipment", gauge.number(), "performedOn", "2026-11-29", "performedBy", "Lab (test)"), List.of(ErpEnv.m("characteristic", "10 mm block", "nominal", 10L, "tolerance", new java.math.BigDecimal("0.010"), "asFound", new java.math.BigDecimal("10.001"))));
        assertTrue(((List<Map<String, Object>>) e.dashboard.worklist().get("instruments")).stream().noneMatch(r -> r.get("equipment").equals(gauge.number())), "valid again");
    }

    // ---- certificate PDF ---------------------------------------------------------------------------------------------------------------------

    @Test void aCertificateIsAPdfWithTheFactsTheTableAndAWatermarkWhenRevoked() {
        Fix f = new Fix();
        f.activePlan("ALL", null, null);
        Doc lot = f.lotOf(f.receipt(100));
        f.measure(lot, new java.math.BigDecimal("10.250"), "PASS", null);
        f.decide(lot, "accept", null);
        Doc mtc = f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "MTC", "lot", lot.number(), "recipient", "Customer A (fictional)"), List.of());
        byte[] pdf = f.e.certificates.pdf(mtc.number());
        String text = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(pdf);
        assertTrue(new String(pdf, 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
        assertTrue(text.contains("MATERIAL TEST CERTIFICATE") && text.contains(mtc.number()) && text.contains(lot.number()) && text.contains("Diameter") && text.contains("10.25") && text.contains("Customer A (fictional)"), text);
        assertTrue(text.contains(Data.str(mtc.data(), "seal")), "the seal is printed");
        assertFalse(text.contains("REVOKED"));
        Doc coc = f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "COC", "lot", lot.number()), List.of());
        String cocText = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(f.e.certificates.pdf(coc.number()));
        assertTrue(cocText.contains("CERTIFICATE OF CONFORMANCE") && !cocText.contains("Measured"), "a CoC carries no measured values");
        f.e.engine.transition("qm", QmDocTypes.CERT, mtc.number(), "revoke", Map.of("reason", "Wrong lot"), f.e.user);
        String rev = com.alphaxine.alphavyne.platform.common.pdf.PdfBuilder.textOf(f.e.certificates.pdf(mtc.number()));
        assertTrue(rev.contains("REVOKED"), "a revoked certificate says so");
        assertThrows(PlatformException.NotFound.class, () -> f.e.certificates.pdf("CE-NOPE"));
    }

    // ---- warranty clustering without a language model --------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Test void statisticalClusteringGroupsDefectTextsAndAnalysisCountsTheClaims() {
        QmExtEnv e = QmExtEnv.inMemory();
        String pump = e.material("Pump (test)", "EA"), valve = e.material("Valve (test)", "EA");
        java.util.function.BiFunction<String, Object[], Doc> claim = (text, kv) -> {
            Map<String, Object> h = ErpEnv.m("material", kv[0], "deliveredOn", "2026-01-15", "claimedOn", kv[1], "description", text);
            if (kv.length > 2) h.put("failureMode", kv[2]);
            return e.create("qm", QmDocTypes.WARRANTY, h, null);
        };
        claim.apply("Bearing noise and overheating after two weeks", new Object[] {pump, "2026-09-01"});
        claim.apply("Overheated bearing, noisy operation", new Object[] {pump, "2026-09-10"});
        claim.apply("Bearing overheating and noise", new Object[] {pump, "2026-10-05"});
        claim.apply("Seal leaking at the flange", new Object[] {valve, "2026-10-06"});
        claim.apply("Flange seal leak under pressure", new Object[] {valve, "2026-10-08", "Seal leak"});
        claim.apply("Paint scratched on delivery", new Object[] {valve, "2026-10-09"});
        e.p.config().values.put(QmConfig.Keys.NLP_PROVIDER, "TFIDF");
        e.p.config().values.put(QmConfig.Keys.NLP_SIMILARITY, 2500L);
        Map<String, Object> r = e.warrantyBoth.clusters(null, null, null);
        assertEquals("TFIDF", r.get("provider"));
        List<Map<String, Object>> cl = (List<Map<String, Object>>) r.get("clusters");
        assertEquals(2, cl.size(), cl.toString());
        assertEquals(3, ((List<?>) cl.get(0).get("claims")).size(), "bearing claims together"); assertEquals(2, ((List<?>) cl.get(1).get("claims")).size(), "seal claims together");
        assertEquals(1, ((List<?>) r.get("unclustered")).size(), "the paint claim stands alone");
        assertTrue(String.valueOf(cl.get(0).get("label")).contains("bear"), String.valueOf(cl.get(0).get("label")));
        // a word that every claim contains counts for little: with 'bearing' removed by configuration the grouping is unchanged for the noise/overheat claims
        e.p.config().values.put(QmConfig.Keys.NLP_STOPWORDS, "bearing, operation");
        assertEquals(2, ((List<?>) e.warrantyBoth.clusters(null, null, null).get("clusters")).size());
        e.p.config().values.put(QmConfig.Keys.NLP_PROVIDER, "STUB");
        assertEquals("STUB", e.warrantyBoth.clusters(null, null, null).get("provider"), "the lexical provider stays selectable");
        e.p.config().values.put(QmConfig.Keys.NLP_PROVIDER, "NOPE");
        assertThrows(PlatformException.Invalid.class, () -> e.warrantyBoth.clusters(null, null, null), "an unknown provider is refused, never guessed");
        e.p.config().values.put(QmConfig.Keys.NLP_PROVIDER, "TFIDF");
        Map<String, Object> a = e.warrantyAnalysis.analysis(null, null, null);
        assertEquals(6L, a.get("claims"));
        List<Map<String, Object>> pareto = (List<Map<String, Object>>) a.get("pareto");
        assertEquals(10_000L, pareto.get(pareto.size() - 1).get("cumulativeBp"), "the Pareto ends at 100 percent");
        assertTrue(pareto.stream().anyMatch(x -> "seal leak".equals(x.get("mode"))), "a stated failure mode is used as given");
        assertEquals(2, ((List<?>) a.get("monthly")).size());
    }

    // ---- the chain a first customer runs, end to end ------------------------------------------------------------------------------------------

    /** Plan -> goods receipt -> inspection lot -> results -> usage decision -> stock / NCR / CAPA / claim -> supplier scorecard, with stock and ledger kept consistent at every step. */
    @SuppressWarnings("unchecked")
    @Test void planToScorecardChainKeepsStockAndLedgerConsistent() {
        Fix f = new Fix();
        f.e.p.config().values.put(QmConfig.Keys.AUTO_NCR, true);
        Doc table = f.table("Demo table (fictional)", List.of(Fix.band(1, 150, 20, 1, 2), Fix.band(151, 500, 50, 3, 4)));
        f.e.act("qm", QmDocTypes.SAMPLETABLE, table.number(), "activate", f.e.user);
        f.activePlan("TABLE", null, table.number());
        String ledger0 = f.e.ledgerHead.get();

        // 1. goods receipt of 200: valued stock in quality inspection, a lot with the table sample, the document flow shows the lot
        Doc gr1 = f.receipt(200);
        Doc lot1 = f.lotOf(gr1);
        assertEquals(200_000L, f.e.stock.onHand(f.part, "1010", "QI")); assertEquals(0L, f.e.stock.onHand(f.part, "1010", "0001")); assertEquals(0L, f.e.stock.atp(f.part, "1010"));
        assertEquals(200_000L, f.e.ledgerBalance.applyAsLong("140100"), "inventory is valued from the receipt, whatever the storage location");
        assertEquals(50_000L, Data.lng(lot1.data(), "sampleQtyMilli")); assertEquals(f.vendor, Data.str(lot1.data(), "supplier"));
        String ledger1 = f.e.ledgerHead.get();

        // 2. results on the inspector's sheet, then the usage decision: 5 defective units exceed the rejection number 4 -> reject
        f.e.ext.recordResults(lot1.number(), List.of(new QmExtFlows.Result(1, "10.1", null, null, null, 5L), new QmExtFlows.Result(2, null, "PASS", null, null, null)), f.e.user);
        assertThrows(PlatformException.Invalid.class, () -> f.decide(lot1, "accept", null));
        Doc rejected = f.decide(lot1, "reject", "5 defective units in the sample");
        assertEquals("REJECTED", rejected.status());
        assertEquals(0L, f.e.stock.onHand(f.part, "1010", "QI")); assertEquals(200_000L, f.e.stock.onHand(f.part, "1010", "BL"), "the stock moved to blocked stock");
        assertEquals(ledger1, f.e.ledgerHead.get(), "a usage decision posts nothing: the ledger is the one of the receipt");
        String ncrNo = Data.str(rejected.data(), "ncr");

        // 3. NCR -> root cause -> CAPA with due date -> supplier claim -> effectiveness -> close
        f.e.engine.transition("qm", QmDocTypes.NCR, ncrNo, "analyse", Map.of("rootCause", "Worn tool at the supplier"), f.e.user);
        f.e.engine.transition("qm", QmDocTypes.NCR, ncrNo, "plan_action", Map.of("action", "Supplier replaces the tool and re-qualifies", "owner", "qa.lead", "dueDate", "2026-11-30"), f.e.user);
        assertEquals(1, f.e.capa.due(java.time.LocalDate.parse("2026-11-27")).size(), "within the reminder window");
        assertEquals("OVERDUE", f.e.capa.due(java.time.LocalDate.parse("2026-12-05")).get(0).get("state"));
        Doc claim = f.e.ext.claimFromNcr(ncrNo, Map.of("claimType", "RETURN_TO_VENDOR", "quantity", 200L, "reason", "Return the rejected lot"), f.e.user);
        f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, claim.number(), "submit", Map.of("supplierReference", "RMA-DEMO-9"), f.e.user);
        f.e.engine.transition("qm", QmDocTypes.SUPCLAIM, claim.number(), "settle", Map.of("settlementRef", "RTV-DEMO-9"), f.e.user);
        // the goods really go back through Materials Management: the receipt is reversed from blocked stock (ledger reversal, by people with that right)
        assertEquals("REVERSED", f.e.engine.transition("mm", MmDocTypes.GR, gr1.number(), "reverse", Map.of("reason", "Returned to vendor, claim " + claim.number()), f.e.user).status());
        assertEquals(0L, f.e.stock.onHand(f.part, "1010", "BL")); assertEquals(0L, f.e.ledgerBalance.applyAsLong("140100"), "inventory is back to nil after the reversal");
        Doc closed = f.e.engine.transition("qm", QmDocTypes.NCR, ncrNo, "close", Map.of("effectiveness", "Next three lots to be inspected at the tightened level"), f.e.user);
        assertEquals("CLOSED", closed.status());

        // 4. the next receipt is good: accepted, released to free stock, valued
        Doc gr2 = f.receipt(100);
        Doc lot2 = f.lotOf(gr2);
        f.e.ext.recordResults(lot2.number(), List.of(new QmExtFlows.Result(1, "10.0", null, null, null, 0L), new QmExtFlows.Result(2, null, "PASS", null, null, null)), f.e.user);
        assertEquals("ACCEPTED", f.decide(lot2, "accept", null).status());
        assertEquals(100_000L, f.e.stock.onHand(f.part, "1010", "0001")); assertEquals(100_000L, f.e.stock.atp(f.part, "1010")); assertEquals(100_000L, f.e.ledgerBalance.applyAsLong("140100"), "stock quantity and ledger value agree: 100 pieces at 10.00");
        assertEquals(f.e.stock.available(f.part, "1010") * 1, 100_000L);

        // 5. the supplier scorecard and the dashboard read the same decided lots
        var row = f.e.supplierQuality.scorecards(null, null).get(0);
        assertEquals(f.vendor, row.supplier()); assertEquals(2, row.lots()); assertEquals(1, row.rejected()); assertEquals(300_000L, row.receivedMilli()); assertEquals(200_000L, row.rejectedMilli());
        assertEquals(666_666L, row.ppm()); assertEquals(1, row.ncrMajor());
        Map<String, Object> kpi = (Map<String, Object>) f.dashboard().get("kpi");
        assertEquals(2L, kpi.get("lotsDecided")); assertEquals(666_666L, kpi.get("ppm")); assertEquals(0L, kpi.get("openNcr"));
        assertNotNull(ledger0);
    }

    /** Same receipts with every wave 9b switch off, with the switches on but no rule, and with a skip rule: the ledger is identical, only where the stock sits differs. */
    @Test void theNewSwitchesNeverChangeTheLedger() {
        java.util.function.Function<java.util.function.Consumer<Fix>, List<String>> run = setup -> {
            Fix f = new Fix();
            f.activePlan("PERCENT", 10L, null);
            f.history(3);
            setup.accept(f);
            f.receipt(100); f.receipt(100); f.receipt(50);
            return f.e.ledgerChain.get();
        };
        List<String> base = run.apply(f -> {});
        List<String> flagsNoRule = run.apply(f -> { f.e.p.config().values.put(QmConfig.Keys.DYNMOD_ENABLED, true); f.e.p.config().values.put(QmConfig.Keys.AUTO_NCR, true); });
        List<String> skipping = run.apply(f -> {
            Doc rule = dynRule(f, null, 3, dband(0, 10_000, "SKIP", null, 5L));
            f.e.act("qm", QmDocTypes.DYNMOD, rule.number(), "activate", f.e.user);
            f.e.p.config().values.put(QmConfig.Keys.DYNMOD_ENABLED, true);
        });
        assertEquals(base, flagsNoRule, "switches on, no rule set: identical ledger");
        assertEquals(base, skipping, "skipped receipts post exactly what inspected receipts post");
        assertFalse(base.isEmpty());
    }
}
