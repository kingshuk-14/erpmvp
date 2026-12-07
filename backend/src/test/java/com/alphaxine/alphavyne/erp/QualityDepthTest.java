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
import com.alphaxine.alphavyne.platform.records.internal.ReferenceService;
import com.alphaxine.alphavyne.qm.api.QmDocTypes;
import com.alphaxine.alphavyne.qm.internal.config.QmConfig;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** QM depth over the real services (in-memory stores): incoming inspection at goods receipt (MM-009), CoC/MTC (QM-004), SPC (QM-005), supplier quality (QM-008), audit export (QM-009). */
class QualityDepthTest {
    static BigDecimal d(String s) { return new BigDecimal(s); }

    static final class Fix {
        final ErpEnv e = ErpEnv.inMemory();
        final String vendor = e.partner("VENDOR"), part = e.material("Shaft", "EA");
        final Doc plan;

        Fix(boolean inspect) {
            e.p.config().values.put(MmConfigKeys.INSPECT_AT_GR, inspect);
            e.refs.create("mm", MmDocTypes.VALUATION_CLASS, new ReferenceService.Change("RM", true, Map.of("name", "Raw")), e.user);
            e.create("mm", MmDocTypes.MATPLANT, ErpEnv.m("material", part, "companyCode", "1000", "plant", "1010", "currency", "INR", "valuationClass", "RM"), null);
            plan = e.create("qm", QmDocTypes.PLAN, ErpEnv.m("material", part, "plant", "1010", "origin", "GOODS_RECEIPT", "sampleType", "ALL", "standard", "SPEC-77 rev B"),
                    List.of(ErpEnv.m("characteristic", "Diameter", "type", "QUANTITATIVE", "lower", 9L, "upper", 11L, "unit", "mm"), ErpEnv.m("characteristic", "Surface", "type", "QUALITATIVE")));
            e.act("qm", QmDocTypes.PLAN, plan.number(), "activate", e.user);
        }

        Doc receipt(long qty) {
            Doc po = e.create("mm", MmDocTypes.PO, ErpEnv.m("companyCode", "1000", "plant", "1010", "vendor", vendor, "docDate", "2026-11-19", "currency", "INR"), List.of(ErpEnv.m("material", part, "qty", qty, "uom", "EA", "unitPrice", 1_000L)));
            e.act("mm", MmDocTypes.PO, po.number(), "release", e.user);
            Doc gr = e.create("mm", MmDocTypes.GR, ErpEnv.m("companyCode", "1000", "plant", "1010", "storageLocation", "0001", "po", po.number(), "docDate", "2026-11-19"), List.of(ErpEnv.m("poLine", 1L, "qty", qty)));
            return e.act("mm", MmDocTypes.GR, gr.number(), "post", e.user);
        }

        Doc gr(String n) { return e.engine.get("mm", MmDocTypes.GR, n, e.user); }

        Doc lotOf(Doc gr) { return e.engine.get("qm", QmDocTypes.LOT, Data.str(Data.lines(gr(gr.number()).data()).get(0), "qmLot"), e.user); }

        void measure(Doc lot, Object value, String surface) {
            e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", ErpEnv.m("line", 1L, "value", value), e.user);
            e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "record", ErpEnv.m("line", 2L, "verdict", surface), e.user);
        }

        Doc decide(Doc lot, String action, String comment) { return e.engine.transition("qm", QmDocTypes.LOT, lot.number(), action, comment == null ? Map.of() : Map.of("comment", comment), e.approver); }

        long on(String sloc) { return e.stock.onHand(part, "1010", sloc); }
    }

    // ---- MM-009 -------------------------------------------------------------------------------------------------------------------------

    @Test void receiptGoesToQualityStockAndTheUsageDecisionReleasesIt() {
        Fix f = new Fix(true);
        Doc gr = f.receipt(200);
        Doc lot = f.lotOf(gr);
        assertEquals(200_000L, f.on("QI"));
        assertEquals(0L, f.on("0001"));
        assertEquals(200_000L, f.e.stock.available(f.part, "1010"), "still the company's inventory (valued)");
        assertEquals(0L, f.e.stock.atp(f.part, "1010"), "but not promisable");
        assertEquals("CREATED", lot.status());
        assertEquals(f.vendor, Data.str(lot.data(), "supplier"));
        assertEquals("GOODS_RECEIPT", Data.str(lot.data(), "origin"));
        assertEquals(gr.number(), Data.str(lot.data(), "reference"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.stock.issueInternal(f.part, "1010", "QI", 1_000L, "X", "u"), "quality stock cannot be issued");
        assertThrows(PlatformException.Invalid.class, () -> f.e.stock.transfer(f.part, "1010", "QI", "0001", 1_000L, "X", "u"), "nor moved by hand");
        assertThrows(PlatformException.Invalid.class, () -> f.e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "x"), f.e.user), "the receipt cannot be reversed while in inspection");
        assertThrows(PlatformException.Conflict.class, () -> f.e.act("qm", QmDocTypes.LOT, lot.number(), "cancel", f.e.user), "the lot holds stock");
        assertEquals(lot.number(), f.e.qmFlows.lotFromReceipt(gr.number(), f.e.user).number(), "the manual flow returns the lot the receipt already opened instead of a second one");
    }

    @Test void acceptReleasesAndRejectBlocksAndReversalFollowsTheStock() {
        Fix f = new Fix(true);
        Doc gr = f.receipt(200);
        Doc lot = f.lotOf(gr);
        f.measure(lot, 10L, "PASS");
        assertEquals("ACCEPTED", f.decide(lot, "accept", null).status());
        assertEquals(0L, f.on("QI"));
        assertEquals(200_000L, f.on("0001"));
        assertEquals(200_000L, f.e.stock.atp(f.part, "1010"));
        Doc after = f.gr(gr.number());
        assertEquals("0001", Data.str(Data.lines(after.data()).get(0), "stockSloc"));
        assertTrue(Data.bool(Data.lines(after.data()).get(0), "qualityDone"));
        assertEquals("REVERSED", f.e.engine.transition("mm", MmDocTypes.GR, gr.number(), "reverse", Map.of("reason", "wrong delivery"), f.e.user).status());
        assertEquals(0L, f.on("0001"));

        Doc gr2 = f.receipt(50);
        Doc lot2 = f.lotOf(gr2);
        f.measure(lot2, 13L, "PASS");
        assertEquals("REJECTED", f.decide(lot2, "reject", "Out of tolerance").status());
        assertEquals(50_000L, f.on("BL"));
        assertEquals(0L, f.e.stock.atp(f.part, "1010"));
        assertThrows(PlatformException.Invalid.class, () -> f.e.stock.issueInternal(f.part, "1010", "BL", 1_000L, "X", "u"), "blocked stock cannot be issued");
        Doc ncr = f.e.qmFlows.ncrFromLot(lot2.number(), f.e.user);
        assertEquals(f.vendor, Data.str(ncr.data(), "supplier"), "the non-conformance names the supplier");
        assertEquals("REVERSED", f.e.engine.transition("mm", MmDocTypes.GR, gr2.number(), "reverse", Map.of("reason", "returned to vendor"), f.e.user).status(), "a rejected receipt is taken back from blocked stock");
        assertEquals(0L, f.on("BL"));
    }

    @Test void withoutTheSwitchOrAPlanStockIsFreeImmediately() {
        Fix off = new Fix(false);
        Doc gr = off.receipt(10);
        assertEquals(10_000L, off.on("0001"));
        assertNull(Data.str(Data.lines(off.gr(gr.number()).data()).get(0), "qmLot"));
        Fix on = new Fix(true);
        on.e.act("qm", QmDocTypes.PLAN, on.plan.number(), "deactivate", on.e.user);
        on.receipt(10);
        assertEquals(10_000L, on.on("0001"), "no active plan, no quality stock");
        assertEquals(0L, on.on("QI"));
    }

    // ---- QM-004 -------------------------------------------------------------------------------------------------------------------------

    @Test void certificatesAreSealedAndVerifiedAndTamperingIsDetected() {
        Fix f = new Fix(true);
        Doc lot = f.lotOf(f.receipt(100));
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "COC", "lot", lot.number()), List.of()), "a lot still in inspection gets no certificate");
        f.measure(lot, new BigDecimal("10.250"), "PASS");
        f.decide(lot, "accept", null);
        Doc mtc = f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "MTC", "lot", lot.number(), "recipient", "Customer A"), List.of());
        Doc coc = f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "COC", "lot", lot.number()), List.of());
        assertEquals("ISSUED", mtc.status());
        assertEquals("SPEC-77 rev B", Data.str(mtc.data(), "standard"));
        assertEquals(f.vendor, Data.str(mtc.data(), "supplier"));
        assertEquals(64, Data.str(mtc.data(), "seal").length());
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "COC", "lot", lot.number()), List.of()), "one CoC per lot while one is in force");
        Map<String, Object> ok = f.e.certificates.verify(mtc.number(), null);
        assertEquals(true, ok.get("valid"), ok.toString());
        assertEquals(true, f.e.certificates.verify(mtc.number(), Data.str(mtc.data(), "seal").toUpperCase()).get("valid"), "a seal copied from a printout verifies");
        assertEquals(false, f.e.certificates.verify(mtc.number(), "00ff").get("valid"), "a wrong seal does not");
        Map<String, Object> printed = f.e.certificates.print(mtc.number());
        assertTrue(printed.toString().contains("measured=10.25"), "the MTC lists the measured value: " + printed);
        assertFalse(f.e.certificates.print(coc.number()).toString().contains("measured="), "the CoC lists no measurements");

        // tamper with the stored result of the certificate
        var store = f.e.p.records().of("qm");
        Doc stored = store.findForUpdate(QmDocTypes.CERT, mtc.number()).orElseThrow();
        Map<String, Object> m = new LinkedHashMap<>(stored.data());
        List<Map<String, Object>> rows = Data.lines(Data.mapOf("lines", m.get("results")));
        rows.get(0).put("resultMilli", 10_900L);
        m.put("results", rows);
        store.update(stored.withData(m));
        Map<String, Object> bad = f.e.certificates.verify(mtc.number(), null);
        assertEquals(false, bad.get("valid"));
        assertTrue(bad.get("checks").toString().contains("SEAL_INTACT") && bad.get("checks").toString().contains("ok=false"), bad.toString());

        Doc rev = f.e.engine.transition("qm", QmDocTypes.CERT, coc.number(), "revoke", Map.of("reason", "Lot recalled"), f.e.user);
        assertEquals("REVOKED", rev.status());
        assertEquals(false, f.e.certificates.verify(coc.number(), null).get("valid"), "a revoked certificate is not valid");
        assertThrows(PlatformException.Conflict.class, () -> f.e.engine.transition("qm", QmDocTypes.CERT, coc.number(), "revoke", Map.of("reason", "again"), f.e.user));
    }

    @Test void aDeviationLotGetsNoCertificateOfConformanceButAMaterialTestCertificate() {
        Fix f = new Fix(false);
        f.e.quality.createLot(f.part, "1010", "GOODS_RECEIPT", "R-1", 5_000L, "u", f.vendor);
        Doc lot = f.e.engine.list("qm", QmDocTypes.LOT, com.alphaxine.alphavyne.platform.common.records.RecordStore.Query.of(QmDocTypes.LOT), f.e.user).get(0);
        f.measure(lot, 12L, "PASS");
        f.e.engine.transition("qm", QmDocTypes.LOT, lot.number(), "accept_deviation", Map.of("comment", "Customer waiver 4711"), f.e.approver);
        assertThrows(PlatformException.Invalid.class, () -> f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "COC", "lot", lot.number()), List.of()));
        assertEquals("ISSUED", f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "MTC", "lot", lot.number()), List.of()).status());
    }

    // ---- QM-005 -------------------------------------------------------------------------------------------------------------------------

    static Doc param(ErpEnv e, long n, Object lsl, Object usl, Long baseline) {
        Map<String, Object> h = ErpEnv.m("name", "Bore diameter", "unit", "mm", "subgroupSize", n);
        if (lsl != null) h.put("lsl", lsl);
        if (usl != null) h.put("usl", usl);
        if (baseline != null) h.put("baseline", baseline);
        return e.create("qm", QmDocTypes.SPCPARAM, h, List.of());
    }

    static void sample(ErpEnv e, Doc p, String... values) {
        List<Map<String, Object>> lines = new ArrayList<>();
        for (String v : values) lines.add(ErpEnv.m("value", d(v)));
        e.create("qm", QmDocTypes.SPCSAMPLE, ErpEnv.m("parameter", p.number()), lines);
    }

    static double num(Object o) { return ((Number) o).doubleValue(); }

    static void near(double expected, double actual, double delta) { near(expected, actual, delta, ""); }

    static void near(double expected, double actual, double delta, String msg) { assertTrue(Math.abs(expected - actual) <= delta, msg + " expected " + expected + " but was " + actual); }

    @SuppressWarnings("unchecked")
    @Test void xbarRChartLimitsAndCapabilityFollowTheConstants() {
        ErpEnv e = ErpEnv.inMemory();
        Doc p = param(e, 2, 9L, 11L, null);
        assertThrows(PlatformException.Invalid.class, () -> sample(e, p, "10.0"), "a subgroup must have the configured number of readings");
        assertEquals("NOT_ENOUGH_DATA", e.spc.chart(p.number()).get("status"));
        sample(e, p, "10.0", "10.2"); sample(e, p, "9.9", "10.1"); sample(e, p, "10.1", "10.3"); sample(e, p, "10.0", "10.0");
        Map<String, Object> c = e.spc.chart(p.number());
        Map<String, Object> x = (Map<String, Object>) c.get("xbarChart"), r = (Map<String, Object>) c.get("rChart"), cap = (Map<String, Object>) c.get("capability");
        near(10.075, num(x.get("center")), 0.0001);
        near(10.075 + 1.880 * 0.15, num(x.get("ucl")), 0.0001, "A2 = 1.880 for n = 2");
        near(10.075 - 1.880 * 0.15, num(x.get("lcl")), 0.0001);
        near(0.15, num(r.get("center")), 0.0001);
        near(3.267 * 0.15, num(r.get("ucl")), 0.0005, "D4 = 3.267 for n = 2");
        near(0.0, num(r.get("lcl")), 0.0001);
        double sigma = 0.15 / 1.128;
        near(2.0 / (6 * sigma), num(cap.get("cp")), 0.001);
        near((11 - 10.075) / (3 * sigma), num(cap.get("cpk")), 0.001, "the upper side is closer to its limit");
        assertEquals("IN_CONTROL", c.get("status"));
        assertEquals(0L, cap.get("readingsOutsideSpecification"));
    }

    @SuppressWarnings("unchecked")
    @Test void rulesRaiseSignalsAndAreConfigurable() {
        ErpEnv e = ErpEnv.inMemory();
        Doc p = param(e, 2, null, null, 5L);
        for (String[] s : new String[][] {{"10.0", "10.2"}, {"9.9", "10.1"}, {"10.1", "10.3"}, {"10.0", "10.0"}, {"10.0", "10.2"}}) sample(e, p, s);
        sample(e, p, "10.9", "11.1");          // mean 11.0, far beyond the upper control limit
        Map<String, Object> c = e.spc.chart(p.number());
        assertEquals("SIGNALS", c.get("status"));
        List<Map<String, Object>> sig = (List<Map<String, Object>>) c.get("signals");
        assertTrue(sig.stream().anyMatch(s -> "XBAR".equals(s.get("chart")) && num(s.get("rule")) == 1 && num(s.get("point")) == 6), sig.toString());
        e.p.config().values.put(QmConfig.Keys.SPC_RULES, "2,3");
        assertEquals("IN_CONTROL", e.spc.chart(p.number()).get("status"), "rule 1 switched off by configuration");

        // nine in a row above the centre line (rule 2) and six rising (rule 3), each in its own parameter
        Doc q = param(e, 2, null, null, 4L);
        for (String[] s : new String[][] {{"10.0", "10.2"}, {"9.8", "10.0"}, {"10.2", "10.4"}, {"9.9", "10.1"}}) sample(e, q, s);   // centre about 10.05
        for (int i = 0; i < 9; i++) sample(e, q, "10.1", "10.2");
        e.p.config().values.put(QmConfig.Keys.SPC_RULES, "2");
        List<Map<String, Object>> s2 = (List<Map<String, Object>>) e.spc.chart(q.number()).get("signals");
        assertTrue(s2.stream().anyMatch(s -> num(s.get("rule")) == 2 && num(s.get("point")) == 13), s2.toString());
        Doc t = param(e, 2, null, null, 4L);
        for (String[] s : new String[][] {{"10.0", "10.2"}, {"9.8", "10.0"}, {"10.2", "10.4"}, {"9.9", "10.1"}}) sample(e, t, s);
        for (String v : new String[] {"9.5", "9.7", "9.9", "10.1", "10.3", "10.5"}) sample(e, t, v, v);
        e.p.config().values.put(QmConfig.Keys.SPC_RULES, "3");
        List<Map<String, Object>> s3 = (List<Map<String, Object>>) e.spc.chart(t.number()).get("signals");
        assertTrue(s3.stream().anyMatch(s -> num(s.get("rule")) == 3), s3.toString());
        assertEquals(3, e.spc.overview().size());
    }

    // ---- QM-008 -------------------------------------------------------------------------------------------------------------------------

    @Test void supplierScorecardFeedsTheSourcingScorecard() {
        Fix f = new Fix(true);
        Doc lotA = f.lotOf(f.receipt(100));
        f.measure(lotA, 10L, "PASS"); f.decide(lotA, "accept", null);
        Doc lotB = f.lotOf(f.receipt(100));
        f.measure(lotB, 14L, "PASS"); f.decide(lotB, "reject", "Out of tolerance");
        Doc ncr = f.e.qmFlows.ncrFromLot(lotB.number(), f.e.user);
        assertEquals("MAJOR", Data.str(ncr.data(), "severity"));
        var rows = f.e.supplierQuality.scorecards(null, null);
        assertEquals(1, rows.size());
        var r = rows.get(0);
        assertEquals(f.vendor, r.supplier());
        assertEquals(2L, r.lots()); assertEquals(1L, r.rejected()); assertEquals(200_000L, r.receivedMilli());
        assertEquals(500_000L, r.ppm(), "100 of 200 units rejected = 500000 ppm");
        assertEquals(5_000L, r.acceptanceBp());
        assertEquals(300L, r.penaltyBp(), "one major non-conformance at 300 bp");
        assertEquals(4_700L, r.qualityBp());
        assertEquals("C", r.tier());
        assertEquals(1L, r.openNcr());
        assertEquals(4_700L, (long) new com.alphaxine.alphavyne.qm.internal.service.QualityFactsService(f.e.p.records(), f.e.p.config()).supplierQualityBp(f.vendor, null, null).orElseThrow(), "the sourcing facts see the same score");
        for (var k : new com.alphaxine.alphavyne.src.internal.config.SrcConfigKeys().keys()) if (k.defaultValue() != null) f.e.p.config().values.putIfAbsent(k.key(), k.defaultValue());
        List<Doc> cards = f.e.srcKit.performance().runScorecards(LocalDate.parse("2026-11-01"), LocalDate.parse("2026-11-30"), null, "tester");
        Doc card = cards.stream().filter(c -> f.vendor.equals(Data.str(c.data(), "vendor"))).findFirst().orElseThrow();
        assertEquals(4_700L, Data.lng(card.data(), "qualityBp"), "the sourcing scorecard's quality component is the QM supplier score (acceptance less the non-conformance deduction), not a plain acceptance rate");
    }

    // ---- QM-009 -------------------------------------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    @Test void auditExportCarriesEventsChecksAndADigest() {
        Fix f = new Fix(true);
        f.e.refs.create("qm", QmDocTypes.AUDITPROFILE, new ReferenceService.Change("TEST-PACK", true, Map.of("name", "Test pack", "scope", "qm.INSPLOT,qm.NCR,qm.CERT,mm.GR", "checkDecisionAttributed", true, "checkFourEyes", true, "checkNcrClosure", true, "checkCertificateSeal", true, "checkAuditComplete", true)), f.e.user);
        Doc lot = f.lotOf(f.receipt(100));
        f.measure(lot, 10L, "PASS");
        f.decide(lot, "accept", null);
        f.e.create("qm", QmDocTypes.CERT, ErpEnv.m("certType", "MTC", "lot", lot.number()), List.of());
        Doc lot2 = f.lotOf(f.receipt(10));
        f.measure(lot2, 20L, "PASS");
        f.e.engine.transition("qm", QmDocTypes.LOT, lot2.number(), "reject", Map.of("comment", "bad"), f.e.user);   // same user recorded and decided
        Doc ncr = f.e.qmFlows.ncrFromLot(lot2.number(), f.e.user);
        f.e.engine.transition("qm", QmDocTypes.NCR, ncr.number(), "analyse", Map.of("rootCause", "Worn tool"), f.e.user);
        Map<String, Object> x = f.e.auditExport.export("TEST-PACK", null, null, "auditor");
        List<Map<String, Object>> events = (List<Map<String, Object>>) x.get("events");
        assertTrue(events.stream().anyMatch(ev -> "INSPLOT_CREATED".equals(ev.get("action")) && lot.number().equals(ev.get("objectId"))), "lots opened by the goods receipt are audited");
        assertTrue(events.stream().anyMatch(ev -> "INSPLOT_ACCEPT".equals(ev.get("action")) && "approver".equals(ev.get("actor")) && "ACCEPTED".equals(ev.get("statusAfter"))), "the usage decision is in the trail with who took it");
        assertTrue(events.stream().anyMatch(ev -> String.valueOf(ev.get("action")).startsWith("CERT_")));
        assertEquals(64, ((String) x.get("eventDigest")).length());
        List<Map<String, Object>> checks = (List<Map<String, Object>>) x.get("checks");
        Map<String, Object> four = checks.stream().filter(c -> "FOUR_EYES".equals(c.get("check"))).findFirst().orElseThrow();
        assertEquals(false, four.get("passed"), "the second lot was decided by the person who recorded it");
        assertTrue(four.get("failures").toString().contains(lot2.number()));
        assertEquals(true, checks.stream().filter(c -> "CERTIFICATE_SEAL".equals(c.get("check"))).findFirst().orElseThrow().get("passed"));
        assertEquals(false, x.get("allChecksPassed"));
        String csv = (String) x.get("csv");
        assertTrue(csv.startsWith("at,actor,module,action") && csv.contains("sha256=" + x.get("eventDigest")));
        assertThrows(PlatformException.NotFound.class, () -> f.e.auditExport.export("NOPE", null, null, "a"));
        assertNotNull(LocalDate.now());
    }
}
